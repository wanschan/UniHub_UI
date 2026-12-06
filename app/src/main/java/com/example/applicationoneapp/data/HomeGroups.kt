package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit

/**
 * 首页「组」的持久化配置。
 *
 * 首页按「组」分区展示快捷功能：每个组有标题和一组功能，用户可以在
 * 「我 → 设置 → 编辑组」里增删组，也可以在首页「常用」右侧的编辑里增删常用功能。
 *
 * 只存用户改动过的顺序 / 增删结果；没动过的部分用内置默认值兜底，
 * 这样升级后新增的默认功能也能自然出现，不会被旧配置卡死。
 */
object HomeGroups {

    private const val SP = "home_groups"

    /** 功能 id。首页点击时按它路由；也是「常用」与各组的增删粒度 */
    const val ITEM_LOCK = "lock"          // 智能门锁
    const val ITEM_VPN = "vpn"            // 科学上网
    const val ITEM_MATERIALS = "materials" // 资料
    const val ITEM_PACKAGE = "package"    // 取件码
    const val ITEM_MAP = "map"            // 校园地图
    const val ITEM_GEO = "geo"            // 虚拟位置
    const val ITEM_GRADES = "grades"      // 成绩单
    const val ITEM_CALENDAR = "calendar"  // 校历
    const val ITEM_ROOMS = "rooms"        // 空闲教室
    const val ITEM_BROWSER = "browser"    // 课表浏览器

    /** 内置功能目录（id → 展示名）。图标与点击路由在 HomePage 里按 id 映射 */
    val CATALOG = listOf(
        ITEM_LOCK, ITEM_VPN, ITEM_MATERIALS, ITEM_PACKAGE,
        ITEM_MAP, ITEM_GEO, ITEM_GRADES, ITEM_CALENDAR, ITEM_ROOMS, ITEM_BROWSER,
    )

    /** 内置功能的中文名 */
    fun title(id: String): String = when (id) {
        ITEM_LOCK -> "智能门锁"
        ITEM_VPN -> "科学上网"
        ITEM_MATERIALS -> "资料"
        ITEM_PACKAGE -> "取件码"
        ITEM_MAP -> "校园地图"
        ITEM_GEO -> "虚拟位置"
        ITEM_GRADES -> "成绩单"
        ITEM_CALENDAR -> "校历"
        ITEM_ROOMS -> "空闲教室"
        ITEM_BROWSER -> "课表浏览器"
        else -> id
    }

    // ------------------------------------------------------------ 常用

    /** 「常用」组的默认功能（首页初始只放这 4 个） */
    private val DEFAULT_FAVORITES = listOf(ITEM_LOCK, ITEM_VPN, ITEM_MATERIALS, ITEM_PACKAGE)

    private const val KEY_FAVORITES = "favorites"
    private const val KEY_GROUPS = "groups"
    private const val KEY_HIDDEN = "hidden" // 用户删掉的组（不展示）

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 「常用」组当前的功能列表（用户改过就按用户的，否则默认） */
    fun favorites(ctx: Context): List<String> {
        val saved = sp(ctx).getString(KEY_FAVORITES, null) ?: return DEFAULT_FAVORITES
        return decode(saved).filter { it in CATALOG }
    }

    fun saveFavorites(ctx: Context, items: List<String>) {
        sp(ctx).edit(commit = true) { putString(KEY_FAVORITES, encode(items)) }
    }

    // ------------------------------------------------------------ 组

    data class Group(val id: String, val title: String, val items: List<String>)

    /** 内置组（除「常用」外可增删的组）。默认给一组「校园服务」 */
    private fun defaultGroups(): List<Group> = listOf(
        Group("campus", "校园服务", listOf(ITEM_GRADES, ITEM_CALENDAR, ITEM_ROOMS, ITEM_MATERIALS)),
    )

    /** 用户可见的组列表（含常用）。常用固定排第一 */
    fun groups(ctx: Context): List<Group> {
        val saved = sp(ctx).getString(KEY_GROUPS, null)
        val hidden = decode(sp(ctx).getString(KEY_HIDDEN, null) ?: "")
        val built = if (saved == null) defaultGroups() else {
            runCatching {
                decodeGroups(saved).filter { it.id !in hidden }
            }.getOrElse { defaultGroups() }
        }
        return built
    }

    /** 保存组（编辑组页面整体覆盖写） */
    fun saveGroups(ctx: Context, groups: List<Group>) {
        sp(ctx).edit(commit = true) { putString(KEY_GROUPS, encodeGroups(groups)) }
    }

    /** 组 id 是否被用户删除 */
    fun isHidden(ctx: Context, id: String): Boolean =
        id in decode(sp(ctx).getString(KEY_HIDDEN, null) ?: "")

    fun setHidden(ctx: Context, id: String, hide: Boolean) {
        val cur = decode(sp(ctx).getString(KEY_HIDDEN, null) ?: "").toMutableList()
        if (hide) { if (id !in cur) cur.add(id) } else { cur.remove(id) }
        sp(ctx).edit(commit = true) { putString(KEY_HIDDEN, encode(cur)) }
    }

    // ------------------------------------------------------------ 编解码（简单逗号分隔，够用且无外部依赖）

    private fun encode(items: List<String>): String = items.joinToString(",")

    private fun decode(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun encodeGroups(groups: List<Group>): String =
        groups.joinToString("|") { g -> g.id + ":" + g.title + ":" + g.items.joinToString(",") }

    private fun decodeGroups(raw: String): List<Group> =
        raw.split('|').mapNotNull { part ->
            val seg = part.split(':')
            if (seg.size < 3) return@mapNotNull null
            Group(seg[0], seg[1], seg[2].split(',').filter { it.isNotEmpty() && it in CATALOG })
        }
}
