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

data class AppUpdateInfo(
    val latestVersion: String,
    val releaseUrl: String,
    val releaseNotes: String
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
                .url("https://api.github.com/repos/Caio23364/libre/releases/latest")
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
                    AppUpdateInfo(
                        latestVersion = remoteTag,
                        releaseUrl = dto.htmlUrl,
                        releaseNotes = dto.body.trim().take(280)
                    )
                } else {
                    null
                }
            }
        }
    }

    companion object {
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
    }
}
