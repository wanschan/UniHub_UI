package com.example.applicationoneapp.data

import com.example.applicationoneapp.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 圈子云函数 HTTP 客户端。
 *
 * 后端是 CloudBase 云函数中间层（HTTP Function），网关入口匿名可访问。
 * 这里用 HttpURLConnection 手写，不额外引入网络库。
 */
object CirclesApi {

    private val base: String = BuildConfig.CIRCLES_API_BASE.trimEnd('/')

    /** 远程动态数据模型 */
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
    )

    private fun request(method: String, path: String, body: String? = null): String {
        val url = URL(base + path)
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw RuntimeException("服务器返回 $code: ${text.take(200)}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val text = request("POST", path, body.toString())
        return JSONObject(text)
    }

    /** 拉动态列表。circle 为空表示全部；sort = latest | hot；ownerId 用于返回「我是否点过赞」 */
    fun listPosts(circle: String?, sort: String, ownerId: String = "", limit: Int = 30, offset: Int = 0): List<RemotePost> {
        val qs = StringBuilder()
        if (!circle.isNullOrBlank()) qs.append("circle=").append(URLEncoder.encode(circle, "UTF-8"))
        qs.append(if (qs.isEmpty()) "" else "&").append("sort=").append(sort)
        qs.append("&limit=").append(limit).append("&offset=").append(offset)
        if (ownerId.isNotBlank()) qs.append("&ownerId=").append(URLEncoder.encode(ownerId, "UTF-8"))
        val text = request("GET", "/posts?$qs")
        val root = JSONObject(text)
        val arr = root.optJSONArray("posts") ?: JSONArray()
        return parsePosts(arr)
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
                    circle = o.optString("circle"),
                    authorName = o.optString("authorName"),
                    ownerId = o.optString("ownerId"),
                    content = o.optString("content"),
                    images = imgs,
                    likeCount = o.optInt("likeCount"),
                    commentCount = o.optInt("commentCount"),
                    createdAt = o.optString("createdAt"),
                    likedByMe = o.optBoolean("likedByMe"),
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
            put("authorName", authorName)
            put("ownerId", ownerId)
            put("images", JSONArray(images))
        }
        val resp = post("/posts", body)
        val p = resp.optJSONObject("post")
        return p?.optLong("id") ?: 0L
    }

    /** 点赞 / 取消点赞，返回最新 likeCount */
    fun like(postId: Long, ownerId: String, like: Boolean): Int {
        val body = JSONObject().apply {
            put("postId", postId)
            put("ownerId", ownerId)
            put("like", like)
        }
        val resp = post("/like", body)
        return resp.optInt("likeCount")
    }

    /** 删除自己的动态（服务端校验 owner），非本人返回错误 */
    fun delete(postId: Long, ownerId: String) {
        val body = JSONObject().apply {
            put("postId", postId)
            put("ownerId", ownerId)
        }
        post("/delete", body)
    }

    /** 上传图片（base64），返回公开 URL；失败抛异常 */
    fun uploadImage(base64: String, mime: String, name: String): String {
        val body = JSONObject().apply {
            put("base64", base64)
            put("mime", mime)
            put("name", name)
        }
        val resp = post("/upload", body)
        return resp.optString("url")
    }
}
