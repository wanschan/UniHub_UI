package com.example.applicationoneapp.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.example.applicationoneapp.R
import com.example.applicationoneapp.data.HomeGroups
import com.example.applicationoneapp.data.PluginRepo
import com.example.applicationoneapp.data.Plugins

/**
 * 工具入口路由：id → 目标页面。
 *
 * 首页「工具启动」分组和「首页总览」页的常用网格都点同一批 id，路由必须只有一份，
 * 否则同一个插件卡片在两个页面打开的是不同东西。
 *
 * 远程网页插件优先：内容已下载（[PluginRepo.hasLocal]）时，带原生功能的启动器直达原生页，
 * 纯网页插件交给 [WebPluginActivity] 宿主。未实现的 id 统一给一句提示，不留死点击。
 */
object ItemRouter {

    /**
     * 打开某个功能。
     *
     * @param onHint 未实现功能的提示出口。首页传自定义 ToastView，总览页传 null 用系统 Toast。
     */
    fun open(ctx: Context, id: String, onHint: ((String) -> Unit)? = null) {
        if (Plugins.isRemote(ctx, id) && PluginRepo.hasLocal(ctx, id)) {
            val native = WebPluginActivity.nativeClass(id)
            val intent = if (native != null) {
                Intent(ctx, native)
            } else {
                Intent(ctx, WebPluginActivity::class.java).apply {
                    putExtra(WebPluginActivity.EXTRA_ID, id)
                }
            }
            start(ctx, intent)
            return
        }
        when (id) {
            HomeGroups.ITEM_MAP -> start(ctx, Intent(ctx, CampusMapActivity::class.java))
            HomeGroups.ITEM_MATERIALS -> start(ctx, Intent(ctx, MaterialsActivity::class.java))
            HomeGroups.ITEM_GRADES -> start(ctx, Intent(ctx, GradesActivity::class.java))
            HomeGroups.ITEM_CALENDAR -> start(ctx, Intent(ctx, CalendarActivity::class.java))
            HomeGroups.ITEM_ROOMS -> start(ctx, Intent(ctx, EmptyRoomActivity::class.java))
            HomeGroups.ITEM_BROWSER -> start(ctx, Intent(ctx, BrowserActivity::class.java))
            HomeGroups.ITEM_VPN -> start(
                ctx,
                Intent(ctx, BrowserActivity::class.java).apply {
                    putExtra(BrowserActivity.EXTRA_URL, "https://vpn.czjtu.edu.cn")
                },
            )
            HomeGroups.ITEM_PACKAGE -> hint(ctx, onHint, "取件码 · 即将开放")
            HomeGroups.ITEM_GEO -> start(ctx, Intent(ctx, VirtualLocationActivity::class.java))
            // 内置插件：资料库（原生页面，随 app 提供）
            Plugins.ID_LIBRARY -> start(ctx, Intent(ctx, LibraryActivity::class.java))
            // 旧原生功能（门锁/地图/取件码/成绩/学习通作业/开发者测试）没有本地直连路由：
            // 它们只能作为在线插件仓库的网页启动器，从插件库获取后由
            // WebPluginActivity.openNative 白名单调起。
            else -> hint(ctx, onHint, "功能即将开放")
        }
    }

    /** 插件库（「更多」入口） */
    fun openPluginLibrary(ctx: Context) {
        start(ctx, Intent(ctx, PluginsActivity::class.java))
    }

    private fun start(ctx: Context, intent: Intent) {
        ctx.startActivity(intent)
        (ctx as? Activity)?.overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    private fun hint(ctx: Context, onHint: ((String) -> Unit)?, message: String) {
        if (onHint != null) {
            onHint(message)
        } else {
            Toast.makeText(ctx.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
