package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 作业数据仓库（学习通作业插件 + 首页总览页「最近的作业」共用）。
 *
 * 数据来源：学习通作业列表页（[HomeworkParser] 解析后经 [save] 写入），
 * 只做「截止提醒」——不缓存题目、不上传答案，作答跳回学习通原页面。
 *
 * 存储格式：JSON 数组 `[{course,title,due,status,url}]`，`due` 是毫秒时间戳，
 * 0 表示页面没给截止时间。旧版本只有 `{course,title,due}`，读的时候缺省补空。
 */
object HomeworkStore {

    private const val SP = "unihub_homework"
    private const val KEY_ITEMS = "items"
    private const val KEY_UPDATED = "updated-at"
    private const val KEY_SOURCE = "source"

    /** 状态归一后的取值。页面上的文案五花八门，展示与筛选统一用这几个 */
    const val STATUS_TODO = "todo"
    const val STATUS_DONE = "done"
    const val STATUS_MARKING = "marking"

    /**
     * 一条作业。
     *
     * @param course 课程名（页面上抓到的课程名，抓不到时为空）
     * @param title  作业标题（空则由课程名拼出「XX 的作业」）
     * @param dueAt  截止时间戳；0 表示页面没给截止时间
     * @param status [STATUS_TODO] / [STATUS_DONE] / [STATUS_MARKING] / 空（未知）
     * @param url    学习通对应的作业页地址，点卡片时用它跳回原页面作答
     */
    data class Homework(
        val course: String,
        val title: String,
        val dueAt: Long,
        val status: String = "",
        val url: String = "",
    ) {

        /** 卡片副标题用：「概率论与数理统计A 的作业」 */
        val displayName: String
            get() = if (title.isBlank()) "$course 的作业" else title

        /** 已交 / 待批阅都算「不用再做了」 */
        val isDone: Boolean get() = status == STATUS_DONE || status == STATUS_MARKING

        /** 有截止时间且已经过期 */
        fun isOverdue(now: Long = System.currentTimeMillis()): Boolean =
            dueAt > 0L && dueAt <= now && !isDone
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 课程卡片 / 导航 / 状态文案被误存成作业时的黑名单（旧版本可能已经把这类脏数据写进本机） */
    private val JUNK_TEXT = setOf(
        "课程已结束", "课程已开始", "课程结束", "已结束", "已截止", "已过期", "全部",
        "已完成", "未完成", "未交", "已交", "待批阅", "已批阅", "待评分", "已评分",
        "作业", "考试", "智能分析", "查看", "详情", "进入课程", "课程门户",
        "任务", "章节", "讨论", "资料",
    )

    /** 读库时顺手清掉老版本落下的脏条目（如「课程已结束 · 01-01 23:59」） */
    private fun isJunkEntry(course: String, title: String): Boolean {
        if (title.isNotEmpty()) {
            if (title in JUNK_TEXT) return true
            if (!title.contains("作业") && (title.contains("已结束") || title.contains("已截止"))) return true
        }
        if (course in JUNK_TEXT) return true
        if (title.isEmpty() && (course.contains("已结束") || course.contains("已截止"))) return true
        return false
    }

    fun load(ctx: Context): List<Homework> {
        val raw = sp(ctx).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<Homework>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val course = o.optString("course").trim()
                val title = o.optString("title").trim()
                val due = o.optLong("due", 0L)
                val status = o.optString("status").trim()
                val url = o.optString("url").trim()
                if (course.isEmpty() && title.isEmpty()) continue
                if (isJunkEntry(course, title)) continue
                out.add(
                    Homework(course = course, title = title, dueAt = due, status = status, url = url)
                )
            }
            out
        }.getOrElse { emptyList() }
    }

    fun save(ctx: Context, items: List<Homework>, source: String = "") {
        writeItems(ctx, items)
        sp(ctx).edit(commit = true) {
            putLong(KEY_UPDATED, System.currentTimeMillis())
            putString(KEY_SOURCE, source)
        }
    }

    /**
     * 合并导入（全部学科批量导入用）：新抓到的条目录入并按「链接 / 课程+标题」覆盖旧条目，
     * 这次没打开成功的课程，旧条目不删 —— 只提醒，不因为一次抓取失败把清单清空。
     */
    fun merge(ctx: Context, items: List<Homework>, source: String = ""): List<Homework> {
        val merged = LinkedHashMap<String, Homework>()
        fun keyOf(h: Homework): String =
            if (h.url.isNotBlank()) h.url.lowercase() else (h.course + "|" + h.title).lowercase()
        load(ctx).forEach { merged[keyOf(it)] = it }
        items.forEach { merged[keyOf(it)] = it }
        val out = merged.values.toList()
        save(ctx, out, source)
        return out
    }

    /**
     * 删掉一条（作业页长按菜单用）。只改清单，不动「上次导入时间」——
     * 删一条不该让「12-14 17:20 导入」变成删除的时刻。
     */
    fun remove(ctx: Context, item: Homework) {
        writeItems(ctx, load(ctx).filter { it != item })
    }

    private fun writeItems(ctx: Context, items: List<Homework>) {
        val arr = JSONArray()
        items.forEach { h ->
            arr.put(
                JSONObject().apply {
                    put("course", h.course)
                    put("title", h.title)
                    put("due", h.dueAt)
                    put("status", h.status)
                    put("url", h.url)
                }
            )
        }
        sp(ctx).edit(commit = true) { putString(KEY_ITEMS, arr.toString()) }
    }

    fun clear(ctx: Context) {
        sp(ctx).edit(commit = true) {
            remove(KEY_ITEMS)
            remove(KEY_UPDATED)
            remove(KEY_SOURCE)
        }
    }

    fun updatedAt(ctx: Context): Long = sp(ctx).getLong(KEY_UPDATED, 0L)

    fun source(ctx: Context): String = sp(ctx).getString(KEY_SOURCE, "").orEmpty()

    /** 列表页副标题用：`12 条 · 3 条待交` */
    fun summary(ctx: Context, now: Long = System.currentTimeMillis()): String {
        val all = load(ctx)
        if (all.isEmpty()) return "从学习通导入 · 只做截止提醒"
        val pending = all.count { !it.isDone && (it.dueAt == 0L || it.dueAt > now) }
        return "${all.size} 条 · $pending 条待交"
    }

    /** 导入时间文案：`12-14 17:20 导入` */
    fun importedText(ctx: Context): String {
        val at = updatedAt(ctx)
        if (at <= 0L) return "尚未导入"
        return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at)) + " 导入"
    }

    /**
     * 最近要交的一条：先看「没交且没截止」里最早的，再看「没交且已过期」里最晚的；
     * 都没有就取全部里截止最晚的一条（页面显示「已交 / 已截止」而不是整块消失）。
     * 完全没有导入过时返回 null，调用方决定要不要给示例。
     */
    fun nearest(ctx: Context, now: Long = System.currentTimeMillis()): Homework? {
        val all = load(ctx)
        if (all.isEmpty()) return null
        val pending = all.filter { !it.isDone && it.dueAt > now }.minByOrNull { it.dueAt }
        if (pending != null) return pending
        val overdue = all.filter { !it.isDone }.maxByOrNull { it.dueAt }
        if (overdue != null) return overdue
        return all.maxByOrNull { it.dueAt }
    }

    /**
     * 兜底示例：概率论与数理统计A，截止「明天 14:29」。
     *
     * 时间按当前时刻动态算，不写死日期，这样任何时候打开都不会显示成
     * 「已截止 / 还有0分钟」这种死数据。只在完全没导入过时用。
     */
    fun demo(now: Long = System.currentTimeMillis()): Homework {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 29)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return Homework(
            course = "概率论与数理统计A",
            title = "概率论与数理统计A 的作业",
            dueAt = cal.timeInMillis,
        )
    }

    /**
     * 倒计时文案：「还有1天19小时截止」。
     *
     * 不足一天降到小时 + 分，不足一小时降到分钟，过期给「已截止」。
     * 没有截止时间（dueAt = 0）时给「无截止时间」。
     */
    fun countdownText(dueAt: Long, now: Long = System.currentTimeMillis()): String {
        if (dueAt <= 0L) return "无截止时间"
        val left = dueAt - now
        if (left <= 0L) return "已截止"
        val day = left / 86_400_000L
        val hour = left % 86_400_000L / 3_600_000L
        val minute = left % 3_600_000L / 60_000L
        return when {
            day > 0 -> "还有${day}天${hour}小时截止"
            hour > 0 -> "还有${hour}小时${minute}分截止"
            minute > 0 -> "还有${minute}分钟截止"
            else -> "还有不到1分钟截止"
        }
    }

    /** 截止时间文案：`11-26 14:29`；没有截止时间时给「无截止时间」 */
    fun dueText(dueAt: Long): String =
        if (dueAt <= 0L) "无截止时间"
        else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(dueAt))

    /** 状态文案（存储值 → 页面显示） */
    fun statusLabel(status: String): String = when (status) {
        STATUS_DONE -> "已交"
        STATUS_MARKING -> "待批阅"
        STATUS_TODO -> "待交"
        else -> ""
    }

    /**
     * 把页面上的状态文案归一到存储值。
     * 「已完成 / 已提交 / 已交」算交过；「待批阅 / 已批阅 / 已评分」是老师那边的事。
     */
    fun normalizeStatus(text: String): String {
        val t = text.replace(" ", "")
        return when {
            t.contains("待批") || t.contains("批阅中") || t.contains("评分中") -> STATUS_MARKING
            t.contains("已完成") || t.contains("已交") || t.contains("已提交") ||
                t.contains("已批阅") || t.contains("已评分") -> STATUS_DONE
            t.contains("未交") || t.contains("未完成") || t.contains("待完成") ||
                t.contains("未开始") || t.contains("进行中") || t.contains("待做") -> STATUS_TODO
            else -> ""
        }
    }
}
