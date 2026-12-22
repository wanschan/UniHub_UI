package com.example.applicationoneapp.data

import android.util.Base64
import com.example.applicationoneapp.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 圈子数据客户端 —— Supabase 版（PostgREST + Storage）。
 *
 * 后端由 CloudBase 云函数迁到 Supabase：
 *   - 表：public.circles_posts / circles_likes / circles_comments
 *   - 图片：storage bucket `circles`（public）
 *   - 鉴权：publishable key（sb_publishable_...，旧称 anon key），只放 apikey header；
 *     RLS 策略见 supabase/migrations/20261215140000_init_circles.sql
 *
 * 仍用 HttpURLConnection 手写，不引三方网络库。
 */
object CirclesApi {

    private val base: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY.trim()
    private val restBase: String get() = "$base/rest/v1"
    private val storageBase: String get() = "$base/storage/v1"

    data class RemotePost(
        val id: Long,
        val circle: String,
        val authorName: String,
        val ownerId: String,
        val content: String,
        val images: List<String>,
        val likeCount: Int,
        val commentCount: Int,
        val createdAt: String,
        val likedByMe: Boolean = false,
        /** 作者自定义头像 URL；未设置时 UI 退回首字头像 */
        val authorAvatar: String = "",
    )

    private fun ensureConfigured() {
        if (base.isBlank() || base == "https://YOUR_PROJECT.supabase.co") {
            throw IllegalStateException("未配置 Supabase：请在 local.properties 写 supabase.url")
        }
        if (anonKey.isBlank() || anonKey == "YOUR_SUPABASE_ANON_KEY") {
            throw IllegalStateException("未配置 Supabase：请在 local.properties 写 supabase.anonKey")
        }
    }

    /** 通用 PostgREST 请求。prefer 传 return=representation / resolution=ignore-duplicates / return=minimal */
    private fun request(method: String, path: String, body: String? = null, prefer: String? = null): String {
        ensureConfigured()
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
                throw RuntimeException("Supabase 返回 $code: ${describeError(text).take(200)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun describeError(text: String): String = runCatching {
        val o = JSONObject(text)
        listOf(o.optString("message"), o.optString("hint"), o.optString("details"), o.optString("code"))
            .firstOrNull { it.isNotBlank() } ?: text
    }.getOrElse { text }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun post(path: String, body: JSONObject, prefer: String = "return=minimal"): String =
        request("POST", path, body.toString(), prefer)

    /** 圈子名称统一：旧数据里的「考研互助」视作改名后的「学习互助」 */
    fun normalizeCircle(name: String): String {
        val s = name.trim()
        return if (s == "考研互助") "学习互助" else s
    }

    /** 某圈子在库里可能存在的历史名称（改名前后的值都查） */
    private fun circleAliases(name: String): List<String> {
        val s = name.trim()
        return if (s == "学习互助") listOf("学习互助", "考研互助") else listOf(s)
    }

    /** 拉动态列表。circle 为空表示全部；sort = latest | hot；ownerId 用于返回「我是否点过赞」 */
    fun listPosts(circle: String?, sort: String, ownerId: String = "", limit: Int = 30, offset: Int = 0): List<RemotePost> {
        val qs = StringBuilder("select=*")
        qs.append("&order=")
        qs.append(if (sort == "hot") "like_count.desc,created_at.desc" else "created_at.desc")
        qs.append("&limit=").append(limit).append("&offset=").append(offset)
        if (!circle.isNullOrBlank()) {
            val cName = normalizeCircle(circle)
            val aliases = circleAliases(cName)
            if (aliases.size == 1) {
                qs.append("&circle=eq.").append(enc(aliases[0]))
            } else {
                qs.append("&circle=in.(").append(enc(aliases.joinToString(",") { "\"$it\"" })).append(")")
            }
        }

        val rows = JSONArray(request("GET", "/circles_posts?$qs"))
        val posts = enrich(parsePosts(rows))

        if (ownerId.isNotBlank() && posts.isNotEmpty()) {
            val ids = posts.joinToString(",") { it.id.toString() }
            val likedRows = JSONArray(
                request("GET", "/circles_likes?post_id=in.($ids)&owner_id=eq.${enc(ownerId)}&select=post_id"),
            )
            val likedSet = HashSet<Long>()
            for (i in 0 until likedRows.length()) {
                likedSet.add(likedRows.optJSONObject(i)?.optLong("post_id") ?: continue)
            }
            return posts.map { it.copy(likedByMe = likedSet.contains(it.id)) }
        }
        return posts
    }

    /** 用 profiles 表补齐头像与最新昵称；表未建或查询失败时原样返回，保证圈子流不中断 */
    private fun enrich(posts: List<RemotePost>): List<RemotePost> {
        if (posts.isEmpty()) return posts
        val profiles = runCatching { ProfileApi.getMap(posts.map { it.ownerId }) }.getOrElse { emptyMap() }
        if (profiles.isEmpty()) return posts
        return posts.map { p ->
            val pf = profiles[p.ownerId]
            if (pf == null) p else p.copy(
                authorName = pf.displayName.ifBlank { p.authorName },
                authorAvatar = pf.avatarUrl,
            )
        }
    }

    /** 用户主页：按 owner_id 拉该用户的全部动态（最新在前） */
    fun listPostsByOwner(ownerId: String, limit: Int = 100): List<RemotePost> {
        if (ownerId.isBlank()) return emptyList()
        val qs = "select=*&owner_id=eq.${enc(ownerId)}&order=created_at.desc&limit=$limit"
        val rows = JSONArray(request("GET", "/circles_posts?$qs"))
        return enrich(parsePosts(rows))
    }

    private fun parsePosts(arr: JSONArray): List<RemotePost> {
        val out = ArrayList<RemotePost>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val imgs = ArrayList<String>()
            val imgArr = o.optJSONArray("images")
            if (imgArr != null) {
                for (j in 0 until imgArr.length()) {
                    val u = imgArr.optString(j)
                    if (u.isNotBlank()) imgs.add(u)
                }
            }
            out.add(
                RemotePost(
                    id = o.optLong("id"),
                    circle = normalizeCircle(o.optString("circle")),
                    authorName = o.optString("author_name"),
                    ownerId = o.optString("owner_id"),
                    content = o.optString("content"),
                    images = imgs,
                    likeCount = o.optInt("like_count"),
                    commentCount = o.optInt("comment_count"),
                    createdAt = o.optString("created_at"),
                ),
            )
        }
        return out
    }

