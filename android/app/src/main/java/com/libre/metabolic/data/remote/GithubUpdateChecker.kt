package com.libre.metabolic.data.remote

import com.libre.metabolic.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val body: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false
)

data class ReleaseNoteSection(
    val title: String,
    val items: List<String>
)

data class ParsedReleaseNotes(
    val sections: List<ReleaseNoteSection>,
    val totalItems: Int
) {
    fun toPlainSummary(): String = sections.flatMap { it.items }.joinToString("\n• ", prefix = if (totalItems > 0) "• " else "")
}

data class AppUpdateInfo(
    val latestVersion: String,
    val releaseUrl: String,
    val releaseNotes: String,
    val sections: List<ReleaseNoteSection> = emptyList(),
    val totalItemsCount: Int = 0
)

@Singleton
class GithubUpdateChecker @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/Caio23364/leni/releases/latest")
                .addHeader("Accept", "application/vnd.github+json")
                .addHeader("User-Agent", "LeniMetabolicIntelligence-Android/1.0")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@use null
                val dto = json.decodeFromString<GithubReleaseDto>(raw)
                if (dto.draft || dto.prerelease) return@use null

                val remoteTag = dto.tagName.ifBlank { dto.name }.trim()
                if (remoteTag.isBlank() || dto.htmlUrl.isBlank()) return@use null

                if (isNewerVersion(remoteTag, currentVersion)) {
                    val parsed = parseReleaseNotes(dto.body)
                    AppUpdateInfo(
                        latestVersion = remoteTag,
                        releaseUrl = dto.htmlUrl,
                        releaseNotes = parsed.toPlainSummary(),
                        sections = parsed.sections,
                        totalItemsCount = parsed.totalItems
                    )
                } else {
                    null
                }
            }
        }
    }

    companion object {
        private val TRAILING_HASH_REGEX = Regex("""\s*\(\s*`?[0-9a-fA-F]{7,40}`?\s*\)\s*$""")
        private val MARKDOWN_LINK_REGEX = Regex("""\[([^\]]+)\]\(([^)]+)\)""")
        private val COMMIT_PREFIX_REGEX = Regex("""^(feat|fix|refactor|perf|test|docs|ci|chore|style|build)(\([^)]*\))?!?:\s*""", RegexOption.IGNORE_CASE)
        private val LEADING_BULLET_REGEX = Regex("""^[-*•]\s+""")
        private val LEADING_EMOJI_NOISE_REGEX = Regex("""^[^\p{L}\p{N}]+""")
        private val MAX_ITEMS_PER_RELEASE = 20

        fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = parseVersionParts(remote)
            val cParts = parseVersionParts(current)
            if (rParts.isEmpty() || cParts.isEmpty()) return false
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }

        private fun parseVersionParts(raw: String): List<Int> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            return Regex("""\d+""").findAll(cleaned).mapNotNull { it.value.toIntOrNull() }.toList()
        }

        fun parseReleaseNotes(rawBody: String): ParsedReleaseNotes {
            if (rawBody.isBlank()) return ParsedReleaseNotes(emptyList(), 0)

            val grouped = linkedMapOf<String, MutableList<String>>()
            var currentSection = "Novidades"
            var total = 0

            for (rawLine in rawBody.lines()) {
                val line = rawLine.trim()
                if (line.isBlank()) continue
                if (shouldSkipBoilerplateLine(line)) continue

                if (line.startsWith("###")) {
                    val heading = line.removePrefix("###").trim()
                    currentSection = mapSectionTitle(heading)
                    continue
                }
                if (line.startsWith("##") || line.startsWith("#")) {
                    // Top-level release title ("## Leni — Metabolic Intelligence ...") is redundant with our banner header
                    continue
                }

                if (LEADING_BULLET_REGEX.containsMatchIn(line)) {
                    val cleanedItem = cleanBulletText(line.replaceFirst(LEADING_BULLET_REGEX, ""))
                    if (cleanedItem.isNotBlank() && total < MAX_ITEMS_PER_RELEASE) {
                        grouped.getOrPut(currentSection) { mutableListOf() }.add(cleanedItem)
                        total++
                    }
                    continue
                }

                // Standalone descriptive sentence (not a URL or metadata footer)
                val cleanedParagraph = cleanInlineMarkdown(line)
                if (
                    cleanedParagraph.isNotBlank() &&
                    !cleanedParagraph.startsWith("http", ignoreCase = true) &&
                    total < MAX_ITEMS_PER_RELEASE
                ) {
                    grouped.getOrPut(currentSection) { mutableListOf() }.add(cleanedParagraph)
                    total++
                }
            }

            val sections = grouped.entries
                .filter { it.value.isNotEmpty() }
                .map { ReleaseNoteSection(title = it.key, items = it.value) }

            return ParsedReleaseNotes(sections = sections, totalItems = total)
        }

        private fun shouldSkipBoilerplateLine(line: String): Boolean {
            val lower = line.lowercase()
            return lower.startsWith("automated on-device build") ||
                lower.contains("full changelog:") ||
                lower.startsWith("**commit:**") ||
                lower.startsWith("commit:") ||
                lower.contains("see full history in") ||
                lower.contains("veja o histórico completo") ||
                lower == "---"
        }

        private fun mapSectionTitle(rawHeading: String): String {
            val clean = cleanInlineMarkdown(rawHeading)
                .replaceFirst(LEADING_EMOJI_NOISE_REGEX, "")
                .trim()
            val lower = clean.lowercase()
            return when {
                lower.contains("feature") || lower.contains("novidade") || lower.contains("added") -> "Novidades"
                lower.contains("bug") || lower.contains("fix") || lower.contains("corre") -> "Correções"
                lower.contains("refactor") || lower.contains("test") || lower.contains("docs") || lower.contains("ci") -> "Melhorias e ajustes"
                clean.isNotBlank() -> clean
                else -> "Alterações"
            }
        }

        private fun cleanBulletText(rawItem: String): String {
            var item = rawItem.trim()
            item = item.replace(TRAILING_HASH_REGEX, "").trim()
            item = cleanInlineMarkdown(item)
            item = item.replaceFirst(COMMIT_PREFIX_REGEX, "").trim()
            if (item.isNotEmpty() && item[0].isLowerCase()) {
                item = item.replaceFirstChar { it.uppercaseChar() }
            }
            return item
        }

        private fun cleanInlineMarkdown(text: String): String {
            return text
                .replace(MARKDOWN_LINK_REGEX, "$1")
                .replace("`", "")
                .replace("**", "")
                .replace("__", "")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }
    }
}
