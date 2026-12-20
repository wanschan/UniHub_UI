package com.example.applicationoneapp.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale

/** 学科门类（教育部 12 个门类，对应鸿蒙版 LibraryStore.LIBRARY_CATEGORIES） */
val LIBRARY_CATEGORIES: List<String> = listOf(
    "哲学", "经济学", "法学", "教育学", "文学", "历史学",
    "理学", "工学", "农学", "医学", "管理学", "艺术学",
)

/**
 * 资料库数据层（对应鸿蒙 data/LibraryStore.ets）：
 * 内置 24 份示例资料 + 服务端上传资料（Supabase library_items / Storage bucket library）。
 *
 * 上传：文件先复制进本机沙箱 filesDir/library，再传到 Storage 并登记表行；
 * 元数据缓存到 SharedPreferences，其他设备刷新列表后按 file_url 下载即可查看。
 * 上传文件在服务端公开可读；删除只允许本人（owner_id 校验）。
 */
object LibraryStore {

    /** 一份资料；fileUrl 为空表示仅本机存在（旧版本机上传） */
    data class LibraryItem(
        val id: String,
        val category: String,
        val title: String,
        val desc: String,
        val fileName: String,
        val filePath: String,
        val fileUrl: String = "",
        val size: Long,
        val uploader: String,
        val ownerId: String,
        val createdAt: Long,
        val sample: Boolean = false,
    )

    /** 拆出动态里的关联资料信息：body 为纯正文，itemId/itemTitle 为挂的资料（无则空串） */
    data class LinkedContent(
        val body: String,
        val itemId: String,
        val itemTitle: String,
    )

    private const val SP = "library"
    private const val KEY_ITEMS = "items"
    private const val MB = 1024L * 1024L
    private const val DAY = 24L * 60L * 60L * 1000L
    private val SEED_NOW: Long = System.currentTimeMillis()

    /** 圈子动态正文末尾的关联资料标记（存 Supabase 现有 content 字段，不改表结构） */
    const val LINK_MARK = "\n\n[unihub:library] "

    /** 指向资料库内某份资料的站内链接前缀 */
    const val LINK_PREFIX = "unihub://library/"

    private fun seed(
        id: String,
        category: String,
        title: String,
        desc: String,
        fileName: String,
        sizeMb: Double,
        uploader: String,
        daysAgo: Int,
    ): LibraryItem = LibraryItem(
        id = id,
        category = category,
        title = title,
        desc = desc,
        fileName = fileName,
        filePath = "",
        size = Math.round(sizeMb * MB),
        uploader = uploader,
        ownerId = "seed",
        createdAt = SEED_NOW - daysAgo * DAY,
        sample = true,
    )

