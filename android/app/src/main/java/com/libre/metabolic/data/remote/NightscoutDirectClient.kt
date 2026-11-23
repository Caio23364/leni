package com.libre.metabolic.data.remote

import com.libre.metabolic.data.local.db.GlucoseEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class NightscoutEntryDto(
    val sgv: Double? = null,
    val date: Long? = null,
    val direction: String? = null
)

@Singleton
class NightscoutDirectClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    private fun sha1(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun arrowFromDirection(dir: String?): String = when (dir) {
        "DoubleDown", "SingleDown" -> "↓"
        "FortyFiveDown" -> "↘"
        "Flat" -> "→"
        "FortyFiveUp" -> "↗"
        "SingleUp", "DoubleUp" -> "↑"
        else -> "→"
    }

    suspend fun fetchEntries(baseUrl: String, apiSecret: String): Result<List<GlucoseEntity>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanUrl = baseUrl.trim().trimEnd('/')
                if (cleanUrl.isBlank()) return@runCatching emptyList()

                val reqBuilder = Request.Builder()
                    .url("$cleanUrl/api/v1/entries.json?count=120")
                    .get()

                if (apiSecret.isNotBlank()) {
                    reqBuilder.addHeader("api-secret", sha1(apiSecret.trim()))
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Nightscout HTTP ${resp.code}")
                    }
                    val raw = resp.body?.string().orEmpty()
                    val entries = json.decodeFromString<List<NightscoutEntryDto>>(raw)
                    entries.mapNotNull { entry ->
                        val sgv = entry.sgv ?: return@mapNotNull null
                        val ts = entry.date ?: return@mapNotNull null
                        if (sgv <= 0) return@mapNotNull null
                        GlucoseEntity(
                            timestampEpochMs = ts,
                            value = sgv,
                            trendArrow = arrowFromDirection(entry.direction)
                        )
                    }
                }
            }
        }
}
