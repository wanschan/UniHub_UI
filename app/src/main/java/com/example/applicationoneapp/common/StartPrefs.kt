package com.example.applicationoneapp.common

import android.content.Context
import androidx.core.content.edit

/**
 * 启动页面偏好。
 *
 * 三种模式：
 * - [MODE_TIMETABLE] 启动后直接停在课表
 * - [MODE_TOOLS]     启动后停在首页「工具启动」
 * - [MODE_CUSTOM]    启动后跳到 [target] 指定的位置（Tab 或内置页面）
 */
object StartPrefs {

    private const val SP = "unihub_start"
    private const val KEY_MODE = "start-mode"
    private const val KEY_TARGET = "start-target"

    const val MODE_TIMETABLE = "timetable"
    const val MODE_TOOLS = "tools"
    const val MODE_CUSTOM = "custom"

    const val TAB_HOME = "tab:0"
    const val TAB_TIMETABLE = "tab:1"
    const val TAB_CIRCLES = "tab:2"
    const val TAB_ME = "tab:3"

    const val PAGE_GRADES = "page:grades"
    const val PAGE_CALENDAR = "page:calendar"
    const val PAGE_ROOMS = "page:rooms"
    const val PAGE_MATERIALS = "page:materials"
    const val PAGE_BROWSER = "page:browser"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun mode(ctx: Context): String = sp(ctx).getString(KEY_MODE, MODE_TOOLS) ?: MODE_TOOLS

    fun target(ctx: Context): String =
        sp(ctx).getString(KEY_TARGET, TAB_HOME) ?: TAB_HOME

    /** 真正生效的落点：`tab:N` 或 `page:xxx` */
    fun resolve(ctx: Context): String = when (mode(ctx)) {
        MODE_TIMETABLE -> TAB_TIMETABLE
        MODE_TOOLS -> TAB_HOME
        else -> target(ctx)
    }

    fun setMode(ctx: Context, mode: String) {
        sp(ctx).edit { putString(KEY_MODE, mode) }
    }

    fun setTarget(ctx: Context, target: String) {
        sp(ctx).edit {
            putString(KEY_TARGET, target)
            putString(KEY_MODE, MODE_CUSTOM)
        }
    }

    fun set(ctx: Context, mode: String, target: String? = null) {
        sp(ctx).edit {
            putString(KEY_MODE, mode)
            if (target != null) putString(KEY_TARGET, target)
        }
    }

    fun modeText(ctx: Context): String = when (mode(ctx)) {
        MODE_TIMETABLE -> "课表"
        MODE_CUSTOM -> "自定义 · ${targetText(target(ctx))}"
        else -> "工具"
    }

    fun targetText(target: String): String = when (target) {
        TAB_TIMETABLE -> "课表"
        TAB_CIRCLES -> "圈子"
        TAB_ME -> "我"
        PAGE_GRADES -> "成绩单"
        PAGE_CALENDAR -> "校历"
        PAGE_ROOMS -> "空闲教室"
        PAGE_MATERIALS -> "学习资料"
        PAGE_BROWSER -> "浏览器"
        else -> "首页"
    }

    /** 自定义可选项：标签 + 落点 */
    val CUSTOM_TARGETS: List<Pair<String, String>> = listOf(
        "首页" to TAB_HOME,
        "课表" to TAB_TIMETABLE,
        "圈子" to TAB_CIRCLES,
        "我" to TAB_ME,
        "成绩单" to PAGE_GRADES,
        "校历" to PAGE_CALENDAR,
        "空闲教室" to PAGE_ROOMS,
        "学习资料" to PAGE_MATERIALS,
    )
}
