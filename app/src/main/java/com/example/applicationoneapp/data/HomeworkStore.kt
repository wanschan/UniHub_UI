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
 * 作业数据仓库（首页总览页「最近的作业」）。
 *
 * 当前没有教务作业接口，数据来源是本地存储：[save] 写入，读不到时用 [demo] 兜底，
 * 保证页面永远有一张可读的卡片而不是空白。后续接上抓取链路时只改写入侧，
 * 页面不需要动。
 *
 * 存储格式：JSON 数组 `[{course,title,due}]`，`due` 是毫秒时间戳。
 */
object HomeworkStore {

    private const val SP = "unihub_homework"
    private const val KEY_ITEMS = "items"

    /** 一条作业。[course] 课程名，[title] 完整标题（空则由课程名拼），[dueAt] 截止时间戳 */
    data class Homework(val course: String, val title: String, val dueAt: Long) {

        /** 卡片副标题用：「概率论与数理统计A 的作业」 */
        val displayName: String
            get() = if (title.isBlank()) "$course 的作业" else title
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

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
                if (course.isEmpty() && title.isEmpty()) continue
                if (due <= 0L) continue
                out.add(Homework(course = course, title = title, dueAt = due))
            }
            out
        }.getOrElse { emptyList() }
    }

    fun save(ctx: Context, items: List<Homework>) {
        val arr = JSONArray()
        items.forEach { h ->
            arr.put(
                JSONObject().apply {
                    put("course", h.course)
                    put("title", h.title)
                    put("due", h.dueAt)
                }
            )
        }
        sp(ctx).edit(commit = true) { putString(KEY_ITEMS, arr.toString()) }
    }

    /** 清空（回到兜底示例） */
    fun clear(ctx: Context) {
        sp(ctx).edit(commit = true) { remove(KEY_ITEMS) }
    }

    /**
     * 最近要交的一条：优先取「还没截止」里最早截止的；全部过期则取截止时间最晚的一条
     * （页面上会显示「已截止」，而不是整块消失）。没有任何真实数据时给 [demo]。
     */
    fun nearest(ctx: Context, now: Long = System.currentTimeMillis()): Homework? {
        val all = load(ctx)
        if (all.isEmpty()) return demo(now)
        val pending = all.filter { it.dueAt > now }.minByOrNull { it.dueAt }
        return pending ?: all.maxByOrNull { it.dueAt }
    }

    /**
     * 兜底示例：概率论与数理统计A，截止「明天 14:29」。
     *
     * 时间按当前时刻动态算，不写死日期，这样任何时候打开都不会显示成
     * 「已截止 / 还有0分钟」这种死数据。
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
     * 倒计时文案，与设计稿一致：「还有1天19小时截止」。
     *
     * 不足一天降到小时 + 分，不足一小时降到分钟，过期给「已截止」。
     * 数字之间不空格——设计稿就是这么排的。
     */
    fun countdownText(dueAt: Long, now: Long = System.currentTimeMillis()): String {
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

    /** 截止时间文案：`11-26 14:29` */
    fun dueText(dueAt: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(dueAt))
}
