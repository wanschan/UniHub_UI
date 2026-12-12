package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit
import com.example.applicationoneapp.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 远程插件仓库：插件内容放在 GitHub Pages 上，客户端按需下载到本地。
 *
 * 链路：
 *   插件库页面（远端 index.html）fetch manifest.json → 展示插件
 *   点「获取」→ JS Bridge [download] → 这里把 entry 指向的 HTML 存进 filesDir
 *   首页出现卡片 → 点击 → MainActivity 转 WebPluginActivity 打开本地 HTML
 *
 * 更新机制：manifest.json 里的 version 变大后，插件库页面会把按钮变成「更新」，
 * 再次 [download] 覆盖本地文件即可；整个过程不改 APK。
 */
object PluginRepo {

    /** 仓库根地址（build.gradle.kts 从 local.properties 注入，可用 plugin.repoBase 覆盖） */
    val BASE: String = BuildConfig.PLUGIN_REPO_BASE.trimEnd('/') + "/"

    private const val SP = "plugin_repo"
    private const val KEY_VERSIONS = "versions"

    data class PluginMeta(
        val id: String,
        val name: String,
        val desc: String,
        val icon: String,
        val tone: String,
        val version: Int,
        val entry: String,
        val dev: String = "UniHub 官方",
        val cat: String = "实用工具",
        val date: String = "",
        val tags: List<String> = emptyList(),
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id); put("name", name); put("desc", desc)
            put("icon", icon); put("tone", tone); put("version", version)
            put("entry", entry); put("dev", dev); put("cat", cat); put("date", date)
            put("tags", JSONArray(tags))
        }
    }

    // ------------------------------------------------------------ manifest

    fun parseManifest(text: String): List<PluginMeta> {
        val root = JSONObject(text)
        val arr: JSONArray = root.optJSONArray("plugins") ?: JSONArray()
        val out = ArrayList<PluginMeta>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val entry = o.optString("entry")
            if (id.isBlank() || entry.isBlank()) continue
            val tags = ArrayList<String>()
            o.optJSONArray("tags")?.let { ta ->
                for (j in 0 until ta.length()) tags.add(ta.optString(j))
            }
            out.add(
                PluginMeta(
                    id = id,
                    name = o.optString("name", id),
                    desc = o.optString("desc"),
                    icon = o.optString("icon", "package"),
                    tone = o.optString("tone", "ink"),
                    version = o.optInt("version", 1),
                    entry = entry,
                    dev = o.optString("dev", "UniHub 官方"),
                    cat = o.optString("cat", "实用工具"),
                    date = o.optString("date"),
                    tags = tags,
                ),
            )
        }
        return out
    }

    /** 拉取远端 manifest；纯网络操作，调用方需放到后台线程 */
    fun fetchManifest(): List<PluginMeta> {
        val conn = URL(BASE + "manifest.json").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 12_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw RuntimeException("仓库返回 $code")
            return parseManifest(text)
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------ 本地文件

    private fun dir(ctx: Context): File = File(ctx.filesDir, "plugin_repo")

    fun pluginFile(ctx: Context, id: String): File = File(File(dir(ctx), id), "index.html")

    fun hasLocal(ctx: Context, id: String): Boolean = pluginFile(ctx, id).isFile

    /** 下载插件 HTML 到本地。纯网络操作，调用方需放到后台线程。返回本地文件 */
    fun download(ctx: Context, meta: PluginMeta): File {
        val url = if (meta.entry.contains("://")) meta.entry else BASE + meta.entry
        val conn = URL(url).openConnection() as HttpURLConnection
        val bytes: ByteArray
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 12_000
            conn.readTimeout = 20_000
            val code = conn.responseCode
            if (code !in 200..299) throw RuntimeException("下载失败 $code")
            bytes = conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
        if (bytes.isEmpty()) throw RuntimeException("插件内容为空")
        val text = String(bytes, Charsets.UTF_8)
        if (!text.contains("<html", ignoreCase = true)) throw RuntimeException("插件内容不是网页")

        val target = pluginFile(ctx, meta.id)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "index.html.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        recordVersion(ctx, meta.id, meta.version)
        return target
    }

    fun remove(ctx: Context, id: String) {
        val f = pluginFile(ctx, id)
        f.delete()
        f.parentFile?.delete()
        recordVersion(ctx, id, 0)
    }

    // ------------------------------------------------------------ 版本

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun recordVersion(ctx: Context, id: String, version: Int) {
        val map = HashMap(sp(ctx).all.filterValues { it is Int }.mapValues { it.value as Int })
        map[id] = version
        sp(ctx).edit(commit = true) {
            for ((k, v) in map) putInt(k, v)
        }
    }

    /** 本地已装版本；0 表示未下载 */
    fun installedVersion(ctx: Context, id: String): Int = sp(ctx).getInt(id, 0)
}
