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
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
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
private data class LibreAuthTicket(
    val token: String = "",
    val expires: Long = 0L
)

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
    val FactoryTimestamp: String? = null,
    val ValueInMgPerDl: Double = 0.0,
    val TrendArrow: Int? = null
)

private data class LibreSession(
    val email: String,
    val passwordHash: String,
    val region: String,
    val baseUrl: String,
    val token: String,
    val accountId: String,
    val patientId: String,
    val expiresAtMs: Long
)

@Singleton
class LibreDirectClient @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json
) {
    companion object {
        private const val DEFAULT_SESSION_TTL_MS = 4L * 60L * 60L * 1000L
        private val LIBRE_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("M/d/yyyy h:mm:ss a", Locale.US)
    }

    @Volatile
    private var cachedSession: LibreSession? = null
    private val sessionLock = Any()

    private fun baseUrlForRegion(region: String): String {
        return when (val r = region.trim().lowercase()) {
            "", "us", "global", "br" -> "https://api.libreview.io"
            "eu", "eu2", "de", "fr", "jp", "ap", "au", "ae", "ca", "la" -> "https://api-$r.libreview.io"
            else -> "https://api.libreview.io"
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun parseLibreTimestampOrNull(ts: String, zoneId: ZoneId): Long? {
        return runCatching { Instant.parse(ts).toEpochMilli() }.getOrElse {
            runCatching {
                LocalDateTime.parse(ts, LIBRE_DATE_FORMATTER).atZone(zoneId).toInstant().toEpochMilli()
            }.getOrNull()
        }
    }

    private fun parseMeasurementTimestamp(m: LibreMeasurement): Long? {
        val factoryTs = m.FactoryTimestamp
        if (!factoryTs.isNullOrBlank()) {
            parseLibreTimestampOrNull(factoryTs, ZoneOffset.UTC)?.let { return it }
        }
        if (m.Timestamp.isBlank()) return null
        return parseLibreTimestampOrNull(m.Timestamp, ZoneId.systemDefault())
    }

    private fun arrowFromInt(trend: Int?): String = when (trend) {
        1 -> "↓"
        2 -> "↘"
        3 -> "→"
        4 -> "↗"
        5 -> "↑"
        else -> "→"
    }

    private fun getOrCreateSession(email: String, password: String, region: String): LibreSession {
        val now = System.currentTimeMillis()
        val passwordHash = sha256(password)
        cachedSession?.let { session ->
            if (session.email == email && session.passwordHash == passwordHash &&
                session.region == region && now < session.expiresAtMs
            ) {
                return session
            }
        }
        return synchronized(sessionLock) {
            val currentNow = System.currentTimeMillis()
            cachedSession?.let { session ->
                if (session.email == email && session.passwordHash == passwordHash &&
                    session.region == region && currentNow < session.expiresAtMs
                ) {
                    return@synchronized session
                }
            }
            val created = loginAndCreateSession(email, password, passwordHash, region)
            cachedSession = created
            created
        }
    }

    private fun invalidateSession() {
        synchronized(sessionLock) {
            cachedSession = null
        }
    }

    private fun loginAndCreateSession(
        email: String,
        password: String,
        passwordHash: String,
        region: String
    ): LibreSession {
        var baseUrl = baseUrlForRegion(region)
        val loginBody = json.encodeToString(LibreLoginRequest(email, password))
            .toRequestBody("application/json".toMediaType())

        var loginResp = executeLogin(baseUrl, loginBody)
        if (loginResp.data?.redirect == true && !loginResp.data?.region.isNullOrBlank()) {
            baseUrl = baseUrlForRegion(loginResp.data!!.region!!)
            loginResp = executeLogin(baseUrl, loginBody)
        }

        if (loginResp.status == 4) {
            throw IllegalStateException(
                "Termos de Uso pendentes no LibreLinkUp. Abra o aplicativo oficial LibreLinkUp, aceite os novos termos e tente novamente."
            )
        }

        val token = loginResp.data?.authTicket?.token.orEmpty()
        val userId = loginResp.data?.user?.id.orEmpty()
        if (token.isBlank()) {
            throw IllegalStateException("Falha no login LibreLinkUp (status ${loginResp.status}). Verifique credenciais.")
        }

        val ticketExpires = loginResp.data?.authTicket?.expires ?: 0L
        val expiresAtMs = if (ticketExpires > 0L) {
            if (ticketExpires < 10_000_000_000L) ticketExpires * 1000L else ticketExpires
        } else {
            System.currentTimeMillis() + DEFAULT_SESSION_TTL_MS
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
            if (!resp.isSuccessful) {
                throw IllegalStateException("Erro HTTP ${resp.code} ao buscar conexões LibreLinkUp.")
            }
            val raw = resp.body?.string().orEmpty()
            val conns = json.decodeFromString<LibreConnectionsResponse>(raw)
            conns.data.firstOrNull()?.patientId
                ?: throw IllegalStateException("Nenhuma conexão de sensor encontrada na conta LibreLinkUp.")
        }

        return LibreSession(
            email = email,
            passwordHash = passwordHash,
            region = region,
            baseUrl = baseUrl,
            token = token,
            accountId = accountId,
            patientId = patientId,
            expiresAtMs = expiresAtMs
        )
    }

    private fun buildGraphRequest(session: LibreSession): Request {
        return Request.Builder()
            .url("${session.baseUrl}/llu/connections/${session.patientId}/graph")
            .addHeader("Authorization", "Bearer ${session.token}")
            .addHeader("Account-Id", session.accountId)
            .addHeader("product", "llu.android")
            .addHeader("version", "4.17.0")
            .get()
            .build()
    }

    fun fetchReadings(email: String, password: String, region: String): Result<List<GlucoseEntity>> = runCatching {
        if (email.isBlank() || password.isBlank()) {
            throw IllegalStateException("Configure email e senha do LibreLinkUp em Configs.")
        }

        var session = getOrCreateSession(email, password, region)
        var resp = client.newCall(buildGraphRequest(session)).execute()
        if (resp.code == 401 || resp.code == 403) {
            resp.close()
            invalidateSession()
            session = getOrCreateSession(email, password, region)
            resp = client.newCall(buildGraphRequest(session)).execute()
        }

        resp.use { graphResp ->
            if (!graphResp.isSuccessful) {
                throw IllegalStateException("Erro HTTP ${graphResp.code} ao buscar leituras LibreLinkUp.")
            }
            val raw = graphResp.body?.string().orEmpty()
            val graph = json.decodeFromString<LibreGraphResponse>(raw)
            val list = mutableListOf<GlucoseEntity>()
            graph.data?.graphData?.forEach { m ->
                val ts = parseMeasurementTimestamp(m)
                if (m.ValueInMgPerDl > 0 && ts != null) {
                    list += GlucoseEntity(
                        timestampEpochMs = ts,
                        value = m.ValueInMgPerDl,
                        trendArrow = arrowFromInt(m.TrendArrow)
                    )
                }
            }
            graph.data?.connection?.glucoseMeasurement?.let { m ->
                val ts = parseMeasurementTimestamp(m)
                if (m.ValueInMgPerDl > 0 && ts != null) {
                    list += GlucoseEntity(
                        timestampEpochMs = ts,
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
            if (!resp.isSuccessful) {
                throw IllegalStateException("Erro HTTP ${resp.code} no login LibreLinkUp.")
            }
            val raw = resp.body?.string().orEmpty()
            json.decodeFromString<LibreLoginResponse>(raw)
        }
    }
}
