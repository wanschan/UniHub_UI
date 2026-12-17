package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 淘宝取件码：打开即直达淘宝 / 菜鸟取件码页面。
 *
 * 不复用 BrowserActivity 是因为它带着「Embedded browser + 课表导入」工具条，
 * 取件码是查码场景，用干净的 WebView 更贴合「打开就是取件码界面」。
 *
 * 淘宝与拼多多的取件码不同：淘宝系取件码由菜鸟提供，网页端没有单一固定入口，
 * 默认用淘宝官方「身份码 / 取件码」直达页（m.taobao.com），首次打开需登录淘宝账号。
 * 要换入口改 [DEFAULT_URL]，或从调用方传 EXTRA_URL 即可。
 */
class TaobaoPickupCodeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URL = "extra_taobao_pickup_url"

        /**
         * 默认值：淘宝「身份码 / 取件码」直达页（m.taobao.com 官方域名，实测 DNS 正常、HTTP 200）。
         * 登录淘宝账号后可查看待取件包裹的取件码 / 身份码。
         * 备用入口：
         *   菜鸟出库码  https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO
         *   淘宝校园驿站 https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/school
         * 要换入口改这里，或调用方传 EXTRA_URL。
         */
        const val DEFAULT_URL =
            "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code"
    }

    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private lateinit var errorText: TextView
    private val dark get() = ThemePrefs.isDark(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        buildUi()
        registerBack()
        web.loadUrl(intent.getStringExtra(EXTRA_URL) ?: DEFAULT_URL)
    }

    // ------------------------------------------------------------ 界面

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.bg(this@TaobaoPickupCodeActivity))
        }

        root.addView(buildTopBar(), LinearLayout.LayoutParams(MP, WC))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable?.setTint(Pal.ink(this@TaobaoPickupCodeActivity))
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(MP, sdpI(2f)))

        val stage = FrameLayout(this)
        root.addView(stage, LinearLayout.LayoutParams(MP, 0, 1f))

        web = WebView(this)
        web.setBackgroundColor(if (dark) 0xFF0D0F13.toInt() else Color.WHITE)
        web.overScrollMode = View.OVER_SCROLL_NEVER
        stage.addView(web, FrameLayout.LayoutParams(MP, MP))
        setupWeb()

        errorText = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@TaobaoPickupCodeActivity, R.color.ink_3))
            visibility = View.GONE
        }
        stage.addView(errorText, FrameLayout.LayoutParams(MP, WC).apply { gravity = Gravity.CENTER })

        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    private fun buildTopBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(16f), sdpI(8f), sdpI(16f), sdpI(10f))
        }
        bar.addView(TextView(this).apply {
            text = "←"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@TaobaoPickupCodeActivity))
            background = Ui.rounded(
                this@TaobaoPickupCodeActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@TaobaoPickupCodeActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "返回"
            setOnClickListener { goBackOrFinish() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

        bar.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(12f), 0, 0, 0)
            addView(TextView(this@TaobaoPickupCodeActivity).apply {
                text = "淘宝取件码"
                textSize = 19f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@TaobaoPickupCodeActivity))
                includeFontPadding = false
            })
            addView(TextView(this@TaobaoPickupCodeActivity).apply {
                text = "淘宝 / 菜鸟取件码 · 登录后可查看全部待取件"
                textSize = 11f
                setTextColor(Pal.ink3(this@TaobaoPickupCodeActivity))
                setPadding(0, sdpI(4f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))

        bar.addView(TextView(this).apply {
            text = "↻"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@TaobaoPickupCodeActivity))
            background = Ui.rounded(
                this@TaobaoPickupCodeActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@TaobaoPickupCodeActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "刷新"
            setOnClickListener { web.reload() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        return bar
    }

    // ------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            // 去掉默认 UA 的 ";wv" 后缀，避免被淘宝系识别成 WebView 降级成简版
            userAgentString =
                "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                forceDark = WebSettings.FORCE_DARK_OFF
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return when (Uri.parse(url).scheme?.lowercase()) {
                    "http", "https", "about", "data" -> false
                    else -> {
                        // 淘宝 / 菜鸟 scheme、应用市场等交给系统，装了 App 可直接拉起
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                errorText.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?, request: WebResourceRequest?, error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    errorText.text = "页面打不开：${error?.description ?: "网络异常"}\n检查网络后点右上角刷新"
                    errorText.visibility = View.VISIBLE
                }
            }
        }

        web.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                if (newProgress == 100) errorText.visibility = View.GONE
            }
        }
    }

    // ------------------------------------------------------------ 返回 / 生命周期

    private fun goBackOrFinish() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else finish()
    }

    private fun registerBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBackOrFinish()
        })
    }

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

// 布局常量（避免与 import 的同名符号冲突）
private const val MP = -1
private const val WC = -2
