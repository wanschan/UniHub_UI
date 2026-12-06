package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui

/**
 * 插件库：把 `design/plugins.html` 原样装进 App。
 *
 * 设计稿在本机是 `file:///C:/Users/.../design/plugins.html`，Android 读不到 Windows 盘符，
 * 所以构建时复制成 assets 里的同内容副本：
 *
 *   design/plugins.html  →  app/src/main/assets/plugins.html
 *
 * 页面内所有资源都是内联的（无外链 CDN），完全离线可跑。
 *
 * 这里不另起原生标题栏：页面自己有一条 sticky 顶栏（品牌 + 搜索 + 主题），
 * 叠两层 bar 会很难看。改成 `?app=1`，由页面在顶栏左侧注入返回键，
 * 点击时回调本 Activity 的 [Bridge.close]。
 */
class PluginsActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var errorText: TextView

    private val dark get() = ThemePrefs.isDark(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        buildUi()
        registerBack()
    }

    // ------------------------------------------------------------ 界面

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@PluginsActivity)) }

        web = WebView(this)
        web.setBackgroundColor(if (dark) 0xFF0C0E12.toInt() else 0xFFF4F4F5.toInt())
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        root.addView(web, FrameLayout.LayoutParams(MP, MP))
        setupWeb()

        errorText = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@PluginsActivity, R.color.ink_3))
            visibility = View.GONE
        }
        root.addView(errorText, FrameLayout.LayoutParams(MP, WC).apply { gravity = Gravity.CENTER })

        setContentView(root)
        applyInsets(root)

        // app=1 注入页面内返回键；dark 跟随 App 当前主题
        val url = "file:///android_asset/plugins.html?app=1&dark=" + if (dark) "1" else "0"
        web.loadUrl(url)
    }

    // ------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // assets 页面里要用 localStorage 记住「已安装」列表
            allowFileAccess = true
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            // 页面自带亮/暗两套 CSS 变量，走 ?dark= 控制，
            // 再让平台反一次色会变成「反两次」，深色下反而发白
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                forceDark = WebSettings.FORCE_DARK_OFF
            }
        }

        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) WebView.setWebContentsDebuggingEnabled(true)

        web.addJavascriptInterface(Bridge(), "UniHubPlugins")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                routeOut(request.url.toString())

            override fun onPageFinished(view: WebView?, url: String?) {
                errorText.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    showError("页面打不开：${error?.description ?: "资源缺失"}")
                }
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                showError("渲染进程已退出，返回重进即可")
                return true
            }
        }
    }

    /** assets 内的链接留在 WebView，站外链接交给系统浏览器 */
    private fun routeOut(url: String): Boolean {
        val uri = Uri.parse(url)
        return when (uri.scheme?.lowercase()) {
            "file", "about", "data", "javascript" -> false
            "http", "https" -> {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                true
            }
            else -> true
        }
    }

    private fun showError(msg: String) {
        if (!::errorText.isInitialized) return
        errorText.text = msg
        errorText.visibility = View.VISIBLE
    }

    inner class Bridge {
        @JavascriptInterface
        fun close() {
            runOnUiThread { finish() }
        }

        /** 插件库点「获取」：写进 Plugins 持久化集合，首页据此多出入口卡片 */
        @JavascriptInterface
        fun install(id: String) {
            com.example.applicationoneapp.data.Plugins.install(this@PluginsActivity, id)
        }

        /** 插件库点「已安装·移除」：从集合里拿掉，首页同步消失 */
        @JavascriptInterface
        fun uninstall(id: String) {
            com.example.applicationoneapp.data.Plugins.uninstall(this@PluginsActivity, id)
        }

        /** 页面启动时查询某插件是否已装（返回 "1"/"0"），用于回填按钮状态 */
        @JavascriptInterface
        fun installed(id: String): String =
            if (com.example.applicationoneapp.data.Plugins.isInstalled(this@PluginsActivity, id)) "1" else "0"
    }

    // ------------------------------------------------------------ 返回

    private fun registerBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::web.isInitialized && web.canGoBack()) web.goBack() else finish()
            }
        })
    }

    // ------------------------------------------------------------ 边距

    private fun applyInsets(root: View) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        val light = !dark
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }
    }

    // ------------------------------------------------------------ 生命周期

    override fun onResume() {
        super.onResume()
        web.onResume()
        web.resumeTimers()
    }

    override fun onPause() {
        web.onPause()
        web.pauseTimers()
        super.onPause()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }
}

private const val MP = -1
private const val WC = -2
