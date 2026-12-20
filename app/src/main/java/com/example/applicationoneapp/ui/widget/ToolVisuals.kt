package com.example.applicationoneapp.ui.widget

import android.content.Context
import com.example.applicationoneapp.R
import com.example.applicationoneapp.data.HomeGroups
import com.example.applicationoneapp.data.Plugins

/**
 * 首页「工具」入口的展示信息：标题 / 图标 / 配色。
 *
 * 首页「工具启动」分组和「首页总览」页的常用网格共用这一份映射，
 * 两边各自写一份迟早漂移（同一个插件在两个页面图标不一样）。
 */
object ToolVisuals {

    /** 卡片标题：插件走 Plugins，内置功能走 HomeGroups */
    fun title(id: String): String =
        Plugins.nameOf(id).takeIf { it != id } ?: HomeGroups.title(id)

    /** 图标 drawable 资源 */
    fun iconRes(ctx: Context, id: String): Int = when (id) {
        HomeGroups.ITEM_VPN -> R.drawable.ic_tool_shield
        HomeGroups.ITEM_MATERIALS -> R.drawable.ic_service_material
        HomeGroups.ITEM_PACKAGE -> R.drawable.ic_tool_package
        HomeGroups.ITEM_MAP -> R.drawable.ic_tool_map
        HomeGroups.ITEM_GEO -> R.drawable.ic_tool_geo
        HomeGroups.ITEM_GRADES -> R.drawable.ic_service_grades
        HomeGroups.ITEM_CALENDAR -> R.drawable.ic_service_calendar
        HomeGroups.ITEM_ROOMS -> R.drawable.ic_service_room
        HomeGroups.ITEM_BROWSER -> R.drawable.ic_course
        Plugins.ID_LOCK -> R.drawable.ic_tool_lock
        Plugins.ID_MAP -> R.drawable.ic_tool_map
        Plugins.ID_PICKUP -> R.drawable.ic_tool_package
        Plugins.ID_TAOBAO_PICKUP -> R.drawable.ic_tool_package
        Plugins.ID_DEVTEST -> R.drawable.ic_course
        Plugins.ID_HOMEWORK -> R.drawable.ic_service_homework
        Plugins.ID_VIRTUALLOCATION -> R.drawable.ic_tool_geo
        Plugins.ID_LIBRARY -> R.drawable.ic_book
        else -> Plugins.catalog(ctx)[id]?.let { iconOfRemote(it.icon) } ?: R.drawable.ic_tool_map
    }

    /** 图标配色（背景色资源, 前景色资源） */
    fun tint(ctx: Context, id: String): Pair<Int, Int> = when (id) {
        HomeGroups.ITEM_VPN -> R.color.tint_clay_bg to R.color.tint_clay_fg
        HomeGroups.ITEM_MATERIALS -> R.color.tint_purple_bg to R.color.tint_purple_fg
        HomeGroups.ITEM_PACKAGE -> R.color.tint_sand_bg to R.color.tint_sand_fg
        HomeGroups.ITEM_MAP -> R.color.tint_blue_bg to R.color.tint_blue_fg
        HomeGroups.ITEM_GEO -> R.color.tint_sage_bg to R.color.tint_sage_fg
        HomeGroups.ITEM_GRADES -> R.color.tint_blue_bg to R.color.tint_blue_fg
        HomeGroups.ITEM_CALENDAR -> R.color.tint_sage_bg to R.color.tint_sage_fg
        HomeGroups.ITEM_ROOMS -> R.color.tint_sand_bg to R.color.tint_sand_fg
        HomeGroups.ITEM_BROWSER -> R.color.tint_blue_bg to R.color.tint_blue_fg
        Plugins.ID_LOCK -> R.color.tint_purple_bg to R.color.tint_purple_fg
        Plugins.ID_MAP -> R.color.tint_blue_bg to R.color.tint_blue_fg
        Plugins.ID_PICKUP -> R.color.tint_sand_bg to R.color.tint_sand_fg
        Plugins.ID_TAOBAO_PICKUP -> R.color.tint_clay_bg to R.color.tint_clay_fg
        Plugins.ID_DEVTEST -> R.color.tint_sage_bg to R.color.tint_sage_fg
        Plugins.ID_HOMEWORK -> R.color.tint_sand_bg to R.color.tint_sand_fg
        Plugins.ID_VIRTUALLOCATION -> R.color.tint_clay_bg to R.color.tint_clay_fg
        Plugins.ID_LIBRARY -> R.color.tint_sage_bg to R.color.tint_sage_fg
        else -> Plugins.catalog(ctx)[id]?.let { tintOfRemote(it.tone) }
            ?: (R.color.tint_blue_bg to R.color.tint_blue_fg)
    }

    /** 远程网页插件 manifest 里的图标键 → 本地 drawable */
    private fun iconOfRemote(icon: String): Int = when (icon) {
        "lock" -> R.drawable.ic_tool_lock
        "map" -> R.drawable.ic_tool_map
        "package" -> R.drawable.ic_tool_package
        "course" -> R.drawable.ic_course
        "flask" -> R.drawable.ic_course
        "grade" -> R.drawable.ic_service_grades
        "homework" -> R.drawable.ic_service_homework
        "geo" -> R.drawable.ic_tool_geo
        "library" -> R.drawable.ic_book
        else -> R.drawable.ic_tool_map
    }

    /** 远程网页插件的色调键 → 本地配色 */
    private fun tintOfRemote(tone: String): Pair<Int, Int> = when (tone) {
        "accent" -> R.color.tint_clay_bg to R.color.tint_clay_fg
        "sand" -> R.color.tint_sand_bg to R.color.tint_sand_fg
        "blue" -> R.color.tint_blue_bg to R.color.tint_blue_fg
        "sage" -> R.color.tint_sage_bg to R.color.tint_sage_fg
        else -> R.color.tint_purple_bg to R.color.tint_purple_fg
    }
}