    /** 内置示例资料：每个学科门类两份，展示分类与卡片样式 */
    private val SAMPLES: List<LibraryItem> = listOf(
        seed("s01", "哲学", "哲学导论 课堂笔记整理", "整理自课堂板书与课件，覆盖形而上学、认识论与伦理学的基本问题。",
            "哲学导论_课堂笔记.pdf", 2.1, "林知远", 1),
        seed("s02", "哲学", "马克思主义基本原理 期末复习手册", "核心概念、原理与常考辨析题整理，附答题框架。",
            "马原_期末复习手册.pdf", 1.6, "苏晚", 3),

        seed("s03", "经济学", "微观经济学 图形与公式速查", "供需曲线、弹性、消费者选择与市场结构一页速查。",
            "微观经济学_速查.pdf", 1.8, "陈一鸣", 2),
        seed("s04", "经济学", "计量经济学 Stata 上机实验指南", "含数据清洗、回归命令与结果解读，适合实验课参考。",
            "计量经济学_Stata实验.zip", 6.4, "何嘉禾", 5),

        seed("s05", "法学", "宪法学 核心法条与案例汇编", "基本权利、国家机构相关法条与典型宪法案例梳理。",
            "宪法学_法条与案例.pdf", 3.2, "周明哲", 2),
        seed("s06", "法学", "民法总论 期末背诵清单", "民事主体、民事法律行为、代理与诉讼时效重点。",
            "民法总论_背诵清单.docx", 0.9, "许清和", 6),

        seed("s07", "教育学", "教育学原理 重点梳理", "教育目的、课程、教学与师生关系核心知识框架。",
            "教育学原理_重点.pdf", 1.3, "丁若溪", 4),
        seed("s08", "教育学", "教育心理学 考点速记", "学习理论、动机、迁移与个体差异高频考点汇总。",
            "教育心理学_考点速记.pdf", 1.5, "丁若溪", 7),

        seed("s09", "文学", "中国古代文学史 作品选读笔记", "先秦至明清代表作家作品脉络与名句赏析。",
            "古代文学史_作品选读.pdf", 2.6, "顾言", 1),
        seed("s10", "文学", "现当代文学 名词解释汇总", "文学社团、思潮与代表作家作品的名词解释模板。",
            "现当代文学_名词解释.docx", 0.7, "顾言", 8),

        seed("s11", "历史学", "中国近代史 时间轴整理", "从鸦片战争到新中国成立的重要事件时间轴。",
            "中国近代史_时间轴.pdf", 1.5, "沈砚", 3),
        seed("s12", "历史学", "世界史 大事年表（中英对照）", "按世纪排列的世界史大事年表，含英文术语对照。",
            "世界史_大事年表.pdf", 2.4, "沈砚", 9),

        seed("s13", "理学", "高等数学 期末复习提纲（上）", "极限、导数、积分与应用题型全归纳。",
            "高等数学上_复习提纲.pdf", 3.0, "陆星野", 1),
        seed("s14", "理学", "线性代数 公式手册", "行列式、矩阵、特征值与二次型公式速查。",
            "线性代数_公式手册.pdf", 1.2, "陆星野", 4),

        seed("s15", "工学", "计算机组成原理 期末复习提纲", "数据表示、指令系统、存储层次与流水线重点。",
            "计组_期末复习提纲.pdf", 3.2, "江屿", 2),
        seed("s16", "工学", "数据结构与算法 面试高频题解", "链表、树、图与动态规划高频题思路与代码。",
            "数据结构_面试高频题解.zip", 4.8, "江屿", 5),

        seed("s17", "农学", "植物生理学 实验报告模板", "光合作用、蒸腾作用与矿质营养实验报告模板。",
            "植物生理学_实验模板.docx", 0.5, "宋禾", 6),
        seed("s18", "农学", "遗传学 知识点框架", "孟德尔定律、连锁互换与基因突变知识框架图。",
            "遗传学_知识框架.pdf", 1.4, "宋禾", 10),

        seed("s19", "医学", "系统解剖学 速记图谱", "骨学、关节学与内脏学重点结构标注版图谱。",
            "系统解剖学_速记图谱.pdf", 8.6, "白芷", 2),
        seed("s20", "医学", "生理学 名词解释全集", "细胞生理、血液、循环与神经生理名词解释。",
            "生理学_名词解释.pdf", 1.1, "白芷", 7),

        seed("s21", "管理学", "管理学原理 案例分析汇编", "计划、组织、领导与控制职能的经典案例与答题要点。",
            "管理学原理_案例分析.pdf", 2.2, "程远", 3),
        seed("s22", "管理学", "会计学基础 分录练习题", "常见经济业务会计分录练习及参考答案。",
            "会计学基础_分录练习.docx", 0.9, "程远", 8),

        seed("s23", "艺术学", "中国美术史 名作精讲", "按朝代梳理代表画家、作品与艺术流派。",
            "中国美术史_名作精讲.pdf", 5.1, "叶青", 4),
        seed("s24", "艺术学", "设计基础 色彩构成参考", "色彩三要素、对比与调和配色案例合集。",
            "设计基础_色彩构成.zip", 3.7, "叶青", 11),
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 读取全部资料：服务端缓存（含旧版本机上传）+ 示例，按上传时间倒序 */
    fun list(ctx: Context): List<LibraryItem> =
        (saved(ctx) + SAMPLES).sortedByDescending { it.createdAt }

    /** 本机缓存的已上传资料（来自服务端；旧版本机上传也在这里，fileUrl 为空） */
    fun saved(ctx: Context): List<LibraryItem> {
        val raw = sp(ctx).getString(KEY_ITEMS, null)
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<LibraryItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title")
                if (title.isEmpty()) continue
                out.add(
                    LibraryItem(
                        id = o.optString("id").ifEmpty { "lib$i" },
                        category = o.optString("category").ifEmpty { LIBRARY_CATEGORIES[0] },
                        title = title,
                        desc = o.optString("desc"),
                        fileName = o.optString("fileName"),
                        filePath = o.optString("filePath"),
                        fileUrl = o.optString("fileUrl"),
                        size = o.optLong("size", 0L),
                        uploader = o.optString("uploader").ifEmpty { "同学" },
                        ownerId = o.optString("ownerId"),
                        createdAt = o.optLong("createdAt", 0L),
                        sample = false,
                    ),
                )
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return out
    }

    private fun saveSaved(ctx: Context, items: List<LibraryItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            arr.put(
                JSONObject().apply {
                    put("id", it.id)
                    put("category", it.category)
                    put("title", it.title)
                    put("desc", it.desc)
                    put("fileName", it.fileName)
                    put("filePath", it.filePath)
                    put("fileUrl", it.fileUrl)
                    put("size", it.size)
                    put("uploader", it.uploader)
                    put("ownerId", it.ownerId)
                    put("createdAt", it.createdAt)
                },
            )
        }
        sp(ctx).edit(commit = true) { putString(KEY_ITEMS, arr.toString()) }
    }

