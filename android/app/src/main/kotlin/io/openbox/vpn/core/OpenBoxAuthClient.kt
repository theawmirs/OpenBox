package io.openbox.vpn.core

import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class AuthLoginResult(
    val token: String,
    val username: String
)

data class AuthSubProfile(
    val name: String,
    val group: String,
    val uri: String
)

/**
 * Shared client for the optional OpenBox account backend.
 * Users can log in from Settings to automatically sync the locked "OpenBox" system profile set
 * (all non-OpenVPN configs provided by the server).
 */
object OpenBoxAuthClient {
    const val DEFAULT_BASE_URL = "http://31.57.63.145/openbox-auth"
    const val SYSTEM_SUBSCRIPTION_ID = "openbox-system"
    const val SYSTEM_GROUP_NAME = "OpenBox"

    private val gson = Gson()

    suspend fun login(
        username: String,
        password: String,
        baseUrl: String = DEFAULT_BASE_URL
    ): AuthLoginResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val conn = (URL("$cleanBase/login").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("User-Agent", "OpenBox-Auth/1.0")
        }
        try {
            val payload = gson.toJson(mapOf("username" to username.trim(), "password" to password))
            conn.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JsonParser.parseString(body).asJsonObject.get("error")?.asString }.getOrNull()
                error(msg?.takeIf { it.isNotBlank() } ?: "Login failed (HTTP $code)")
            }
            val obj = JsonParser.parseString(body).asJsonObject
            val token = obj.get("token")?.asString?.takeIf { it.isNotBlank() } ?: error("Server did not return a token")
            val user = obj.get("username")?.asString?.takeIf { it.isNotBlank() } ?: username.trim()
            AuthLoginResult(token, user)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchSystemProfiles(
        token: String,
        baseUrl: String = DEFAULT_BASE_URL
    ): List<AuthSubProfile> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val conn = (URL("$cleanBase/sub").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer ${token.trim()}")
            setRequestProperty("User-Agent", "OpenBox-Auth/1.0")
        }
        try {
            val code = conn.responseCode
            if (code == 401) throw SecurityException("Session expired. Please log in again.")
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            require(code in 200..299) { "Sync failed (HTTP $code)" }
            val obj = JsonParser.parseString(body).asJsonObject
            val arr = obj.getAsJsonArray("profiles") ?: return@withContext emptyList()
            arr.mapNotNull { el ->
                if (!el.isJsonObject) return@mapNotNull null
                val p = el.asJsonObject
                val uri = p.get("uri")?.asString?.trim().orEmpty()
                if (uri.isEmpty() || uri.startsWith("ovpn://", ignoreCase = true)) return@mapNotNull null
                AuthSubProfile(
                    name = p.get("name")?.asString?.trim().orEmpty().ifBlank { "OpenBox" },
                    group = SYSTEM_GROUP_NAME,
                    uri = uri
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun logout(
        token: String,
        baseUrl: String = DEFAULT_BASE_URL
    ) = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext
        val cleanBase = baseUrl.trim().trimEnd('/')
        runCatching {
            val conn = (URL("$cleanBase/logout").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6_000
                readTimeout = 6_000
                setRequestProperty("Authorization", "Bearer ${token.trim()}")
            }
            try {
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}
