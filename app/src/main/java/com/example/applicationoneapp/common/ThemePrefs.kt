package com.example.applicationoneapp.common

import androidx.core.content.edit
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import java.util.Locale

/**
 * 主题 / 语言偏好：与参考稿一致，支持 亮色 / 暗色 / 跟随系统，
 * 偏好存本地，下次打开依然生效。
 */
object ThemePrefs {

    private const val SP = "campus_link_prefs"
    private const val KEY_THEME = "cl-theme"
    private const val KEY_LANG = "cl-lang"

    const val LIGHT = "light"
    const val DARK = "dark"
    const val AUTO = "auto"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun theme(ctx: Context): String = sp(ctx).getString(KEY_THEME, LIGHT) ?: LIGHT

    fun lang(ctx: Context): String = sp(ctx).getString(KEY_LANG, AUTO) ?: AUTO

    fun setTheme(ctx: Context, value: String) {
        sp(ctx).edit { putString(KEY_THEME, value) }
        apply(ctx)
    }

    fun setLang(ctx: Context, value: String) {
        sp(ctx).edit { putString(KEY_LANG, value) }
        apply(ctx)
    }

    /** 在 Activity 创建前调用，保证首屏不闪白，并应用语言 */
    fun apply(ctx: Context) {
        applyLocale(ctx)
        AppCompatDelegate.setDefaultNightMode(
            when (theme(ctx)) {
                DARK -> AppCompatDelegate.MODE_NIGHT_YES
                AUTO -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_NO
            }
        )
    }

    /** 把语言偏好真正落到 App 的 Locale 上，recreate 后全局文案随之切换 */
    fun applyLocale(ctx: Context) {
        val lang = lang(ctx)
        val locale = when (lang) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "en" -> Locale.US
            else -> Locale.getDefault() // 跟随系统
        }
        val config = Configuration(ctx.resources.configuration)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            config.setLocale(locale)
        } else {
            @Suppress("DEPRECATION")
            config.locale = locale
        }
        ctx.resources.updateConfiguration(config, ctx.resources.displayMetrics)
    }

    fun isDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    fun themeText(ctx: Context): String = when (theme(ctx)) {
        DARK -> "暗色"
        AUTO -> "跟随系统"
        else -> "亮色"
    }

    fun langText(ctx: Context): String = when (lang(ctx)) {
        "zh" -> "中文"
        "en" -> "English"
        else -> "跟随系统"
    }

    fun settingsSummary(ctx: Context) =
        "${langText(ctx)} · ${themeText(ctx)} · 启动页 ${StartPrefs.modeText(ctx)}"

    fun lightStatusBar(activity: Activity, lightIconsOnDarkBackground: Boolean) {
        val window = activity.window
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        val darkUi = isDark(activity)
        // 深色背景（开屏）+ 暗色主题：状态栏用浅色图标
        val lightBar = if (lightIconsOnDarkBackground) !darkUi else !darkUi
        controller.isAppearanceLightStatusBars = lightBar
        controller.isAppearanceLightNavigationBars = lightBar
    }
}
