package com.example.applicationoneapp.data

import com.example.applicationoneapp.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * 资料库服务端（Supabase PostgREST + Storage）。
 *
 * 表：public.library_items；文件：storage bucket `library`（public）。
 * 建表与策略见 supabase/migrations/20261220140000_library_items.sql。
 *
 * 与 CirclesApi 同一套鉴权：publishable key 只放 apikey header。
 * 所有方法阻塞，调用方放在后台线程执行并自行 catch。
 */
object LibraryRemote {

    private val base: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
    private val restBase: String get() = "$base/rest/v1"
    private val storageBase: String get() = "$base/storage/v1"

    /** 与 library_items 表一一对应的一行 */
    data class Row(
        val id: String,
        val category: String,
        val title: String,
        val description: String,
        val fileName: String,
        val fileUrl: String,
        val size: Long,
        val uploader: String,
        val ownerId: String,
        val createdAt: Long,
    )

    private fun ensureConfigured() {
        if (base.isBlank() || base == "https://YOUR_PROJECT.supabase.co") {
            throw IllegalStateException("未配置 Supabase：请在 local.properties 写 supabase.url")
        }
        if (anonKey.isBlank() || anonKey == "YOUR_SUPABASE_ANON_KEY") {
            throw IllegalStateException("未配置 Supabase：请在 local.properties 写 supabase.anonKey")
        }
    }

    private fun describeError(text: String): String = runCatching {
        val o = JSONObject(text)
        listOf(o.optString("message"), o.optString("hint"), o.optString("details"), o.optString("error"))
            .firstOrNull { it.isNotBlank() } ?: text
    }.getOrElse { text }

    /** 把「没跑建库 SQL」的原始报错翻译成一句能照做的提示 */
    private fun explainError(text: String): String {
        val msg = describeError(text)
        val lower = msg.lowercase(Locale.US)
        if (lower.contains("bucket not found") || lower.contains("nosuchbucket")) {
            return "服务端缺少 library 存储桶：请在 Supabase SQL Editor 运行 supabase/migrations/20261220140000_library_items.sql"
        }
        if (msg.contains("library_items") || text.contains("PGRST205")) {
            return "服务端缺少 library_items 表：请在 Supabase SQL Editor 运行 supabase/migrations/20261220140000_library_items.sql"
        }
        return msg
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    /** 通用 PostgREST 请求 */
    private fun request(method: String, path: String, body: String? = null, prefer: String? = null): String {
        ensureConfigured()
        val conn = URL(restBase + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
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
                throw RuntimeException("Supabase 返回 $code: ${explainError(text).take(300)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** 拉取全部上传资料（按上传时间倒序） */
    fun list(limit: Int = 200): List<Row> {
        val text = request("GET", "/library_items?select=*&order=created_at.desc&limit=$limit")
        val arr = JSONArray(text)
        val out = ArrayList<Row>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isEmpty()) continue
            out.add(
                Row(
                    id = id,
                    category = o.optString("category"),
                    title = o.optString("title"),
                    description = o.optString("description"),
                    fileName = o.optString("file_name"),
                    fileUrl = o.optString("file_url"),
                    size = o.optLong("size", 0L),
                    uploader = o.optString("uploader"),
                    ownerId = o.optString("owner_id"),
                    createdAt = parseIsoTime(o.optString("created_at")),
                ),
            )
        }
        return out
    }

    /**
     * 上传文件到 Storage 并登记元数据。
     * 文件流式写入，避免把大文件整个读进内存。
     */
    fun upload(
        id: String,
        category: String,
        title: String,
        description: String,
        source: File,
        fileName: String,
        mime: String,
        uploader: String,
        ownerId: String,
    ): Row {
        ensureConfigured()
        val safeMime = mime.ifBlank { "application/octet-stream" }
        val ext = extOfName(fileName)
        val key = if (ext.isEmpty()) id else "$id.$ext"
        val objectUrl = "$storageBase/object/library/${enc(key)}"
        val len = source.length()
        if (len <= 0L) throw IllegalStateException("文件内容为空")

        // 1) 文件本体 → Storage bucket `library`
        val conn = URL(objectUrl).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 300_000
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(len)
            conn.setRequestProperty("apikey", anonKey)
            conn.setRequestProperty("Content-Type", safeMime)
            conn.setRequestProperty("x-upsert", "true")
            source.inputStream().use { src -> conn.outputStream.use { dst -> src.copyTo(dst, 256 * 1024) } }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw RuntimeException("文件上传失败（HTTP $code）：${explainError(err).take(300)}")
            }
        } finally {
            conn.disconnect()
        }
        val publicUrl = "$storageBase/object/public/library/$key"

        // 2) 元数据 → library_items 表
        val body = JSONObject().apply {
            put("id", id)
            put("category", category)
            put("title", title)
            put("description", description)
            put("file_name", fileName)
            put("file_url", publicUrl)
            put("size", len)
            put("uploader", uploader)
            put("owner_id", ownerId)
        }
        val text = request("POST", "/library_items?select=*", body.toString(), "return=representation")
        val arr = JSONArray(text)
        val o = arr.optJSONObject(0)
        return if (o != null) {
            Row(
                id = o.optString("id").ifEmpty { id },
                category = o.optString("category").ifEmpty { category },
                title = o.optString("title").ifEmpty { title },
                description = o.optString("description"),
                fileName = o.optString("file_name").ifEmpty { fileName },
                fileUrl = o.optString("file_url").ifEmpty { publicUrl },
                size = o.optLong("size", len),
                uploader = o.optString("uploader").ifEmpty { uploader },
                ownerId = o.optString("owner_id").ifEmpty { ownerId },
                createdAt = parseIsoTime(o.optString("created_at")),
            )
        } else {
            Row(
                id = id,
                category = category,
                title = title,
                description = description,
                fileName = fileName,
                fileUrl = publicUrl,
                size = len,
                uploader = uploader,
                ownerId = ownerId,
                createdAt = System.currentTimeMillis(),
            )
        }
    }