    /**
     * 上传资料：文件复制到本机沙箱 filesDir/library → 上传 Supabase Storage → 写入 library_items 表。
     * 上传失败抛异常（由页面 toast），并清掉本次的本地副本，不留「只在本机」的假上传。
     * 可能涉及大文件，调用方放在后台线程执行。
     */
    fun addUpload(
        ctx: Context,
        category: String,
        title: String,
        desc: String,
        source: Uri,
        fileName: String,
        uploader: String,
        ownerId: String,
    ): LibraryItem {
        if (ownerId.isBlank()) throw IllegalStateException("请先登录后再上传资料")
        val dir = File(ctx.filesDir, "library")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("无法创建资料目录")

        val id = "lib" + System.currentTimeMillis() + "-" + (Math.random() * 1_000_000).toInt()
        var ext = ""
        val dot = fileName.lastIndexOf('.')
        if (dot >= 0 && dot < fileName.length - 1) {
            ext = fileName.substring(dot + 1).replace(Regex("[^A-Za-z0-9]"), "").take(8)
        }
        val dest = File(dir, id + if (ext.isNotEmpty()) ".$ext" else "")

        val input = ctx.contentResolver.openInputStream(source)
            ?: throw IllegalStateException("无法读取所选文件")
        input.use { src ->
            dest.outputStream().use { dst -> src.copyTo(dst, 256 * 1024) }
        }
        val size = dest.length()
        if (size <= 0L) {
            runCatching { dest.delete() }
            throw IllegalStateException("文件内容为空")
        }

        val safeName = fileName.trim().ifEmpty { "未命名文件" }
        val cleanTitle = title.trim()
        val cleanDesc = desc.trim()
        val row = try {
            LibraryRemote.upload(
                id = id,
                category = category,
                title = cleanTitle,
                description = cleanDesc,
                source = dest,
                fileName = safeName,
                mime = mimeOf(safeName),
                uploader = uploader,
                ownerId = ownerId,
            )
        } catch (e: Exception) {
            runCatching { dest.delete() }
            throw IllegalStateException("上传到服务端失败：${e.message ?: "网络错误"}")
        }

        val item = LibraryItem(
            id = id,
            category = category,
            title = cleanTitle,
            desc = cleanDesc,
            fileName = safeName,
            filePath = dest.absolutePath,
            fileUrl = row.fileUrl,
            size = size,
            uploader = uploader,
            ownerId = ownerId,
            createdAt = if (row.createdAt > 0L) row.createdAt else System.currentTimeMillis(),
            sample = false,
        )
        val saved = saved(ctx).toMutableList()
        saved.add(0, item)
        saveSaved(ctx, saved)
        return item
    }

