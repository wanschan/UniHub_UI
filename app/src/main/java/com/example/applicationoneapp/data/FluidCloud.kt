package com.example.applicationoneapp.data

import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * 课程表流体云快照：页面卡片和系统通知栏共用同一份计算结果。
 *
 * [snapshot] 从 [TimetableStore] 取今天 + 当前周的下一节课（或正在上的那节），
 * 算出大字时间/地点、小字课程、橙色倒计时；没导入课表时四项全是 "-"。
 * DND 开关也放这里，供页面按钮与通知栏按钮共用。
 */
object FluidCloud {

    data class Snapshot(
        val time: String,
        val place: String,
        val course: String,
        val countdown: String,
        val empty: Boolean = false,
        val dndOn: Boolean = false,
    ) {
        companion object {
            fun empty(): Snapshot = Snapshot("-", "-", "-", "-", empty = true)
        }
    }

    fun snapshot(ctx: Context): Snapshot = compute(ctx).copy(dndOn = dndOn(ctx))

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

        fun startMin(c: TimetableStore.CourseItem) = periodStartMin(c.start)
        fun endMin(c: TimetableStore.CourseItem) = periodEndMin(c.start + c.span - 1)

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

    /** 节次 → 开始分钟，与课表页作息表一致 */
    private fun periodStartMin(p: Int): Int = when (p) {
        1 -> 8 * 60
        2 -> 9 * 60
        3 -> 10 * 60 + 10
        4 -> 11 * 60 + 10
        5 -> 14 * 60
        6 -> 15 * 60
        7 -> 16 * 60 + 10
        8 -> 17 * 60 + 10
        9 -> 19 * 60
        10 -> 20 * 60
        11 -> 21 * 60
        12 -> 22 * 60
        else -> 8 * 60
    }

    private fun periodEndMin(p: Int): Int = periodStartMin(p) + 50

    private fun hhmm(min: Int): String = "%02d:%02d".format(min / 60, min % 60)

    // ------------------------------------------------------------ 免打扰

    private fun nm(ctx: Context): NotificationManager =
        ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun dndOn(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            nm(ctx).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

    fun dndGranted(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.N || nm(ctx).isNotificationPolicyAccessGranted

    fun setDnd(ctx: Context, on: Boolean): Result<Unit> = runCatching {
        nm(ctx).setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_NONE
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
    }
}
