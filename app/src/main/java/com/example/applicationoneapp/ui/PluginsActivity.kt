package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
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
import com.example.applicationoneapp.data.PluginRepo
import com.example.applicationoneapp.data.Plugins
import org.json.JSONObject

/**
 * 插件库：优先加载 GitHub Pages 上的在线插件库（plugin_repo/index.html），
 * 断网时回退到 assets 里的本地副本。
 *
 * 在线版把插件内容放在网页上：manifest.json 声明插件与 version，
 * 点「获取」由 JS Bridge [Bridge.getRemote] 把 HTML 下载到 filesDir，
 * 首页出现入口，点击后由 MainActivity 转 [WebPluginActivity] 打开。
 * 改插件只改网页，客户端不用重装。
 *
 * Bridge 兼容旧版 assets/plugins.html（install/uninstall/installed/close），
 * 同时给在线版增加 getRemote / openRemote / localVersion / toast。
 */
class PluginsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "url"
    }

    private lateinit var web: WebView
    private lateinit var errorText: TextView
    private var usingFallback = false

    private val dark get() = ThemePrefs.isDark(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        buildUi()
        registerBack()
    }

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

        val custom = intent.getStringExtra(EXTRA_URL)
        val url = if (!custom.isNullOrBlank()) {
            custom
        } else {
            PluginRepo.BASE + "index.html?app=1&dark=" + if (dark) "1" else "0"
        }
        web.loadUrl(url)
    }

    private fun loadLocalFallback() {
        if (usingFallback) return
        usingFallback = true
        web.loadUrl("file:///android_asset/plugins.html?app=1&dark=" + if (dark) "1" else "0")
    }

    // ------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) WebView.setWebContentsDebuggingEnabled(true)

        web.addJavascriptInterface(Bridge(), "UniHubPlugins")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.toString()
                return when (Uri.parse(s).scheme?.lowercase()) {
                    "file", "about", "data", "javascript" -> false
                    else -> {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s))) }
                        true
                    }
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                errorText.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true && !usingFallback) loadLocalFallback()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                showError("页面渲染进程已退出，返回重试即可")
                return true
            }
        }
    }

    private fun showError(msg: String) {
        if (!::errorText.isInitialized) return
        errorText.text = msg
        errorText.visibility = View.VISIBLE
    }

    private fun registerBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::web.isInitialized && web.canGoBack() && usingFallback) web.goBack() else finish()
            }
        })
    }

    // ------------------------------------------------------------ JS Bridge

    inner class Bridge {

        @JavascriptInterface
        fun close() {
            runOnUiThread { finish() }
        }

        @JavascriptInterface
        fun toast(msg: String) {
            runOnUiThread {
                android.widget.Toast.makeText(this@PluginsActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }

        /** 旧版 assets/plugins.html：内置插件只写 id */
        @JavascriptInterface
        fun install(id: String) {
            Plugins.install(this@PluginsActivity, id)
        }

        @JavascriptInterface
        fun uninstall(id: String) {
            Plugins.uninstall(this@PluginsActivity, id)
        }

        @JavascriptInterface
        fun installed(id: String): String =
            if (Plugins.isInstalled(this@PluginsActivity, id)) "1" else "0"

        @JavascriptInterface
        fun localVersion(id: String): String =
            PluginRepo.installedVersion(this@PluginsActivity, id).toString()

        @JavascriptInterface
        fun isRemote(id: String): String =
            if (Plugins.isRemote(this@PluginsActivity, id)) "1" else "0"

        /**
         * 在线版入口：下载 remote HTML → 登记展示信息 → 写入已安装。
         * json 是 manifest.json 里那一项原样传进来，避免再请求一次网络。
         * 返回 "ok" 或 "err:原因"。
         */
        @JavascriptInterface
        fun getRemote(id: String, json: String): String = try {
            val o = JSONObject(json)
            val meta = PluginRepo.PluginMeta(
                id = o.optString("id", id),
                name = o.optString("name", id),
                desc = o.optString("desc"),
                icon = o.optString("icon", "package"),
                tone = o.optString("tone", "ink"),
                version = o.optInt("version", 1),
                entry = o.optString("entry"),
                dev = o.optString("dev", "UniHub 官方"),
                cat = o.optString("cat", "实用工具"),
                date = o.optString("date"),
                tags = mutableListOf<String>().apply {
                    o.optJSONArray("tags")?.let { ta ->
                        for (i in 0 until ta.length()) add(ta.optString(i))
                    }
                },
            )
            if (meta.entry.isBlank()) {
                "err:缺少入口"
            } else {
                PluginRepo.download(this@PluginsActivity, meta)
                Plugins.registerRemote(this@PluginsActivity, meta)
                Plugins.install(this@PluginsActivity, meta.id)
                "ok"
            }
        } catch (e: Exception) {
            "err:" + (e.message ?: "下载失败").take(80)
        }

        /** 打开已下载的网页插件 */
        @JavascriptInterface
        fun openRemote(id: String): String =
            if (Plugins.isRemote(this@PluginsActivity, id) && PluginRepo.hasLocal(this@PluginsActivity, id)) {
                runOnUiThread {
                    val i = Intent(this@PluginsActivity, WebPluginActivity::class.java)
                    i.putExtra(WebPluginActivity.EXTRA_ID, id)
                    startActivity(i)
                }
                "ok"
            } else "err:尚未下载"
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

    private fun applyInsets(root: View) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }
    }
}

private const val MP = -1
private const val WC = -2
