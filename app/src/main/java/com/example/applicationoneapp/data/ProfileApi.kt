package com.example.applicationoneapp.data

import android.util.Base64
import com.example.applicationoneapp.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 用户资料客户端 —— Supabase 版（PostgREST + Storage）。
 *
 * 表：public.profiles（owner_id / display_name / avatar_url）
 * 图片：storage bucket `avatars`（public）
 * 建表脚本：supabase/migrations/20261221190000_profiles.sql
 *
 * 未执行建表脚本时，读接口返回空、写接口抛 404；圈子动态仍按本地 author_name 展示，
 * 不会因此崩掉。
 */
object ProfileApi {

    data class UserProfile(
        val ownerId: String,
        val displayName: String = "",
        val avatarUrl: String = "",
    )

    private val base: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
    private val restBase: String get() = "$base/rest/v1"
    private val storageBase: String get() = "$base/storage/v1"

    private fun request(method: String, path: String, body: String? = null, prefer: String? = null): String {
        if (base.isBlank() || anonKey.isBlank()) {
            throw IllegalStateException("未配置 Supabase：请在 local.properties 写 supabase.url / supabase.anonKey")
        }
        val conn = URL(restBase + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("apikey", anonKey)
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (prefer != null) conn.setRequestProperty("Prefer", prefer)
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw RuntimeException("Supabase 返回 $code: ${text.take(160)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun parse(o: JSONObject): UserProfile = UserProfile(
        ownerId = o.optString("owner_id"),
        displayName = o.optString("display_name"),
        avatarUrl = o.optString("avatar_url"),
    )

    /** 读单个用户资料；表不存在或没有该行时返回 null。 */
    fun get(ownerId: String): UserProfile? {
        if (ownerId.isBlank()) return null
        val rows = JSONArray(request("GET", "/profiles?owner_id=eq.${enc(ownerId)}&select=*&limit=1"))
        if (rows.length() == 0) return null
        return parse(rows.optJSONObject(0) ?: return null)
    }

    /** 按 owner_id 批量读，供动态流一次补齐头像 / 最新昵称。失败时返回空表（降级）。 */
    fun getMap(ownerIds: Collection<String>): Map<String, UserProfile> {
        val ids = ownerIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val inList = ids.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" }
        val rows = JSONArray(request("GET", "/profiles?owner_id=in.(${enc(inList)})&select=*"))
        val out = HashMap<String, UserProfile>(rows.length())
        for (i in 0 until rows.length()) {
            val p = parse(rows.optJSONObject(i) ?: continue)
            if (p.ownerId.isNotBlank()) out[p.ownerId] = p
        }
        return out
    }

    /** 写入 / 更新资料（PostgREST upsert）。avatarUrl 传空串等于恢复默认头像。 */
    fun save(ownerId: String, displayName: String, avatarUrl: String) {
        if (ownerId.isBlank()) return
        val body = JSONObject().apply {
            put("owner_id", ownerId)
            put("display_name", displayName)
            put("avatar_url", avatarUrl)
        }
        request(
            "POST",
            "/profiles?on_conflict=owner_id",
            body.toString(),
            "resolution=merge-duplicates,return=minimal",
        )
    }

    /** 上传头像到 avatars bucket，返回公开 URL。同一用户重复上传会覆盖旧文件。 */
    fun uploadAvatar(base64: String, mime: String, ownerId: String): String {
        val safeMime = (mime.ifBlank { "image/jpeg" }).lowercase()
        val ext = when (safeMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "jpg"
        }
        val buf = Base64.decode(base64, Base64.DEFAULT)
        if (buf.isEmpty()) throw RuntimeException("empty image")
        if (buf.size > 4 * 1024 * 1024) throw RuntimeException("image too large (max 4MB)")

        val key = "avatar-${Math.abs(ownerId.hashCode())}-${System.currentTimeMillis()}.$ext"
        val conn = URL("$storageBase/object/avatars/$key").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", anonKey)
            conn.setRequestProperty("Content-Type", safeMime)
            conn.setRequestProperty("x-upsert", "true")
            conn.outputStream.use { it.write(buf) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw RuntimeException("Supabase Storage 返回 $code: ${err.take(160)}")
            }
        } finally {
            conn.disconnect()
        }
        return "$storageBase/object/public/avatars/$key"
    }
}