    /**
     * 删除资料：表行按 id + owner_id 过滤（本人校验），再删 Storage 里的文件。
     * 非本人或不存在时抛异常。
     */
    fun delete(id: String, ownerId: String, fileUrl: String) {
        val rows = JSONArray(
            request("GET", "/library_items?id=eq.${enc(id)}&owner_id=eq.${enc(ownerId)}&select=id"),
        )
        if (rows.length() == 0) throw RuntimeException("无权删除该资料或资料不存在")
        request("DELETE", "/library_items?id=eq.${enc(id)}&owner_id=eq.${enc(ownerId)}")

        val marker = "/object/public/library/"
        val key = fileUrl.substringAfter(marker, "")
        if (key.isNotEmpty()) {
            runCatching { deleteObject(key) }
        }
    }

    private fun deleteObject(key: String) {
        val conn = URL("$storageBase/object/library/${enc(key)}").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "DELETE"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("apikey", anonKey)
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    private fun extOfName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot >= fileName.length - 1) return ""
        return fileName.substring(dot + 1).replace(Regex("[^A-Za-z0-9]"), "").take(8)
    }

    /** Supabase timestamptz（如 2026-12-20T05:30:00.123456+00:00）→ 毫秒时间戳 */
    private fun parseIsoTime(raw: String): Long {
        val s = raw.trim()
        if (s.length < 19) return 0L
        return try {
            val zone = when {
                s.endsWith("Z") -> "UTC"
                s.length >= 25 && (s[19] == '+' || s[19] == '-') -> {
                    val sign = s[19]
                    val hh = s.substring(20, 22).toIntOrNull() ?: 0
                    val mm = s.substring(23, 25).toIntOrNull() ?: 0
                    String.format(Locale.US, "GMT%c%02d:%02d", sign, hh, mm)
                }
                else -> "UTC"
            }
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone(zone)
            }
            fmt.parse(s.substring(0, 19))?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}