    /**
     * 从服务端刷新资料列表并写回本地缓存（阻塞，调用方在后台线程）。
     * 旧版本机上传（fileUrl 为空）不丢：服务端没有的继续留在缓存里。
     */
    fun refresh(ctx: Context): List<LibraryItem> {
        val rows = LibraryRemote.list()
        val existing = saved(ctx)
        val byId = existing.associateBy { it.id }
        val merged = rows.map { row ->
            val localPath = byId[row.id]?.filePath
                ?.takeIf { it.isNotEmpty() && File(it).length() > 0L }
                .orEmpty()
            LibraryItem(
                id = row.id,
                category = row.category.ifEmpty { LIBRARY_CATEGORIES[0] },
                title = row.title,
                desc = row.description,
                fileName = row.fileName,
                filePath = localPath,
                fileUrl = row.fileUrl,
                size = row.size,
                uploader = row.uploader.ifEmpty { "同学" },
                ownerId = row.ownerId,
                createdAt = row.createdAt,
                sample = false,
            )
        }
        val remoteIds = rows.map { it.id }.toSet()
        val legacy = existing.filter { it.fileUrl.isEmpty() && it.id !in remoteIds }
        saveSaved(ctx, merged + legacy)
        return list(ctx)
    }

    /** 这份资料在本机的文件位置；别的设备上传的资料在下载前不存在 */
    fun localFile(ctx: Context, item: LibraryItem): File {
        if (item.filePath.isNotEmpty()) return File(item.filePath)
        val dir = File(ctx.filesDir, "library")
        val dot = item.fileName.lastIndexOf('.')
        val ext = if (dot >= 0 && dot < item.fileName.length - 1) {
            item.fileName.substring(dot + 1).replace(Regex("[^A-Za-z0-9]"), "").take(8)
        } else ""
        return File(dir, item.id + if (ext.isNotEmpty()) ".$ext" else "")
    }

