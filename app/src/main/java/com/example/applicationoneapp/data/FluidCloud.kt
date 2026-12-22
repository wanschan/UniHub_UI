package com.example.applicationoneapp.data

import android.content.Context

/**
 * 课程表流体云快照：页面卡片和系统通知栏共用同一份数据。
 *
 * [snapshot] 从 [TimetableStore] 取今天 + 当前周的下一节课（或正在上的那节），
 * 算出大字时间/地点、小字课程、橙色倒计时；没导入课表时四项全是 "-"。
 *
 * 开发者测试页允许把样例改成任意内容：改过的样例存到 SharedPreferences，
 * 页面预览和下拉通知栏都通过 [display] 取数（有自定义样例用样例，否则用课表实时计算）。
 */
object FluidCloud {

    data class Snapshot(
        val time: String,
        val place: String,
        val course: String,
        val countdown: String,
        val empty: Boolean = false,
    ) {
        companion object {
            fun empty(): Snapshot = Snapshot("-", "-", "-", "-", empty = true)
        }
    }

    private const val SP_SAMPLE = "fluid_cloud_sample"
    private const val K_CUSTOM = "custom"
    private const val K_TIME = "time"
    private const val K_PLACE = "place"
    private const val K_COURSE = "course"
    private const val K_COUNTDOWN = "countdown"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP_SAMPLE, Context.MODE_PRIVATE)

    /** 页面卡片 / 通知栏统一入口：优先自定义样例 */
    fun display(ctx: Context): Snapshot = custom(ctx) ?: snapshot(ctx)

    /** 自定义样例；没改过返回 null */
    fun custom(ctx: Context): Snapshot? {
        val p = sp(ctx)
        if (!p.getBoolean(K_CUSTOM, false)) return null
        return Snapshot(
            time = p.getString(K_TIME, "") ?: "",
            place = p.getString(K_PLACE, "") ?: "",
            course = p.getString(K_COURSE, "") ?: "",
            countdown = p.getString(K_COUNTDOWN, "") ?: "",
        )
    }

    fun saveCustom(ctx: Context, s: Snapshot) {
        sp(ctx).edit()
            .putBoolean(K_CUSTOM, true)
            .putString(K_TIME, s.time)
            .putString(K_PLACE, s.place)
            .putString(K_COURSE, s.course)
            .putString(K_COUNTDOWN, s.countdown)
            .apply()
    }

    fun clearCustom(ctx: Context) {
        sp(ctx).edit().remove(K_CUSTOM).apply()
    }

    fun snapshot(ctx: Context): Snapshot = compute(ctx)

    private fun compute(ctx: Context): Snapshot {
        val courses = TimetableStore.load(ctx)
        if (courses.isEmpty()) return Snapshot.empty()

        val cal = java.util.Calendar.getInstance()
        val day = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7 + 1 // 1 = 周一
        val week = TimetableStore.currentWeek(ctx)
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)

        val todays = courses.filter {
            it.day == day && TimetableStore.weekMatches(it.weeks, week)
        }.sortedBy { it.start }
        if (todays.isEmpty()) return Snapshot.empty()

        fun startMin(c: TimetableStore.CourseItem) = TimetableStore.periodStartMin(ctx, c.start)
        fun endMin(c: TimetableStore.CourseItem) =
            TimetableStore.periodEndMin(ctx, c.start + c.span - 1)

        val ongoing = todays.firstOrNull { nowMin in startMin(it) until endMin(it) }
        val next = todays.firstOrNull { nowMin < startMin(it) }
        val target = next ?: ongoing
            ?: return Snapshot("-", "-", "-", "今日课程已结束")

        val left = startMin(target) - nowMin
        val countdown = when {
            left in 1..59 -> "还有 $left 分钟上课"
            left >= 60 -> "还有 ${left / 60} 小时 ${left % 60} 分钟上课"
            else -> "${hhmm(startMin(target))} 正在上课"
        }
        return Snapshot(
            time = "${hhmm(startMin(target))} – ${hhmm(endMin(target))}",
            place = target.place.ifBlank { "-" },
            course = target.name,
            countdown = countdown,
        )
    }

    /** 分钟 → `HH:mm`，与课表页同一种写法 */
    private fun hhmm(min: Int): String = TimetableStore.formatHhmm(min)
}
