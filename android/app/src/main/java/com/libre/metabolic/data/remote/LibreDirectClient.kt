package com.libre.metabolic.data.remote

import com.libre.metabolic.data.local.db.GlucoseEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class LibreLoginRequest(val email: String, val password: String)

@Serializable
private data class LibreLoginResponse(val status: Int = -1, val data: LibreLoginData? = null)

@Serializable
private data class LibreLoginData(
    val authTicket: LibreAuthTicket? = null,
    val user: LibreUser? = null,
    val redirect: Boolean = false,
    val region: String? = null
)

@Serializable
private data class LibreAuthTicket(val token: String = "")

@Serializable
private data class LibreUser(val id: String = "")

@Serializable
private data class LibreConnectionsResponse(val data: List<LibreConnection> = emptyList())

@Serializable
private data class LibreConnection(val patientId: String = "")

@Serializable
private data class LibreGraphResponse(val data: LibreGraphData? = null)

@Serializable
private data class LibreGraphData(
    val connection: LibreConnectionDetail? = null,
    val graphData: List<LibreMeasurement> = emptyList()
)

@Serializable
private data class LibreConnectionDetail(val glucoseMeasurement: LibreMeasurement? = null)

@Serializable
private data class LibreMeasurement(
    val Timestamp: String = "",
    val ValueInMgPerDl: Double = 0.0,
    val TrendArrow: Int? = null
)

@Singleton
class LibreDirectClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    private fun baseUrlForRegion(region: String): String {
        return when (region.lowercase()) {
            "us", "global", "" -> "https://api.libreview.io"
            else -> "https://api-${region.lowercase()}.libreview.io"
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun parseLibreTimestamp(ts: String): Long {
        return runCatching { Instant.parse(ts).toEpochMilli() }.getOrElse {
            runCatching {
                val formatter = DateTimeFormatter.ofPattern("M/d/yyyy h:mm:ss a")
                LocalDateTime.parse(ts, formatter).toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrElse { System.currentTimeMillis() }
        }
    }

    private fun arrowFromInt(trend: Int?): String = when (trend) {
        1 -> "↓"
        2 -> "↘"
        3 -> "→"
        4 -> "↗"
        5 -> "↑"
        else -> "→"
    }

    fun fetchReadings(email: String, password: String, region: String): Result<List<GlucoseEntity>> = runCatching {
        if (email.isBlank() || password.isBlank()) {
            throw IllegalStateException("Configure email e senha do LibreLinkUp em Configs.")
        }

        var baseUrl = baseUrlForRegion(region)
        val loginBody = json.encodeToString(LibreLoginRequest(email, password))
            .toRequestBody("application/json".toMediaType())

        var loginResp = executeLogin(baseUrl, loginBody)
        if (loginResp.data?.redirect == true && !loginResp.data?.region.isNullOrBlank()) {
            baseUrl = baseUrlForRegion(loginResp.data!!.region!!)
            loginResp = executeLogin(baseUrl, loginBody)
        }

        val token = loginResp.data?.authTicket?.token.orEmpty()
        val userId = loginResp.data?.user?.id.orEmpty()
        if (token.isBlank()) {
            throw IllegalStateException("Falha no login LibreLinkUp (status ${loginResp.status}). Verifique credenciais.")
        }

        val accountId = sha256(userId)

        val connReq = Request.Builder()
            .url("$baseUrl/llu/connections")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Account-Id", accountId)
            .addHeader("product", "llu.android")
            .addHeader("version", "4.17.0")
            .get()
            .build()

        val patientId = client.newCall(connReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val conns = json.decodeFromString<LibreConnectionsResponse>(raw)
            conns.data.firstOrNull()?.patientId
                ?: throw IllegalStateException("Nenhuma conexão de sensor encontrada na conta LibreLinkUp.")
        }

        val graphReq = Request.Builder()
            .url("$baseUrl/llu/connections/$patientId/graph")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Account-Id", accountId)
            .addHeader("product", "llu.android")
            .addHeader("version", "4.17.0")
            .get()
            .build()

        client.newCall(graphReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val graph = json.decodeFromString<LibreGraphResponse>(raw)
            val list = mutableListOf<GlucoseEntity>()
            graph.data?.graphData?.forEach { m ->
                if (m.ValueInMgPerDl > 0) {
                    list += GlucoseEntity(
                        timestampEpochMs = parseLibreTimestamp(m.Timestamp),
                        value = m.ValueInMgPerDl,
                        trendArrow = arrowFromInt(m.TrendArrow)
                    )
                }
            }
            graph.data?.connection?.glucoseMeasurement?.let { m ->
                if (m.ValueInMgPerDl > 0) {
                    list += GlucoseEntity(
                        timestampEpochMs = parseLibreTimestamp(m.Timestamp),
                        value = m.ValueInMgPerDl,
                        trendArrow = arrowFromInt(m.TrendArrow)
                    )
                }
            }
            list.distinctBy { it.timestampEpochMs }
        }
    }

    private fun executeLogin(baseUrl: String, body: okhttp3.RequestBody): LibreLoginResponse {
        val req = Request.Builder()
            .url("$baseUrl/llu/auth/login")
            .addHeader("product", "llu.android")
            .addHeader("version", "4.17.0")
            .post(body)
            .build()
        return client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            json.decodeFromString<LibreLoginResponse>(raw)
        }
    }
}