    /** 发布动态，返回新建的 post id */
    fun publish(circle: String, content: String, authorName: String, ownerId: String, images: List<String>): Long {
        val body = JSONObject().apply {
            put("circle", circle)
            put("content", content)
            put("author_name", authorName)
            put("owner_id", ownerId)
            put("images", JSONArray(images))
        }
        val text = post("/circles_posts?select=*", body, "return=representation")
        val arr = JSONArray(text)
        return if (arr.length() > 0) arr.optJSONObject(0)?.optLong("id") ?: 0L else 0L
    }

    /** 点赞 / 取消点赞，返回最新 likeCount */
    fun like(postId: Long, ownerId: String, like: Boolean): Int {
        val existing = JSONArray(
            request("GET", "/circles_likes?post_id=eq.$postId&owner_id=eq.${enc(ownerId)}&select=id"),
        )
        if (like && existing.length() == 0) {
            post(
                "/circles_likes",
                JSONObject().apply {
                    put("post_id", postId)
                    put("owner_id", ownerId)
                },
                "resolution=ignore-duplicates",
            )
        } else if (!like && existing.length() > 0) {
            request("DELETE", "/circles_likes?post_id=eq.$postId&owner_id=eq.${enc(ownerId)}")
        }

        val cnt = JSONArray(request("GET", "/circles_likes?post_id=eq.$postId&select=id"))
        val likeCount = cnt.length()
        // 更新已有动态的 like_count 必须用 PATCH（POST 是 INSERT，会插入一条缺 owner_id 的新行报 400）
        request(
            "PATCH",
            "/circles_posts?id=eq.$postId",
            JSONObject().put("like_count", likeCount).toString(),
            "return=minimal",
        )
        return likeCount
    }

    /** 删除自己的动态（URL 过滤 owner_id 实现本人校验） */
    fun delete(postId: Long, ownerId: String) {
        val rows = JSONArray(request("GET", "/circles_posts?id=eq.$postId&owner_id=eq.${enc(ownerId)}&select=id"))
        if (rows.length() == 0) throw RuntimeException("无权删除该动态或动态不存在")

        request("DELETE", "/circles_likes?post_id=eq.$postId")
        request("DELETE", "/circles_comments?post_id=eq.$postId")
        request("DELETE", "/circles_posts?id=eq.$postId&owner_id=eq.${enc(ownerId)}")
    }

    /** 上传图片（base64）到 Supabase Storage 的 circles bucket，返回公开 URL */
    fun uploadImage(base64: String, mime: String, name: String): String {
        ensureConfigured()
        val safeMime = (mime.ifBlank { "image/jpeg" }).lowercase()
        val ext = when (safeMime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "jpg"
        }
        val stem = name.replace(Regex("[^a-zA-Z0-9_-]"), "").take(24).ifEmpty { "img" }
        val key = "${System.currentTimeMillis()}-${(Math.random() * 1e9).toLong()}-$stem.$ext"
        val buf = Base64.decode(base64, Base64.DEFAULT)
        if (buf.isEmpty()) throw RuntimeException("empty image")
        if (buf.size > 8 * 1024 * 1024) throw RuntimeException("image too large (max 8MB)")

        val conn = URL("$storageBase/object/circles/$key").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", anonKey)
            conn.setRequestProperty("Content-Type", safeMime)
            conn.setRequestProperty("x-upsert", "false")
            conn.outputStream.use { it.write(buf) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw RuntimeException("Supabase Storage 返回 $code: ${describeError(err).take(200)}")
            }
        } finally {
            conn.disconnect()
        }
        return "$storageBase/object/public/circles/$key"
    }
}
