package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit

/**
 * 已安装插件集合。
 *
 * 插件库（PluginsActivity 里的 plugins.html）点「获取」时，通过 JS Bridge 调用
 * [install]，把插件 id 写进这里；首页「工具启动」面板据此多渲染一个入口卡片，
 * 点击后由 MainActivity.openItem 按 id 路由到对应 demo 页。
 *
 * 与 HomeGroups 一样只做本地持久化（SharedPreferences），无后端依赖。
 */
object Plugins {

    private const val SP = "plugins"
    private const val KEY_INSTALLED = "installed"

    /** 插件 id。首页按它路由；插件库的 PLUGINS 数组用同名 id */
    const val ID_LOCK = "lock"            // 智能门锁（demo：从插件库获取后部署）
    const val ID_TIMETABLE = "timetable"  // 课程表 Pro（暂未接，先搁置）
    const val ID_MAP = "map"              // 实景地图（demo：落到 CampusMapActivity）
    const val ID_PICKUP = "pickup"        // 多多取件码（打开即直达拼多多取件码页）
    const val ID_DEVTEST = "devtest"      // 开发者测试（课程表流体云预览台）

    data class Plugin(
        val id: String,
        val name: String,
        val desc: String,
        val icon: String, // 见 PluginsActivity / HomePage 的图标映射键
    )

    /** 插件目录：id → 展示信息。新增 demo 在这里补一行即可 */
    val CATALOG = mapOf(
        ID_LOCK to Plugin(ID_LOCK, "智能门锁", "BLE 测试台 · 扫描门锁并开门", "lock"),
        ID_MAP to Plugin(ID_MAP, "实景地图", "3D 校园 · 男生宿舍 6F", "map"),
        ID_PICKUP to Plugin(ID_PICKUP, "多多取件码", "拼多多取件码 · 打开直达", "package"),
        ID_TIMETABLE to Plugin(ID_TIMETABLE, "课程表 Pro", "同步教务课表 · 考试周提醒", "course"),
        ID_DEVTEST to Plugin(ID_DEVTEST, "开发者测试", "课程表流体云 · 预览与免打扰", "flask"),
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 已安装的插件 id（按 CATALOG 顺序，过滤掉目录里不存在的旧数据） */
    fun installed(ctx: Context): List<String> {
        val saved = sp(ctx).getString(KEY_INSTALLED, null) ?: return defaultInstalled()
        val ids = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return ids.filter { it in CATALOG }
    }

    fun isInstalled(ctx: Context, id: String): Boolean = id in installed(ctx)

    fun install(ctx: Context, id: String) {
        if (id !in CATALOG) return
        val cur = installed(ctx).toMutableList()
        if (id !in cur) cur.add(id)
        sp(ctx).edit(commit = true) { putString(KEY_INSTALLED, cur.joinToString(",")) }
    }

    fun uninstall(ctx: Context, id: String) {
        val cur = installed(ctx).filter { it != id }
        sp(ctx).edit(commit = true) { putString(KEY_INSTALLED, cur.joinToString(",")) }
    }

    /**
     * 默认预装：无。所有插件（含实景地图、多多取件码）都需从插件库「获取」后才出现。
     * 约定：新做的插件一律不默认预装，这里保持 emptyList()。
     */
    private fun defaultInstalled(): List<String> = emptyList()
}
