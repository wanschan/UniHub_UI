package com.example.applicationoneapp.common

import android.content.Context
import android.graphics.Typeface

/**
 * 全局字体缓存。
 *
 * 华文中宋（STZhongsong，`assets/fonts/stzhongs.ttf` 约 12MB）只加载一次：
 * 多个页面各自 `Typeface.createFromAsset` 会在内存里留多份字形表，
 * 低端机上直接几十兆。所有要用「华文中宋」的地方都从这里取。
 */
object Fonts {

    @Volatile
    private var zhongsong: Typeface? = null

    @Volatile
    private var tried = false

    /**
     * 华文中宋。[ctx] 用 applicationContext 即可。
     * 资源缺失 / 系统不支持时返回 null，调用方退回 [display]。
     */
    fun zhongsong(ctx: Context): Typeface? {
        if (tried) return zhongsong
        synchronized(this) {
            if (!tried) {
                zhongsong = runCatching {
                    Typeface.createFromAsset(ctx.applicationContext.assets, "fonts/stzhongs.ttf")
                }.getOrNull()
                tried = true
            }
        }
        return zhongsong
    }

    /**
     * 页头大字用字面：华文中宋；加载失败退回 serif（同样有衬线，观感一致）。
     * 传 [bold] = true 走系统合成粗体，中文笔画会略微发糊，大字场景按需使用。
     */
    fun display(ctx: Context, bold: Boolean = false): Typeface {
        val base = zhongsong(ctx) ?: Typeface.create("serif", Typeface.NORMAL)
        return if (bold) Typeface.create(base, Typeface.BOLD) else base
    }
}
