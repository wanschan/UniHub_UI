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
import com.example.applicationoneapp.data.PluginRepo

/**
 * 远程网页插件宿主：加载 [PluginRepo] 下载到 filesDir 的插件 HTML。
 *
 * 插件页面通过 `UniHubPluginHost` 桥接对象调用 [close] / [toast]，
 * 这样插件里那一套「← 返回」在两个环境下都能用：
 *   App 内 → Bridge.close() 结束本 Activity；
 *   浏览器里（直接打开网页）→ 桥接不存在，页面自己 history.back()。
 */
class WebPluginActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "plugin_id"

        /**
         * 网页插件可调起的原生模块白名单（与 manifest.json 的 launch 字段一致）。
         * 工具页直达与插件内「打开」按钮共用这一份映射，避免两处漂移。
         */
        @JvmStatic
        fun nativeClass(id: String): Class<*>? = when (id) {
            "lock" -> SmartLockActivity::class.java
            "map" -> CampusMapActivity::class.java
            "pickup" -> PickupCodeActivity::class.java
            "taobao_pickup" -> TaobaoPickupCodeActivity::class.java
            "grades" -> GradesActivity::class.java
            "homework" -> HomeworkActivity::class.java
            "virtuallocation" -> VirtualLocationActivity::class.java
            "devtest" -> DevTestActivity::class.java
            else -> null
        }
    }

    private lateinit var web: WebView
    private lateinit var errorText: TextView
    private var pluginId: String = ""

    private val dark get() = ThemePrefs.isDark(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        pluginId = intent.getStringExtra(EXTRA_ID).orEmpty()
        if (pluginId.isBlank() || !PluginRepo.hasLocal(this, pluginId)) {
            finish()
            return
        }
        buildUi()
        registerBack()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@WebPluginActivity)) }
        web = WebView(this)
        web.setBackgroundColor(if (dark) 0xFF0C0E12.toInt() else 0xFFF4F4F5.toInt())
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        root.addView(web, FrameLayout.LayoutParams(MP, MP))
        setupWeb()

        errorText = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@WebPluginActivity, R.color.ink_3))
            visibility = View.GONE
        }
        root.addView(errorText, FrameLayout.LayoutParams(MP, WC).apply { gravity = Gravity.CENTER })
        setContentView(root)

        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }

        val file = PluginRepo.pluginFile(this, pluginId)
        val url = Uri.fromFile(file).toString() + "?app=1&dark=" + if (dark) "1" else "0"
        web.loadUrl(url)
    }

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
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                forceDark = WebSettings.FORCE_DARK_OFF
            }
        }
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) WebView.setWebContentsDebuggingEnabled(true)

        web.addJavascriptInterface(HostBridge(), "UniHubPluginHost")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val s = request.url.toString()
                return when (Uri.parse(s).scheme?.lowercase()) {
                    "file", "about", "data", "javascript" -> false
                    else -> true // 插件里的外链不在这个小宿主页里跳
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                errorText.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) showError("插件打开失败：${error?.description ?: "资源缺失"}")
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                showError("渲染进程已退出，返回重进即可")
                return true
            }
        }
    }

    private fun showError(msg: String) {
        if (!::errorText.isInitialized) return
        errorText.text = msg
        errorText.visibility = View.VISIBLE
    }

    inner class HostBridge {
        @JavascriptInterface
        fun close() {
            runOnUiThread { finish() }
        }

        @JavascriptInterface
        fun toast(msg: String) {
            runOnUiThread { android.widget.Toast.makeText(this@WebPluginActivity, msg, android.widget.Toast.LENGTH_SHORT).show() }
        }

        /**
         * 网页启动器调本机原生模块。id 走白名单，只映射到固定的几个页面，
         * 网页传别的值一律拒绝，避免任意 Activity 被拉起。
         * 返回 "ok" 或 "err:原因"。
         */
        @JavascriptInterface
        fun openNative(id: String): String {
            val cls = WebPluginActivity.nativeClass(id) ?: return "err:未知模块"
            return try {
                runOnUiThread {
                    startActivity(Intent(this@WebPluginActivity, cls))
                    overridePendingTransition(R.anim.route_in, R.anim.route_out)
                }
                "ok"
            } catch (e: Exception) {
                "err:" + (e.message ?: "无法打开").take(80)
            }
        }
    }

    private fun registerBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::web.isInitialized && web.canGoBack()) web.goBack() else finish()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) { web.onResume(); web.resumeTimers() }
    }

    override fun onPause() {
        if (::web.isInitialized) { web.onPause(); web.pauseTimers() }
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
