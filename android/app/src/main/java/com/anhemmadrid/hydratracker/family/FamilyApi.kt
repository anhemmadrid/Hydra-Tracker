package com.anhemmadrid.hydratracker.family

import com.anhemmadrid.hydratracker.BuildConfig
import com.anhemmadrid.hydratracker.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class FamilyError(message: String, val status: Int = 0) : Exception(message)

// One lock per process: the app and the background receiver each build a FamilyApi but share the stored session,
// and two parallel refreshes with the same refresh token would be rejected as reuse.
private val authLock = Mutex()

/**
 * Minimal Supabase client: anonymous sign-in = device identity, everything else is an RPC
 * (see supabase/migrations). The server checks link + permission on every call.
 */
class FamilyApi(private val prefs: Prefs) {
    private val base = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val key = BuildConfig.SUPABASE_KEY

    val configured get() = base.isNotEmpty() && key.isNotEmpty()

    suspend fun rpc(name: String, body: JSONObject = JSONObject()): Any {
        if (!configured) throw FamilyError("Chưa cấu hình máy chủ người nhà cho bản cài này.")
        val token = token()
        return try {
            call("/rest/v1/rpc/$name", body, token)
        } catch (e: FamilyError) {
            if (e.status != 401) throw e
            // Expired JWT: refresh once. If the session is gone for good, refresh() cleared it and token() registers anew
            // (old family links stay on the server under the old identity and show as ended).
            val fresh = try { refresh(token) } catch (r: FamilyError) { if (r.status == 401) token() else throw r }
            call("/rest/v1/rpc/$name", body, fresh)
        }
    }

    private suspend fun token(): String = authLock.withLock {
        prefs.accessToken ?: run {
            val session = call("/auth/v1/signup", JSONObject(), null) as JSONObject
            store(session)
        }
    }

    private suspend fun refresh(stale: String): String = authLock.withLock {
        if (prefs.accessToken != stale) return@withLock prefs.accessToken!! // another call refreshed already
        val rt = prefs.refreshToken
        val session = try {
            if (rt == null) null else call("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", rt), null) as? JSONObject
        } catch (e: FamilyError) {
            if (e.status == 0) throw e // offline: keep the session and retry later
            null
        }
        if (session == null) {
            // Rejected for good: start a fresh device identity instead of failing forever.
            prefs.accessToken = null
            prefs.refreshToken = null
            throw FamilyError("Phiên kết nối người nhà đã hết. Hãy ghép nối lại.", 401)
        }
        store(session)
    }

    private fun store(session: JSONObject): String = try {
        storeOrThrow(session)
    } catch (e: org.json.JSONException) {
        throw FamilyError("Chưa kết nối được máy chủ. Đang chờ kết nối lại.")
    }

    private fun storeOrThrow(session: JSONObject): String {
        val access = session.getString("access_token")
        prefs.accessToken = access
        prefs.refreshToken = session.getString("refresh_token")
        return access
    }

    private suspend fun call(path: String, body: JSONObject, bearer: String?): Any = withContext(Dispatchers.IO) {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.doOutput = true
            conn.setRequestProperty("apikey", key)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            if (bearer != null) conn.setRequestProperty("Authorization", "Bearer $bearer")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val status = conn.responseCode
            val text = (if (status < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (status >= 400) {
                val err = runCatching { JSONObject(text) }.getOrNull()
                val message = err?.optString("message").orEmpty()
                val expired = status == 401 || message.contains("JWT", ignoreCase = true)
                // Only our own RPC messages (raise exception → P0001, permission → 42501) are written for users.
                val ours = err?.optString("code") in setOf("P0001", "42501")
                throw FamilyError(if (!expired && ours && message.isNotEmpty()) message else "Thao tác chưa thực hiện được.", if (expired) 401 else status)
            }
            val trimmed = text.trim()
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).also { o ->
                    if (o.has("error") && o.opt("error") is String) throw FamilyError(o.getString("error"), 409)
                }
                trimmed.startsWith("[") -> JSONArray(trimmed)
                else -> throw FamilyError("Chưa kết nối được máy chủ. Đang chờ kết nối lại.")
            }
        } catch (e: IOException) {
            throw FamilyError("Chưa kết nối được máy chủ. Đang chờ kết nối lại.")
        } catch (e: org.json.JSONException) {
            // e.g. a Wi-Fi login page answering instead of the server
            throw FamilyError("Chưa kết nối được máy chủ. Đang chờ kết nối lại.")
        } finally {
            conn.disconnect()
        }
    }
}