    /**
     * 把服务端资料下载到本机沙箱（阻塞，调用方在后台线程）。
     * 已有本地文件直接返回；下载先写 .part 再改名，避免半截文件被当成已缓存。
     */
    fun download(ctx: Context, item: LibraryItem): File {
        val dest = localFile(ctx, item)
        if (dest.exists() && dest.length() > 0L) return dest
        if (item.fileUrl.isEmpty()) throw IllegalStateException("这份资料没有可下载的文件")
        val parent = dest.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("无法创建资料目录")
        }
        val tmp = File(parent, dest.name + ".part")
        if (tmp.exists()) runCatching { tmp.delete() }
        val conn = URL(item.fileUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 300_000
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("下载失败（HTTP $code）")
            conn.inputStream.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst, 256 * 1024) } }
        } finally {
            conn.disconnect()
        }
        if (tmp.length() <= 0L) {
            runCatching { tmp.delete() }
            throw IllegalStateException("下载的文件为空")
        }
        if (dest.exists()) runCatching { dest.delete() }
        if (!tmp.renameTo(dest)) {
            runCatching { tmp.delete() }
            throw IllegalStateException("无法保存下载的文件")
        }
        return dest
    }

    /** 删除本人上传的资料：先删服务端（表行 + Storage），再删本机缓存与文件 */
    fun remove(ctx: Context, id: String, ownerId: String): Boolean {
        val saved = saved(ctx).toMutableList()
        val idx = saved.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val target = saved[idx]
        if (ownerId.isBlank() || target.ownerId != ownerId) return false
        if (target.fileUrl.isNotEmpty()) {
            LibraryRemote.delete(target.id, ownerId, target.fileUrl)
        }
        saved.removeAt(idx)
        saveSaved(ctx, saved)
        val path = target.filePath
        if (path.isNotEmpty()) runCatching { File(path).delete() }
        val cached = localFile(ctx, target)
        if (cached.absolutePath != path) runCatching { cached.delete() }
        return true
    }

    // ------------------------------------------------------------ 资料关联（圈子动态挂资料）

    /** 指向资料库内某份资料的站内链接 */
    fun itemLink(id: String): String = LINK_PREFIX + id

    /** 取站内链接里的资料 id；不是站内链接返回空串 */
    fun linkItemId(link: String): String {
        val s = link.trim()
        if (s.startsWith(LINK_PREFIX)) return s.substring(LINK_PREFIX.length).trim()
        return ""
    }

    /** 按 id 在全部资料（本机上传 + 示例）里找一份 */
    fun find(ctx: Context, id: String): LibraryItem? {
        if (id.isEmpty()) return null
        return list(ctx).firstOrNull { it.id == id }
    }

    /** 给圈子动态正文挂上关联资料（id 为空表示不挂；重复调用先去掉旧标记） */
    fun attachLink(content: String, id: String, title: String): String {
        val body = splitLink(content).body.trim()
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return body
        val safeTitle = title.replace(Regex("[\\r\\n]+"), " ").trim()
        return body + LINK_MARK + safeTitle + " | " + itemLink(cleanId)
    }

    /** 把动态正文拆成纯正文 + 关联资料 id/标题；没有标记时原样返回 */
    fun splitLink(content: String): LinkedContent {
        val idx = content.lastIndexOf(LINK_MARK)
        if (idx < 0) return LinkedContent(content, "", "")
        val tail = content.substring(idx + LINK_MARK.length)
        val sep = tail.lastIndexOf(" | ")
        if (sep < 0) return LinkedContent(content, "", "")
        val title = tail.substring(0, sep).trim()
        val id = linkItemId(tail.substring(sep + 3))
        if (id.isEmpty()) return LinkedContent(content, "", "")
        return LinkedContent(
            body = content.substring(0, idx),
            itemId = id,
            itemTitle = title.ifEmpty { "资料库资料" },
        )
    }

    // ------------------------------------------------------------ 展示辅助

    /** 扩展名（大写，最多 4 个字符） */
    fun extOf(fileName: String): String {
        val i = fileName.lastIndexOf('.')
        if (i < 0 || i >= fileName.length - 1) return "FILE"
        return fileName.substring(i + 1).uppercase(Locale.US).take(4)
    }

    /** 扩展名对应的色板索引（0..5：蓝 / 紫 / 沙 / 陶 / 鼠尾草 / 玫瑰） */
    fun extTint(fileName: String): Int = when (extOf(fileName)) {
        "PDF" -> 3
        "DOC", "DOCX" -> 0
        "PPT", "PPTX" -> 2
        "XLS", "XLSX" -> 4
        "ZIP", "RAR", "7Z" -> 1
        "PNG", "JPG", "JPEG", "GIF" -> 5
        else -> 0
    }

    /** 学科门类对应的色板索引 */
    fun categoryTint(category: String): Int {
        val i = LIBRARY_CATEGORIES.indexOf(category)
        return if (i >= 0) i % 6 else 0
    }

    fun mimeOf(fileName: String): String = when (extOf(fileName)) {
        "PDF" -> "application/pdf"
        "PNG" -> "image/png"
        "JPG", "JPEG" -> "image/jpeg"
        "GIF" -> "image/gif"
        "TXT", "MD" -> "text/plain"
        "DOC" -> "application/msword"
        "DOCX" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "PPT" -> "application/vnd.ms-powerpoint"
        "PPTX" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "XLS" -> "application/vnd.ms-excel"
        "XLSX" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ZIP" -> "application/zip"
        else -> "application/octet-stream"
    }

    fun sizeText(bytes: Long): String = when {
        bytes <= 0L -> "—"
        bytes < 1024L -> "$bytes B"
        bytes < MB -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / MB.toDouble())
    }

    fun timeText(ms: Long): String {
        if (ms <= 0L) return ""
        val diff = System.currentTimeMillis() - ms
        if (diff in 0L until 60_000L) return "刚刚"
        if (diff in 0L until 3_600_000L) return "${diff / 60_000L} 分钟前"
        if (diff in 0L until 86_400_000L) return "${diff / 3_600_000L} 小时前"
        val d = Calendar.getInstance().apply { timeInMillis = ms }
        val now = Calendar.getInstance()
        val md = "${d.get(Calendar.MONTH) + 1}月${d.get(Calendar.DAY_OF_MONTH)}日"
        return if (d.get(Calendar.YEAR) == now.get(Calendar.YEAR)) {
            md
        } else {
            "${d.get(Calendar.YEAR)}年$md"
        }
    }

    /** 从系统文件选择器返回的 URI 里取文件名（失败返回空串） */
    fun fileNameOf(ctx: Context, uri: Uri): String {
        var name = ""
        try {
            ctx.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = c.getString(idx) ?: ""
                }
            }
        } catch (_: Exception) {
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: ""
        }
        return name
    }

    /** 读取待上传文件的大小（未知返回 0） */
    fun sourceSize(ctx: Context, uri: Uri): Long {
        try {
            ctx.contentResolver.query(
                uri, arrayOf(OpenableColumns.SIZE), null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx)
                }
            }
        } catch (_: Exception) {
        }
        return 0L
    }
}
