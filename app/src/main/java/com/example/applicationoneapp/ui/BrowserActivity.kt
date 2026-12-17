package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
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
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.data.GradeParser
import com.example.applicationoneapp.data.GradeStore
import com.example.applicationoneapp.data.HomeworkParser
import com.example.applicationoneapp.data.HomeworkStore
import com.example.applicationoneapp.data.TimetableParser
import com.example.applicationoneapp.data.TimetableStore
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 内置浏览器（Embedded browser）—— 目前的主要用途是「登一次教务系统，把课表抓下来」。
 *
 * 不是通用浏览器的替代品：只保留地址栏、刷新、返回和底部那颗导入按钮。
 * 抓取走 [EXTRACT_JS]：它只把页面里每张表展开成网格交回来，
 * 认表头、剥周次、猜地点全在 Kotlin 侧（[TimetableParser]）做。
 */
class BrowserActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var address: AppCompatEditText
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var importBtn: TextView
    private lateinit var tip: TextView
    private lateinit var loadingText: TextView

    private var importing = false
    private val dark get() = ThemePrefs.isDark(this)

    /**
     * 白屏自愈：学习通登录页的样式在 `passport2-static.chaoxing.com`，
     * 个别网络 / ROM 上首轮加载失败会让整页保持隐藏（DOM 有、innerText 为 0）。
     * 同一个 URL 只自动重载一次，别把用户困在刷新循环里。
     */
    private var blankRetried = false
    private var blankRetryUrl = ""

    // ---- 作业模式：当前页是课程外壳时，自动钻进内嵌「作业」入口 / frame ----
    /** 已经自动打开过的候选地址，避免在 frame 之间来回打转 */
    private val hwVisited = HashSet<String>()
    private var hwHop = 0
    /** 自动跳转完这一页后，onPageFinished 直接再抓一次，不用用户再点按钮 */
    private var hwAutoPending = false
    /** 作业模式：当前页带侧栏「作业」导航时，是否已经点过一次（每页只点一次） */
    private var hwClickedTab = false

    // ---- 全部学科批量导入（batchMode）状态机 ----
    private enum class BatchStage { NONE, COURSES, PAGE }

    private data class BatchCourse(val name: String, val url: String)

    private var batchStage = BatchStage.NONE
    private val batchCourses = ArrayList<BatchCourse>()
    private val batchCollected = ArrayList<HomeworkStore.Homework>()
    private val batchFailed = ArrayList<String>()
    private val batchVisited = HashSet<String>()
    private var batchIndex = -1
    private var batchHops = 0
    private var batchCoursesTries = 0
    private var batchPageTries = 0
    /** 「我的课程」本身是外壳页时，钻进它的内嵌 frame 的记录 */
    private val batchCourseFrames = HashSet<String>()
    private var batchCourseFrameHops = 0
    /** 当前课程页是否已经点过侧栏「作业」（每门课只点一次） */
    private var batchClickedTab = false
    /** 当前课程是否已结算（抓到或失败），防止同一门课被重复结算 */
    private var batchCourseHandled = false
    /** 当前课程找到的作业界面地址：没解析出条目时用它兜底存一条「课程 → 作业界面」 */
    private var batchWorkUrl = ""
    /** 抓完但没解析出条目、只存了作业界面入口的课程数 */
    private var batchFallbackCount = 0
    /** 延时任务只保留一个，避免 onPageFinished 与重试各挂一个造成重复抓取 */
    private val batchCoursesTask = Runnable { if (batchStage == BatchStage.COURSES) batchReadCourses() }
    private val batchPageTask = Runnable { if (batchStage == BatchStage.PAGE) batchInspectPage() }
    /** 每次 load 递增：旧页面的 evaluateJavascript 回调回来发现 seq 变了就直接丢掉 */
    private var batchSeq = 0

    /** 成绩模式：抓成绩表而非课表；默认课表模式，老调用方不用改 */
    private val gradeMode: Boolean
        get() = intent.getStringExtra(EXTRA_MODE) == MODE_GRADE

    /** 作业模式：抓学习通作业列表（只取标题 / 截止时间 / 状态 / 链接） */
    private val homeworkMode: Boolean
        get() = intent.getStringExtra(EXTRA_MODE) == MODE_HOMEWORK

    /** 全部学科批量导入模式：自动读「我的课程」→ 逐门课程进「作业」→ 合并到作业清单 */
    private val batchMode: Boolean
        get() = intent.getStringExtra(EXTRA_MODE) == MODE_HOMEWORK_ALL

    /** 只读浏览模式：从作业清单点进来作答 / 看作业界面，不显示导入条 */
    private val browseMode: Boolean
        get() = intent.getStringExtra(EXTRA_MODE) == MODE_BROWSE

    /** 调用方指定的标题 / 副标题；不传时按模式给默认文案 */
    private fun titleText(): String =
        intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: when {
                batchMode -> "导入全部学科作业"
                homeworkMode -> "导入学习通作业"
                browseMode -> "学习通"
                gradeMode -> "导入成绩"
                else -> "Embedded browser"
            }

    private fun subtitleText(): String =
        intent.getStringExtra(EXTRA_SUBTITLE)?.takeIf { it.isNotBlank() }
            ?: when {
                batchMode -> "自动逐门读取学习通作业 · 只存提醒"
                homeworkMode -> "登录学习通 → 打开作业列表 → 点导入"
                browseMode -> "学习通页面 · 左上角返回"
                gradeMode -> "登录教务系统 → 打开成绩查询页 → 点导入"
                else -> "登录教务系统 → 打开课表页 → 点导入"
            }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        buildUi()
        registerBack()
        if (batchMode) {
            startBatch()
            return
        }
        val start = intent.getStringExtra(EXTRA_URL)
        if (start.isNullOrBlank()) loadHome() else load(start)
    }

    // ------------------------------------------------------------ 界面

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Pal.bg(this@BrowserActivity))
        }

        root.addView(buildTopBar(), LinearLayout.LayoutParams(MP, WC))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable?.setTint(Pal.ink(this@BrowserActivity))
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(MP, sdpI(2f)))

        val stage = FrameLayout(this)
        root.addView(stage, LinearLayout.LayoutParams(MP, 0, 1f))

        web = WebView(this)
        web.setBackgroundColor(if (dark) 0xFF0D0F13.toInt() else Color.WHITE)
        stage.addView(web, FrameLayout.LayoutParams(MP, MP))
        setupWeb()

        // 页面还没加载完 / 加载失败时的兜底提示层
        status = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink3(this@BrowserActivity))
            visibility = View.GONE
        }
        stage.addView(status, FrameLayout.LayoutParams(MP, WC).apply { gravity = Gravity.CENTER })

        // 加载中遮罩：白 WebView 的首帧跟「白屏」长得一模一样，不给一句话分不清是在加载还是挂了。
        // 学习通登录页 25KB + 7 个外部 CSS，慢网络下首屏能空两三秒。
        loadingText = TextView(this).apply {
            text = "正在打开页面…"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink4(this@BrowserActivity))
            visibility = View.VISIBLE
        }
        stage.addView(loadingText, FrameLayout.LayoutParams(MP, WC).apply { gravity = Gravity.CENTER })

        // 只读浏览模式（从作业清单点进来作答）：没有导入条，整页就只有浏览器
        if (!browseMode) root.addView(buildBottomBar(), LinearLayout.LayoutParams(MP, WC))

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
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(16f), sdpI(8f), sdpI(16f), sdpI(10f))
        }

        // 第一行：返回 + 标题
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        column.addView(head, LinearLayout.LayoutParams(MP, WC))

        head.addView(TextView(this).apply {
            text = "←"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@BrowserActivity))
            background = Ui.rounded(
                this@BrowserActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@BrowserActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "返回"
            setOnClickListener { goBackOrFinish() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

        head.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(12f), 0, 0, 0)
            addView(TextView(this@BrowserActivity).apply {
                text = titleText()
                textSize = 19f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@BrowserActivity))
                includeFontPadding = false
            })
            addView(TextView(this@BrowserActivity).apply {
                text = subtitleText()
                textSize = 11f
                setTextColor(Pal.ink3(this@BrowserActivity))
                setPadding(0, sdpI(4f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))

        head.addView(TextView(this).apply {
            text = "↻"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@BrowserActivity))
            background = Ui.rounded(
                this@BrowserActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@BrowserActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "刷新"
            setOnClickListener { web.reload() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

        // 第二行：地址栏
        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        column.addView(addressRow, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(10f) })

        address = AppCompatEditText(this).apply {
            setSingleLine(true)
            textSize = 13f
            setTextColor(Pal.ink(this@BrowserActivity))
            setHintTextColor(Pal.ink4(this@BrowserActivity))
            hint = "输入网址，例如 https://jw.example.edu.cn"
            background = Ui.rounded(this@BrowserActivity, Pal.card(this@BrowserActivity), 12f)
            setPadding(sdpI(12f), sdpI(9f), sdpI(12f), sdpI(9f))
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    submitAddress()
                    true
                } else {
                    false
                }
            }
        }
        addressRow.addView(address, LinearLayout.LayoutParams(0, WC, 1f))

        addressRow.addView(TextView(this).apply {
            text = "前往"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@BrowserActivity))
            background = Ui.rounded(this@BrowserActivity, Pal.ink(this@BrowserActivity), 12f)
            setPadding(sdpI(16f), sdpI(9f), sdpI(16f), sdpI(9f))
            isClickable = true
            setOnClickListener { submitAddress() }
            pressFeedback(0.94f)
        }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(8f) })

        return column
    }

    private fun buildBottomBar(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(16f), sdpI(10f), sdpI(16f), sdpI(12f))
        }

        // 作业模式的快捷入口：学习通登录页 / 我的课程 / 首页各来一颗。
        // 这三个域名之间来回 302，地址栏手敲太容易敲错，给快捷方式自己点。
        if (homeworkMode || batchMode) box.addView(quickRow(), LinearLayout.LayoutParams(MP, WC))

        tip = TextView(this).apply {
            text = when {
                batchMode -> "自动读「我的课程」→ 逐门进「作业」→ 合并到作业清单"
                homeworkMode -> "支持学习通作业列表（标题 / 截止时间 / 状态 / 作业链接）"
                gradeMode -> "支持正方成绩查询页（学年 / 学期 / 课程 / 学分 / 成绩 / 绩点）"
                else -> "支持「课程名 / 教师 / 地点 / 周次」分行的课表页"
            }
            textSize = 11f
            setTextColor(Pal.ink4(this@BrowserActivity))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, sdpI(8f))
        }
        box.addView(tip, LinearLayout.LayoutParams(MP, WC))

        importBtn = TextView(this).apply {
            text = when {
                batchMode -> "开始导入全部学科作业"
                homeworkMode -> "导入当前页作业"
                gradeMode -> "导入当前页成绩"
                else -> "导入当前页课表"
            }
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@BrowserActivity))
            background = Ui.rounded(this@BrowserActivity, Pal.ink(this@BrowserActivity), 14f)
            setPadding(0, sdpI(14f), 0, sdpI(14f))
            isClickable = true
            setOnClickListener { if (batchMode || batchStage != BatchStage.NONE) toggleBatch() else importFromPage() }
            pressFeedback(0.98f)
        }
        box.addView(importBtn, LinearLayout.LayoutParams(MP, WC))
        return box
    }

    /** 作业模式的三个快捷入口，点一下直接 load，失败也不影响地址栏继续手输 */
    private fun quickRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, sdpI(10f))
        }
        listOf(
            "学习通登录页" to CHAOXING_LOGIN,
            "我的课程" to CHAOXING_COURSES,
            "门户首页" to CHAOXING_HOME,
        ).forEachIndexed { i, (label, url) ->
            row.addView(TextView(this).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(Pal.ink2(this@BrowserActivity))
                background = Ui.rounded(
                    this@BrowserActivity, Pal.card2(this@BrowserActivity), 9f,
                    1f, Pal.line(this@BrowserActivity), withStroke = true,
                )
                setPadding(sdpI(10f), sdpI(6f), sdpI(10f), sdpI(6f))
                isClickable = true
                pressFeedback(0.95f)
                setOnClickListener { load(url) }
            }, LinearLayout.LayoutParams(WC, WC).apply { if (i > 0) leftMargin = sdpI(8f) })
        }
        return row
    }

    // ------------------------------------------------------------ WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb() {
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.userAgentString = s.userAgentString + " UniHub/1.0"
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        // 第三方站点（学习通 / 教务系统）一律不让 WebView 自动反色：
        // FORCE_DARK_AUTO 会把学习通登录页刷成「白底白字」，页面 DOM 有字、innerText 也有，
        // 但整屏看起来就是白屏（用户报的「打不开」就是它）。本地 home 页自己按 ?dark= 处理深浅色。
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            s.forceDark = WebSettings.FORCE_DARK_OFF
        }

        web.addJavascriptInterface(Bridge(), "UniHubBrowser")

        // debug 包开 WebView 远端调试：`adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>`
        // 之后就能用 CDP 在真实 WebView 里跑 EXTRACT_JS，排查「Chrome 能跑、App 里不行」这类差异
        if (com.example.applicationoneapp.BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return handleScheme(url)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                status.visibility = View.GONE
                if (::loadingText.isInitialized) {
                    loadingText.text = "正在打开页面…"
                    loadingText.visibility = View.VISIBLE
                }
                if (!url.isNullOrBlank()) syncAddress(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
                if (::loadingText.isInitialized) loadingText.visibility = View.GONE
                if (browseMode) return
                if (batchMode || batchStage != BatchStage.NONE) {
                    onBatchPageFinished(url)
                    return
                }
                if (homeworkMode) {
                    // 刚从课程外壳自动钻进内嵌作业页：这一页直接再抓一次，不用用户再点导入
                    if (hwAutoPending) {
                        hwAutoPending = false
                        tip.text = "正在读取内嵌作业页…"
                        importBtn.postDelayed({ if (homeworkMode) runExtract() }, 900L)
                        return
                    }
                    // 学习通登录页正文只有「客服 登录 忘记密码…」约 66 字，
                    // 按字数判空会把它误判成白屏。改成数输入框 / 密码框 + 文字量一起看。
                    web.evaluateJavascript(
                        "(function(){var i=document.querySelectorAll('input').length;" +
                            "var t=((document.body&&document.body.innerText)||'').replace(/\\s+/g,'').length;" +
                            "var p=document.querySelector('input[type=password]')?1:0;" +
                            "return i+','+t+','+p;})()"
                    ) { r ->
                        val parts = r?.trim()?.trim('"')?.split(',') ?: emptyList()
                        val inputs = parts.getOrNull(0)?.toIntOrNull() ?: 0
                        val textLen = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        val hasPwd = parts.getOrNull(2) == "1"
                        val blank = inputs == 0 && textLen < 30
                        val here = web.url.orEmpty()
                        if (blank && !(blankRetried && blankRetryUrl == here)) {
                            blankRetried = true
                            blankRetryUrl = here
                            tip.text = "页面资源没加载出来，自动重载一次…"
                            web.reload()
                            return@evaluateJavascript
                        }
                        tip.text = when {
                            hasPwd || inputs > 0 ->
                                "已到学习通登录页：登录后进「我的课程」→ 课程 → 作业列表，再点导入"
                            blank ->
                                "这页的样式没加载：点上面「我的课程」换个入口；" +
                                    "仍然空白就换网络（校园网 / 流量）后再试"
                            else -> "页面已就绪，点下方导入当前页作业"
                        }
                    }
                    return
                }
                // 页面里没有表格时把按钮按下去也没用，提前给个提示
                web.evaluateJavascript("(function(){return document.getElementsByTagName('table').length})()") { count ->
                    val n = count?.trim()?.toIntOrNull() ?: 0
                    tip.text = when {
                        n == 0 && gradeMode -> "当前页没有表格，先打开教务系统的成绩查询页并点查询"
                        n == 0 -> "当前页没有表格，先打开教务系统的课表页"
                        else -> "识别到 $n 张表，点下方导入"
                    }
                }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    status.text = "页面打不开：${error?.description ?: "网络异常"}\n检查网址或校园网连接后重试"
                    status.visibility = View.VISIBLE
                }
            }

            /**
             * 证书校验失败：学习通 / 部分校园站点的证书链在国产 ROM 的 WebView 里经常不被信任
             * （缺中间证书），表现为整页空白但 onPageFinished 照常回调。
             * 只对 chaoxing.com / chaoxing.cn 放行，其它域名照常拦下并给提示。
             */
            override fun onReceivedSslError(
                view: WebView?, handler: android.webkit.SslErrorHandler?, error: android.net.http.SslError?
            ) {
                val host = error?.url?.let { Uri.parse(it).host }.orEmpty()
                val campus = host.endsWith("chaoxing.com") || host.endsWith("chaoxing.cn")
                if (campus) {
                    handler?.proceed()
                } else {
                    handler?.cancel()
                    status.text = "证书校验失败：$host\n换网络或改用系统浏览器打开"
                    status.visibility = View.VISIBLE
                }
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                status.text = "页面渲染进程已退出，返回重进即可"
                status.visibility = View.VISIBLE
                return true
            }
        }
    }

    /** 只放行 http/https/data/file，其余交给系统（邮件、电话、App 链接） */
    private fun handleScheme(url: String): Boolean {
        val uri = Uri.parse(url)
        return when (uri.scheme?.lowercase()) {
            "http", "https", "file", "data", "about" -> false
            "intent" -> {
                runCatching { startActivity(Intent.parseUri(url, Intent.URI_INTENT_SCHEME)) }
                true
            }
            "mailto", "tel", "sms" -> {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                true
            }
            else -> true
        }
    }

    private fun submitAddress() {
        var input = address.text?.toString()?.trim().orEmpty()
        if (input.isEmpty()) return
        if (!input.contains("://")) input = "https://$input"
        load(input)
        hideKeyboard()
    }

    private fun load(url: String) {
        if (!batchMode) {
            // 手动导航（地址栏 / 快捷入口）算新的一轮，清掉上一轮的自动钻进记录
            hwHop = 0
            hwVisited.clear()
            hwAutoPending = false
            hwClickedTab = false
        }
        navigate(url)
    }

    /** 只做导航本身：不清自动钻进记录（自动跳内嵌页时用） */
    private fun navigate(url: String) {
        status.visibility = View.GONE
        // 换了一个地址就允许再自愈一次；同一地址只重载一回
        if (url != blankRetryUrl) blankRetried = false
        // 第三方页面都是浅底：深色模式下如果先给黑底，白页加载完会闪一下黑再变白
        web.setBackgroundColor(if (url.startsWith("http")) Color.WHITE else (if (dark) 0xFF0D0F13.toInt() else Color.WHITE))
        web.loadUrl(url)
    }

    private fun loadHome() {
        if (browseMode) {
            load(CHAOXING_HOME)
            return
        }
        if (batchMode) {
            load(CHAOXING_COURSES)
            return
        }
        if (homeworkMode) {
            // 作业模式没有本地首页：直接开学习通，用户自己登录进课程作业列表
            load(CHAOXING_HOME)
            return
        }
        val suffix = if (dark) "?dark=1" else "?dark=0"
        val page = if (gradeMode) "grade_home.html" else "browser_home.html"
        web.loadUrl("file:///android_asset/$page$suffix")
    }

    private fun loadSample() {
        val suffix = if (dark) "?dark=1" else "?dark=0"
        web.loadUrl("file:///android_asset/timetable_sample.html$suffix")
    }

    /** 正方样式样例：9 列（时间段 / 节次 / 周一…周日）+ 12 节 + 一格多课 */
    private fun loadSampleZf() {
        val suffix = if (dark) "?dark=1" else "?dark=0"
        web.loadUrl("file:///android_asset/timetable_zf_sample.html$suffix")
    }

    private fun syncAddress(url: String) {
        if (url.startsWith("file:///android_asset/")) return
        if (!address.hasFocus()) address.setText(url)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(address.windowToken, 0)
        address.clearFocus()
    }

    // ------------------------------------------------------------ 导入

    /** 已经抓了几次。教务系统的课表是查询之后由 JS 异步填进表格的，一次抓不到要再等 */
    private var attempt = 0

    /** 这一轮最多重抓几次。整页空时给更大耐心，进度文案要跟着这个值走 */
    private var retryLimit = MAX_ATTEMPTS

    private fun importFromPage() {
        if (importing) return
        attempt = 0
        retryLimit = MAX_ATTEMPTS
        runExtract()
    }

    private fun runExtract() {
        importing = true
        importBtn.isEnabled = false
        importBtn.alpha = 0.6f
        importBtn.text = when {
            attempt == 0 -> "正在读取页面…"
            else -> "页面还是空的，第 $attempt/$retryLimit 次重试…"
        }
        val script = when {
            homeworkMode -> HOMEWORK_EXTRACT_JS
            gradeMode -> GRADE_EXTRACT_JS
            else -> EXTRACT_JS
        }
        web.evaluateJavascript(script) { result -> handleExtract(result) }
    }

    /**
     * 抓回来的网格先解析；解析不出课就分情况给提示，并把诊断挂在这里——
     * 教务系统的 DOM 千奇百怪，把「读到了几张表、每张多大、几个格子有字」摊开，
     * 下一次改规则不用再靠猜。
     *
     * 重试的条件是「有表但没内容」：正方那类系统点「查询」后表格先出现骨架、几秒后才被
     * JS 填满，抓早了就只能看到 12 列 × 3 行、0 个有字格子。等 700 / 1400 / 2100 ms
     * 各再抓一次，三次都是空才认输。
     */
    private fun handleExtract(result: String?) {
        if (homeworkMode) { handleHomeworkExtract(result); return }
        if (gradeMode) { handleGradeExtract(result); return }
        val courses = runCatching { TimetableParser.parse(result ?: "") }.getOrElse { emptyList() }
        if (courses.isNotEmpty()) {
            importing = false
            TimetableStore.save(this, courses, web.url.orEmpty())
            importBtn.text = "已导入 ${courses.size} 门课"
            importBtn.alpha = 1f
            tip.text = "正在返回课表…"
            importBtn.postDelayed({
                android.widget.Toast.makeText(this, "已导入 ${courses.size} 门课", android.widget.Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            }, 380)
            return
        }

        val report = runCatching { TimetableParser.inspect(result ?: "") }.getOrNull()
        // 只要「有表但没解析出课」就再等一会儿重抓：查询结果是异步填进表格的。
        // 整页一个字都没有 → 多半还在查，给更长的耐心（合计约 11 秒）。
        val limit = if (report != null && report.maxFilled == 0) MAX_ATTEMPTS_EMPTY else MAX_ATTEMPTS
        val canRetry = report != null &&
            report.tableCount > 0 &&
            attempt < limit &&
            (report.maxFilled == 0 || report.pickedTable < 0 ||
                report.filled == 0 || report.courseCells == 0)
        if (canRetry) {
            attempt++
            retryLimit = limit
            val delay = minOf(700L * attempt, 1500L)
            importBtn.postDelayed({ runExtract() }, delay)
            return
        }

        importing = false
        importBtn.isEnabled = true
        importBtn.alpha = 1f
        importBtn.text = "导入当前页课表"

        tip.text = failureMessage(report)
        tip.setOnClickListener { showDiagnostics(report) }
        showDiagnostics(report)
    }

    /** 成绩模式：抓到有效成绩行就落库并回成绩单；否则按「有表但空表」退避重试 */
    private fun handleGradeExtract(result: String?) {
        val raw = result ?: ""
        val report = runCatching { GradeParser.inspect(raw) }.getOrNull()
        if (report != null && report.items.isNotEmpty()) {
            importing = false
            GradeStore.save(this, report.items, web.url.orEmpty())
            importBtn.text = "已导入 ${report.items.size} 门课"
            importBtn.alpha = 1f
            tip.text = "正在打开成绩单…"
            importBtn.postDelayed({
                android.widget.Toast.makeText(this, "已导入 ${report.items.size} 门课成绩", android.widget.Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            }, 380)
            return
        }

        // 正方点查询后也是先出表格骨架、再异步填行；有表但没行时多等几次
        val limit = MAX_ATTEMPTS
        val canRetry = report != null && report.tableCount > 0 && attempt < limit && report.rows == 0
        if (canRetry) {
            attempt++
            retryLimit = limit
            importBtn.postDelayed({ runExtract() }, minOf(700L * attempt, 1500L))
            return
        }

        importing = false
        importBtn.isEnabled = true
        importBtn.alpha = 1f
        importBtn.text = "导入当前页成绩"
        tip.text = when {
            report == null -> "成绩数据读不懂，点这行看诊断"
            report.tableCount == 0 -> "当前页没有表格：先登录并查询成绩，再点导入"
            else -> "没识别到成绩行：确认已点「查询」且课程/成绩列可见，点这行看诊断"
        }
        tip.setOnClickListener { showGradeDiagnostics(report) }
        showGradeDiagnostics(report)
    }

    /**
     * 作业模式：抓到条目就落库并回作业页；一条都没抓到但页面里有候选块时退避重抓
     * （学习通作业列表是异步拉接口填进去的，进页面立刻抓常常只有骨架）。
     */
    private fun handleHomeworkExtract(result: String?) {
        val raw = result ?: ""
        val report = runCatching { HomeworkParser.inspect(raw) }.getOrNull()
        if (report != null && report.items.isNotEmpty()) {
            importing = false
            HomeworkStore.save(this, report.items, web.url.orEmpty())
            importBtn.text = "已导入 ${report.items.size} 条作业"
            importBtn.alpha = 1f
            tip.text = "正在返回作业清单…"
            importBtn.postDelayed({
                android.widget.Toast.makeText(this, "已导入 ${report.items.size} 条作业", android.widget.Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            }, 380)
            return
        }

        // 「我的课程」页：识别到多门课程时直接问要不要自动逐门导入作业
        if (report != null && report.courseCards >= 2 && batchStage == BatchStage.NONE) {
            importing = false
            importBtn.isEnabled = true
            importBtn.alpha = 1f
            importBtn.text = "导入当前页作业"
            tip.text = "当前是「我的课程」：识别到 ${report.courseCards} 门课，可自动逐门导入作业"
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("导入全部学科作业")
                .setMessage("当前页是「我的课程」，识别到 ${report.courseCards} 门课程。\n自动逐门进入每门课的「作业」界面并导入？")
                .setPositiveButton("开始导入") { _, _ -> startBatch() }
                .setNegativeButton("先不用", null)
                .show()
            return
        }

        /*
         * 当前页只是课程外壳（顶部导航「任务/章节/作业…」+ 内嵌 iframe，自己一个字都没有）时，
         * 自动打开页面里的「作业」入口，或钻进第一个内容 frame，再抓一次。
         * 用 hwVisited + HW_MAX_HOPS 防止在几个 frame 之间来回打转。
         */
        // 课程外壳页（左边有 章节 / 讨论 / 考试… 那一列）：先点侧栏「作业」进入作业界面
        if (report != null && report.hasWorkTab && !hwClickedTab) {
            hwClickedTab = true
            attempt = 0
            retryLimit = HW_MAX_ATTEMPTS
            importBtn.text = "正在打开作业页面…"
            tip.text = "当前页是课程外壳，点开「作业」入口…"
            web.evaluateJavascript(CLICK_WORK_TAB_JS) { r ->
                val res = decodeJsString(r)
                tip.text = if (res.startsWith("clicked")) "已点开「作业」，正在读取作业列表…"
                else "正在读取页面…"
                importBtn.postDelayed({ if (homeworkMode) runExtract() }, 1800L)
            }
            return
        }

        val here = normalizedUrl(web.url.orEmpty())
        val candidate = homeworkCandidates(report, here)
            .firstOrNull { !hwVisited.contains(normalizedUrl(it)) }
        if (candidate != null && hwHop < HW_MAX_HOPS) {
            hwHop++
            hwVisited.add(normalizedUrl(candidate))
            attempt = 0
            retryLimit = HW_MAX_ATTEMPTS
            hwAutoPending = true
            importBtn.text = "正在打开作业页…"
            tip.text = "当前页是课程外壳，自动打开内嵌作业入口…（第 $hwHop/$HW_MAX_HOPS 次）"
            navigate(candidate)
            return
        }

        val canRetry = report != null && attempt < HW_MAX_ATTEMPTS &&
            (report.blocks == 0 || report.error == "noitems")
        if (canRetry) {
            attempt++
            retryLimit = HW_MAX_ATTEMPTS
            importBtn.postDelayed({ runExtract() }, minOf(800L * attempt, 1600L))
            return
        }

        importing = false
        importBtn.isEnabled = true
        importBtn.alpha = 1f
        importBtn.text = "导入当前页作业"
        tip.text = when {
            report == null -> "页面数据读不懂，点这行看诊断"
            report.blocks == 0 -> "没找到作业条目：先登录学习通，进到课程里的「作业」列表页再导入"
            else -> "读到 ${report.blocks} 个候选块但没识别出作业，点这行看诊断"
        }
        tip.setOnClickListener { showTextDiagnostics("作业诊断", report?.detail ?: "没有拿到页面数据") }
        showTextDiagnostics("作业诊断", report?.detail ?: "没有拿到页面数据")
    }

    private fun showGradeDiagnostics(report: GradeParser.Report?) {
        showTextDiagnostics("成绩诊断", report?.detail ?: "没有拿到页面数据")
    }

    /** 诊断弹层：正文可选中，一键复制发回来定位（成绩 / 作业共用） */
    private fun showTextDiagnostics(title: String, body: String) {
        val box = android.widget.ScrollView(this).apply {
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(8f))
            addView(TextView(this@BrowserActivity).apply {
                text = body
                textSize = 12f
                setTextColor(Pal.ink2(this@BrowserActivity))
                typeface = android.graphics.Typeface.MONOSPACE
                setLineSpacing(0f, 1.35f)
                setTextIsSelectable(true)
            })
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("复制") { _, _ ->
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("unihub-diag", body))
                android.widget.Toast.makeText(this, "已复制诊断信息", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun failureMessage(report: TimetableParser.Report?): String = when {
        report == null -> "没识别到课表：页面返回的数据读不懂，点这行看诊断"
        report.tableCount == 0 -> "页面里一个 <table> 都没有：课表可能整块画在 div 里，点这行看诊断"
        report.maxFilled == 0 ->
            "读到 ${report.tableCount} 张表，全是有骨架没内容的空表：课表还没填进来。" +
                "等课表格子里出现课程再点导入；也可以点页面上的「列表」视图后导入（那种排版也支持）。" +
                "点这行看每张表的规模"
        report.pickedTable < 0 ->
            "找到 ${report.tableCount} 张表，其中有内容的都不是周课表（没有一行 ≥5 个「星期X」），" +
                "把诊断发我。点这行看每张表的规模"
        report.headerRow < 0 ->
            "选中的第 ${report.pickedTable + 1} 张表认不出「星期X」表头，点这行看诊断"
        report.courseCells == 0 -> "读到表头了，但课表格子全是空的：先点「查询」再导入"
        else -> "课表格子里没解析出课程（${report.courseCells} 个格子有字），点这行看诊断"
    }

    /** 诊断弹层：把抓到的规模与几个格子摊开，可一键复制发回给我 */
    private fun showDiagnostics(report: TimetableParser.Report?) {
        val body = report?.detail ?: "没有拿到页面数据"
        val box = android.widget.ScrollView(this).apply {
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(8f))
            addView(TextView(this@BrowserActivity).apply {
                text = body
                textSize = 12f
                setTextColor(Pal.ink2(this@BrowserActivity))
                typeface = android.graphics.Typeface.MONOSPACE
                setLineSpacing(0f, 1.35f)
                setTextIsSelectable(true)
            })
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("课表诊断")
            .setView(box)
            .setPositiveButton("复制") { _, _ ->
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("timetable-diag", body))
                android.widget.Toast.makeText(this, "已复制诊断信息", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    // ------------------------------------------------------------ 作业：内嵌页识别 + 全部学科批量导入

    private val workUrlHint = Regex(
        "(worklist|dowork|stuwork|homework|assignment|/work[/?&]|作业)",
        RegexOption.IGNORE_CASE,
    )

    private fun normalizedUrl(url: String): String = url.trim().trimEnd('#').lowercase()

    private fun isChaoxingUrl(url: String): Boolean {
        val u = url.lowercase()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        return u.contains("chaoxing.com") || u.contains("chaoxing.cn")
    }

    /** 可以当内容页打开的 chaoxing 地址：排除登录 / 静态资源 / 验证码这类壳外页面 */
    private fun isChaoxingContentUrl(url: String): Boolean {
        if (!isChaoxingUrl(url)) return false
        val u = url.lowercase()
        if (u.contains("passport") || u.contains("/login") || u.contains("captcha") ||
            u.contains("/static") || u.contains("sso.") || u.contains("mooc1-api")
        ) return false
        return true
    }

    /**
     * 从诊断里挑「下一步该打开的作业入口」：导航里的「作业」链接优先，
     * 其次像作业列表的 frame，最后才是任意内容 frame。
     */
    private fun homeworkCandidates(report: HomeworkParser.Report?, current: String): List<String> {
        if (report == null) return emptyList()
        val out = ArrayList<String>()
        out.addAll(report.navWorkUrls)
        out.addAll(report.frames.filter { workUrlHint.containsMatchIn(it) })
        out.addAll(report.frames)
        val cur = normalizedUrl(current)
        return out
            .map { it.trim() }
            .filter { it.startsWith("http") && isChaoxingContentUrl(it) && normalizedUrl(it) != cur }
            .distinctBy { normalizedUrl(it) }
    }

    private fun toggleBatch() {
        if (batchStage == BatchStage.NONE) startBatch() else stopBatch()
    }

    private fun startBatch() {
        batchCourses.clear()
        batchCollected.clear()
        batchFailed.clear()
        batchVisited.clear()
        batchIndex = -1
        batchHops = 0
        batchCoursesTries = 0
        batchPageTries = 0
        batchCourseFrames.clear()
        batchCourseFrameHops = 0
        batchClickedTab = false
        batchCourseHandled = false
        batchWorkUrl = ""
        batchFallbackCount = 0
        hwAutoPending = false
        hwClickedTab = false
        importBtn.removeCallbacks(batchCoursesTask)
        importBtn.removeCallbacks(batchPageTask)
        batchSeq++
        batchStage = BatchStage.COURSES
        importing = true
        importBtn.isEnabled = true
        importBtn.alpha = 1f
        importBtn.text = "停止并保存已导入的"
        tip.setOnClickListener(null)
        tip.isClickable = false
        tip.text = "正在打开「我的课程」…"
        loadBatchUrl(CHAOXING_COURSES)
    }

    private fun stopBatch() {
        if (batchStage == BatchStage.NONE) return
        batchStage = BatchStage.NONE
        batchSeq++
        importBtn.removeCallbacks(batchCoursesTask)
        importBtn.removeCallbacks(batchPageTask)
        importing = false
        importBtn.isEnabled = true
        importBtn.alpha = 1f
        importBtn.text = if (batchMode) "重新导入全部学科" else "导入当前页作业"
        val n = batchCollected.size
        if (n > 0) HomeworkStore.merge(this, batchCollected, "全部学科批量导入")
        tip.text = if (n > 0) "已停止：保存了 $n 条作业（已读到第 ${(batchIndex + 1).coerceIn(1, batchCourses.size.coerceAtLeast(1))} 门）"
        else "已停止：还没抓到作业"
        if (n > 0) setResult(RESULT_OK)
    }

    private fun loadBatchUrl(url: String) {
        batchPageTries = 0
        batchSeq++
        importBtn.removeCallbacks(batchPageTask)
        status.visibility = View.GONE
        if (url != blankRetryUrl) blankRetried = false
        web.setBackgroundColor(Color.WHITE)
        web.loadUrl(url)
        if (::loadingText.isInitialized) {
            loadingText.text = "正在打开页面…"
            loadingText.visibility = View.VISIBLE
        }
    }

    private fun onBatchPageFinished(url: String?) {
        progress.visibility = View.GONE
        if (::loadingText.isInitialized) loadingText.visibility = View.GONE
        when (batchStage) {
            BatchStage.COURSES -> {
                importBtn.removeCallbacks(batchCoursesTask)
                importBtn.postDelayed(batchCoursesTask, 1600L)
            }
            BatchStage.PAGE -> {
                importBtn.removeCallbacks(batchPageTask)
                importBtn.postDelayed(batchPageTask, 1500L)
            }
            BatchStage.NONE -> Unit
        }
    }

    /** evaluateJavascript 回包是 JSON 字符串字面量，先解成普通字符串 */
    private fun decodeJsString(raw: String?): String {
        val t = raw?.trim().orEmpty()
        if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            return runCatching { org.json.JSONTokener(t).nextValue() as? String ?: t }.getOrDefault(t)
        }
        return t
    }

    /** 第 1 步：从「我的课程」枚举课程卡片 */
    private fun batchReadCourses() {
        if (batchStage != BatchStage.COURSES) return
        val seq = batchSeq
        web.evaluateJavascript(COURSE_LIST_EXTRACT_JS) { raw ->
            if (seq != batchSeq || batchStage != BatchStage.COURSES) return@evaluateJavascript
            val text = decodeJsString(raw)
            val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
            val list = ArrayList<BatchCourse>()
            val arr = obj?.optJSONArray("courses")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url").trim()
                    val n = o.optString("name").trim().ifBlank { "课程 ${list.size + 1}" }
                    if (!u.startsWith("http")) continue
                    if (list.any { it.url == u }) continue
                    list.add(BatchCourse(n, u))
                }
            }
            if (list.isEmpty()) {
                // 「我的课程」本身可能也是外壳页：课程列表在内嵌 frame 里，自动钻进去
                val frameList = ArrayList<String>()
                obj?.optJSONArray("frames")?.let { fa ->
                    for (i in 0 until fa.length()) {
                        val u = fa.optString(i).trim()
                        if (u.isNotEmpty()) frameList.add(u)
                    }
                }
                val here = normalizedUrl(web.url.orEmpty())
                val frame = frameList.firstOrNull {
                    it.startsWith("http") && isChaoxingContentUrl(it) &&
                        normalizedUrl(it) != here && !batchCourseFrames.contains(normalizedUrl(it))
                }
                if (frame != null && batchCourseFrameHops < 2) {
                    batchCourseFrameHops++
                    batchCourseFrames.add(normalizedUrl(frame))
                    tip.text = "「我的课程」内容在内嵌页里，自动打开…（第 $batchCourseFrameHops/2 次）"
                    loadBatchUrl(frame)
                    return@evaluateJavascript
                }
                batchCoursesTries++
                if (batchCoursesTries <= 3) {
                    tip.text = "「我的课程」还没渲染出课程，第 $batchCoursesTries/3 次重试…"
                    importBtn.removeCallbacks(batchCoursesTask)
                    importBtn.postDelayed(batchCoursesTask, 1500L)
                    return@evaluateJavascript
                }
                val diag = buildString {
                    append("courses = 0\n")
                    obj?.optJSONObject("diag")?.let { d ->
                        for (k in d.keys()) append(k).append(" = ").append(d.opt(k)).append('\n')
                    }
                    val fr = obj?.optJSONArray("frames")
                    if (fr != null && fr.length() > 0) {
                        append("\n内嵌 frame：\n")
                        for (i in 0 until minOf(fr.length(), 8)) append("· ").append(fr.optString(i)).append('\n')
                    }
                    val hrefs = obj?.optJSONArray("hrefs")
                    if (hrefs != null && hrefs.length() > 0) {
                        append("\n页面里部分链接：\n")
                        for (i in 0 until minOf(hrefs.length(), 12)) append("· ").append(hrefs.optString(i)).append('\n')
                    }
                    val pt = obj?.optString("pageText").orEmpty()
                    if (pt.isNotBlank()) append("\n页面文字（前 600 字）：\n").append(pt)
                }
                finishBatch("没在「我的课程」里识别到课程卡片：确认已登录且有课程，或改用单页导入", diag)
                return@evaluateJavascript
            }
            batchCourses.addAll(list)
            batchIndex = -1
            startNextCourse()
        }
    }

    /** 逐门课程：打开课程页 → 找「作业」入口/内嵌 frame → 抓条目 → 下一门 */
    private fun startNextCourse() {
        if (batchStage == BatchStage.NONE) return
        batchIndex++
        batchHops = 0
        batchVisited.clear()
        batchClickedTab = false
        batchCourseHandled = false
        batchWorkUrl = ""
        if (batchIndex >= batchCourses.size) {
            finishBatch(null)
            return
        }
        val c = batchCourses[batchIndex]
        batchVisited.add(normalizedUrl(c.url))
        tip.text = "第 ${batchIndex + 1}/${batchCourses.size} 门：${c.name} · 正在打开课程页…"
        loadBatchUrl(c.url)
    }

    private fun batchInspectPage() {
        if (batchStage != BatchStage.PAGE || batchCourseHandled) return
        val seq = batchSeq
        web.evaluateJavascript(HOMEWORK_EXTRACT_JS) { raw ->
            if (seq != batchSeq || batchStage != BatchStage.PAGE || batchCourseHandled) return@evaluateJavascript
            val report = runCatching { HomeworkParser.inspect(raw ?: "") }.getOrNull()
            val course = batchCourses.getOrNull(batchIndex)
            val name = course?.name.orEmpty()
            val prefix = "第 ${batchIndex + 1}/${batchCourses.size} 门：$name"

            // 1) 当前页已经是作业列表：直接把条目记到这个课程名下
            if (report != null && report.items.isNotEmpty()) {
                batchWorkUrl = web.url.orEmpty()
                report.items.forEach { h ->
                    batchCollected.add(if (h.course.isBlank()) h.copy(course = name) else h)
                }
                batchCourseHandled = true
                tip.text = "$prefix · 抓到 ${report.items.size} 条"
                importBtn.removeCallbacks(batchPageTask)
                importBtn.postDelayed({ startNextCourse() }, 450L)
                return@evaluateJavascript
            }

            // 2) 课程外壳页（左边 章节/讨论/考试/资料 + 作业）：点侧栏「作业」进入作业界面
            if (report != null && report.hasWorkTab && !batchClickedTab) {
                batchClickedTab = true
                web.evaluateJavascript(CLICK_WORK_TAB_JS) { r ->
                    val res = decodeJsString(r)
                    if (seq == batchSeq && batchStage == BatchStage.PAGE && !batchCourseHandled) {
                        tip.text = if (res.startsWith("clicked")) "$prefix · 已点开「作业」，读取中…"
                        else "$prefix · 正在查找作业入口…"
                        importBtn.removeCallbacks(batchPageTask)
                        importBtn.postDelayed(batchPageTask, 1800L)
                    }
                }
                return@evaluateJavascript
            }

            // 3) 页面里有直接可用的「作业」入口链接 / 内嵌 frame：打开它
            val here = normalizedUrl(web.url.orEmpty())
            val candidate = homeworkCandidates(report, here)
                .firstOrNull { !batchVisited.contains(normalizedUrl(it)) }
            if (candidate != null && batchHops < BATCH_MAX_HOPS) {
                batchHops++
                batchVisited.add(normalizedUrl(candidate))
                batchWorkUrl = candidate
                tip.text = "$prefix · 进入作业界面…"
                loadBatchUrl(candidate)
                return@evaluateJavascript
            }

            // 4) 页面可能还在异步渲染：同一页再等两次
            if (batchPageTries < 2) {
                batchPageTries++
                tip.text = "$prefix · 等作业列表加载（$batchPageTries/2）…"
                importBtn.removeCallbacks(batchPageTask)
                importBtn.postDelayed(batchPageTask, 1300L)
                return@evaluateJavascript
            }

            // 5) 结算：没解析出条目就把「作业界面」存成一条课程入口，点击直接进作业界面
            batchCourseHandled = true
            val finalUrl = web.url.orEmpty()
            if (batchWorkUrl.isBlank() && workUrlHint.containsMatchIn(finalUrl)) batchWorkUrl = finalUrl
            if (batchWorkUrl.isNotBlank()) {
                batchFallbackCount++
                batchCollected.add(
                    HomeworkStore.Homework(
                        course = name.ifBlank { "课程 ${batchIndex + 1}" },
                        title = "",
                        dueAt = 0L,
                        status = "",
                        url = batchWorkUrl,
                    )
                )
                tip.text = "$prefix · 没解析出作业条目，已存作业界面入口"
            } else {
                batchFailed.add(if (name.isBlank()) "第 ${batchIndex + 1} 门" else name)
                tip.text = "$prefix · 没找到作业界面，跳过"
            }
            importBtn.removeCallbacks(batchPageTask)
            importBtn.postDelayed({ startNextCourse() }, 450L)
        }
    }

    private fun finishBatch(problem: String?, diag: String = "") {
        val wasRunning = batchStage != BatchStage.NONE
        batchStage = BatchStage.NONE
        batchSeq++
        importBtn.removeCallbacks(batchCoursesTask)
        importBtn.removeCallbacks(batchPageTask)
        importing = false
        importBtn.isEnabled = true
        importBtn.alpha = 1f
        importBtn.text = if (batchMode) "重新导入全部学科" else "导入当前页作业"
        val total = batchCollected.size
        val merged = if (total > 0) HomeworkStore.merge(this, batchCollected, "全部学科批量导入")
        else HomeworkStore.load(this)
        val summary = if (problem != null) problem else buildString {
            append("抓完 ${batchCourses.size} 门课程：")
            append("共写入 $total 条作业")
            if (batchFallbackCount > 0) append("（其中 $batchFallbackCount 门只存了作业界面入口）")
            if (batchFailed.isNotEmpty()) {
                append("，${batchFailed.size} 门没找到作业（")
                append(batchFailed.take(4).joinToString("、"))
                if (batchFailed.size > 4) append("…")
                append("）")
            }
            append("。本机现有 ${merged.size} 条作业。")
        }
        tip.text = summary
        if (diag.isNotBlank()) {
            tip.isClickable = true
            tip.setOnClickListener { showTextDiagnostics("批量导入诊断", diag) }
        }
        if (total > 0) setResult(RESULT_OK)
        if (wasRunning || problem != null) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("全部学科导入")
                .setMessage(summary)
                .setPositiveButton("完成") { _, _ -> finish() }
                .setNegativeButton("留在此页", null)
                .show()
        }
    }

    // ------------------------------------------------------------ 其它

    private fun registerBack() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goBackOrFinish()
            }
        })
    }

    private fun goBackOrFinish() {
        if (batchStage != BatchStage.NONE) {
            stopBatch()
            finish()
            return
        }
        if (web.canGoBack()) web.goBack() else finish()
    }

    inner class Bridge {
        @JavascriptInterface
        fun open(url: String) {
            runOnUiThread { if (url.isNotBlank()) load(url) }
        }

        @JavascriptInterface
        fun sample() {
            runOnUiThread { loadSample() }
        }

        @JavascriptInterface
        fun sampleZf() {
            runOnUiThread { loadSampleZf() }
        }

        @JavascriptInterface
        fun home() {
            runOnUiThread { loadHome() }
        }
    }

    companion object {
        const val EXTRA_URL = "extra_url"

        /** 调用方覆盖顶栏标题 / 副标题（作业插件跳转作答、成绩页复用同一套浏览器时用） */
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"

        /** 导入模式：缺省为课表；传 MODE_GRADE 抓成绩表，传 MODE_HOMEWORK 抓学习通作业 */
        const val EXTRA_MODE = "import_mode"
        const val MODE_TIMETABLE = "timetable"
        const val MODE_GRADE = "grade"
        const val MODE_HOMEWORK = "homework"
        /** 只读浏览：作业清单点进作答 / 作业界面，不显示导入条 */
        const val MODE_BROWSE = "browse"
        /** 全部学科批量导入：自动读「我的课程」→ 逐门进「作业」→ 合并到清单 */
        const val MODE_HOMEWORK_ALL = "homework_all"

        /** 学习通首页（未登录时就是登录页） */
        private const val CHAOXING_HOME = "https://i.chaoxing.com"

        /** 学习通账号密码 / 验证码登录页（带 refer，登完回课程页） */
        private const val CHAOXING_LOGIN =
            "https://passport2.chaoxing.com/login?fid=&refer=https%3A%2F%2Fmooc1.chaoxing.com%2Fvisit%2Finteraction"

        /** 我的课程：登录后进课程 → 作业列表 */
        private const val CHAOXING_COURSES = "https://mooc1.chaoxing.com/visit/interaction"

        /** 作业列表异步填充，没扫到条目时最多再抓几次 */
        private const val HW_MAX_ATTEMPTS = 5

        /** 当前页是课程外壳时，最多自动钻进几层「作业」入口 / frame */
        private const val HW_MAX_HOPS = 3

        /** 批量导入每门课最多自动钻进几层 */
        private const val BATCH_MAX_HOPS = 4

        /**
         * 学习通作业列表抽取 v3。页面实证：课程页左侧「作业」tab 选中时，
         * 右侧作业行 = 蓝色「作业」图标 + 标题 + 未交/已交 + 提交时间：2026-... + 智能分析。
         * 只认带作业链接或作业状态词的行，课程卡片 / 导航 / 「课程已结束」一律不收；
         * 附带 `workTab` / `courseCards` 诊断，便于区分「课程外壳」和「我的课程」。
         */
        private const val HOMEWORK_EXTRACT_JS = """
(function(){
  // ---- 作业列表抽取 v3 ----
  // 只认「像作业的行」：要么带作业链接（dowork/worklist 等），要么带作业状态词（未完成/已完成/未交/待批阅…），
  // 课程卡片 / 导航壳 /「课程已结束」这类文案一律丢掉，避免把「我的课程」页和课程外壳页当作业存下来。
  function clean(s){return (s==null?'':String(s)).replace(/\u00a0/g,' ').replace(/\s+/g,' ').trim();}
  function abs(h){
    if(!h) return '';
    h=String(h).trim();
    if(/^(javascript|mailto|tel|data|blob):/i.test(h)) return '';
    if(h.indexOf('//')===0) h=location.protocol+h;
    try{return new URL(h, location.href).href;}catch(e){return '';}
  }
  function textOf(el){
    if(!el) return '';
    var t=clean(el.innerText);
    if(t) return t;
    return clean(el.textContent);
  }
  var roots=[], frameUrls=[], shadows=0, seenDocs=[], seenFrames=[];
  function collect(root, depth){
    if(!root || seenDocs.indexOf(root)>=0 || depth>3) return;
    seenDocs.push(root);
    if(root.querySelectorAll) roots.push(root);
    var q;
    try{q=root.querySelectorAll('*');}catch(e){q=[];}
    for(var i=0;i<q.length;i++){
      var el=q[i];
      var sr=null;
      try{sr=el.shadowRoot;}catch(e){}
      if(sr){shadows++;collect(sr,depth);}
      var tag=(el.tagName||'').toLowerCase();
      if(tag==='iframe'||tag==='frame'){
        var src=abs(el.getAttribute('src'));
        var live='';
        try{
          var w=el.contentWindow;
          if(w && w.location && w.location.href) live=w.location.href;
        }catch(e){}
        var fu=abs(src||live);
        if(fu && fu.indexOf('about:blank')!==0 && seenFrames.indexOf(fu)<0){
          seenFrames.push(fu);
          frameUrls.push(fu);
        }
        var d=null;
        try{d=el.contentDocument||(el.contentWindow&&el.contentWindow.document);}catch(e){}
        if(d) collect(d,depth+1);
      }
    }
  }
  collect(document,0);

  var SELECTORS=['.work-item','.workItem','.work_item','.work-list li','.work_list li',
    '.workList li','.work-list>div','.list-item','.listItem','.task-item','.taskItem',
    '.homework-item','.homeworkItem','.workList>div','ul li','tr','dl','.item','.cell',
    '.list-row','.listRow','.work-cell','.workCell'];
  var LINK_HINT=/(dowork|stuwork|worklist|workId=|\/work\/|\/work\?|homework|assignment)/i;
  var STATUS_WORDS=['未交','未提交','已完成','已提交','已交','待批阅','已批阅','待评分',
    '已评分','待完成','未完成','未开始','进行中','已截止','已过期','待重做','待提交'];
  var TIME_RE=/(\d{4}\s*[-/年.]\s*\d{1,2}\s*[-/月.]\s*\d{1,2}\s*日?(\s*\d{1,2}[:：]\d{2})?)|(\d{1,2}\s*[-/月.]\s*\d{1,2}\s*日?\s*\d{1,2}[:：]\d{2})|((剩余|还有|剩)\s*\d+\s*(天|小时|分钟)[^\u3002\uff1b;,]{0,12})/;
  var JUNK_TITLES=['课程已结束','课程已开始','课程结束','已结束','已截止','已过期','全部',
    '已完成','未完成','未交','已交','待批阅','已批阅','待评分','已评分','作业','考试',
    '智能分析','查看','详情','进入课程','课程门户','任务','章节','讨论','资料'];
  function isJunkTitle(t){
    if(!t) return true;
    if(JUNK_TITLES.indexOf(t)>=0) return true;
    if(t.length<=2) return true;
    if(t.indexOf('已结束')>=0 || t.indexOf('已截止')>=0) return true;
    return false;
  }
  var seenEl=[], items=[], scanned=0, classHits=[], linkSamples=[];
  function statusHits(t){
    var n=0;
    for(var i=0;i<STATUS_WORDS.length;i++){
      var w=STATUS_WORDS[i];
      var from=0;
      while(t.indexOf(w, from)>=0){ n++; from+=w.length; if(n>2) return 3; }
    }
    return n;
  }
  function hasStatus(t){
    for(var i=0;i<STATUS_WORDS.length;i++){ if(t.indexOf(STATUS_WORDS[i])>=0) return STATUS_WORDS[i]; }
    return '';
  }
  function remember(cls){
    if(classHits.length>=8) return;
    var c=clean(cls).slice(0,48);
    if(c && classHits.indexOf(c)<0) classHits.push(c);
  }
  function pickHref(el){
    var as=el.querySelectorAll('a[href]');
    var i,h;
    for(i=0;i<as.length;i++){
      h=abs(as[i].getAttribute('href'));
      if(h && LINK_HINT.test(h)) return h;
    }
    var own=el.getAttribute&&(el.getAttribute('data-href')||el.getAttribute('data-url'));
    if(own){
      h=abs(own);
      if(h && LINK_HINT.test(h)) return h;
    }
    return '';
  }
  function hasCourseLink(el){
    var as;
    try{as=el.querySelectorAll('a[href]');}catch(e){return false;}
    for(var i=0;i<as.length;i++){
      var h=abs(as[i].getAttribute('href'));
      if(!h) continue;
      if(/(\/mycourse\/|mycourse-ans|visit\/interaction|\/course\/)/i.test(h) && !LINK_HINT.test(h)) return true;
    }
    return false;
  }
  function pickTitle(el,href){
    var as=el.querySelectorAll('a');
    var i,t;
    if(href){
      for(i=0;i<as.length;i++){
        if(abs(as[i].getAttribute('href'))===href){
          t=textOf(as[i]);
          if(t && t.length>=2 && !isJunkTitle(t)) return t;
        }
      }
    }
    var cs=el.querySelectorAll('.work-title,.workTitle,.work_title,.workName,.work_name,.taskTitle,.task-title,.title,.tit,.name,h3,h4,h5,strong,b');
    for(i=0;i<cs.length;i++){
      t=textOf(cs[i]);
      if(t && t.length>=2 && !isJunkTitle(t)) return t;
    }
    var raw=textOf(el);
    var lines=raw.split('\n');
    var best='';
    for(i=0;i<lines.length;i++){
      var ln=clean(lines[i]);
      if(ln.length<2 || isJunkTitle(ln)) continue;
      if(TIME_RE.test(ln) && ln.length<12) continue;
      var st=hasStatus(ln);
      if(st && ln.length<=st.length+3) continue;
      if(ln.length>best.length) best=ln;
    }
    return best;
  }
  function pickCourse(el){
    var cs=el.querySelectorAll('.course,.course-name,.courseName,.kcmc,.kcname,.course_name');
    for(var i=0;i<cs.length;i++){
      var t=textOf(cs[i]);
      if(t && t.length>=2 && t.length<=40) return t;
    }
    return '';
  }
  function addBlock(el, hrefIn){
    if(!el || seenEl.indexOf(el)>=0) return;
    seenEl.push(el);
    scanned++;
    var raw=textOf(el);
    if(!raw || raw.length<4 || raw.length>800) return;
    // 侧栏 / 顶栏导航（同时出现「错题集」「课程图谱」这种字样的块肯定不是一条作业）
    if(raw.indexOf('课程图谱')>=0 || raw.indexOf('错题集')>=0) return;
    var href=hrefIn || pickHref(el);
    var isWork=!!href && LINK_HINT.test(href);
    var status=hasStatus(raw);
    if(!isWork && !status) return;
    // 课程卡片：带课程页链接或封面图，且不是作业链接
    if(!isWork && (hasCourseLink(el) || (el.querySelector && el.querySelector('img')))) return;
    var title=pickTitle(el,href);
    if(!title || isJunkTitle(title) || title.length>80) return;
    var tm=TIME_RE.exec(raw);
    var timeText=tm?clean(tm[0]):'';
    remember(el.className);
    items.push({title:title,course:pickCourse(el),time:timeText,status:status,href:href});
  }

  // A. 候选选择器
  for(var si=0; si<SELECTORS.length; si++){
    for(var ri=0; ri<roots.length; ri++){
      var els;
      try{els=roots[ri].querySelectorAll(SELECTORS[si]);}catch(e){continue;}
      for(var e=0;e<els.length;e++) addBlock(els[e]);
    }
  }
  // B. 作业链接兜底：以链接向上找一行
  for(var ri2=0; ri2<roots.length; ri2++){
    var as;
    try{as=roots[ri2].querySelectorAll('a[href]');}catch(e){continue;}
    for(var ai=0; ai<as.length; ai++){
      var a=as[ai];
      var h=abs(a.getAttribute('href'));
      if(!h) continue;
      var isWork=LINK_HINT.test(h);
      if(isWork && linkSamples.length<14) linkSamples.push((textOf(a)||'-').slice(0,26)+' | '+h.slice(0,110));
      if(!isWork) continue;
      var row=a;
      for(var up=0; up<6 && row.parentElement; up++){
        row=row.parentElement;
        var rt=clean(row.textContent||'');
        if(rt.length>260) break;
        if(rt.length>=10) break;
      }
      addBlock(row, h);
    }
  }
  // 从状态词元素向上找「最小的一行」：文字长度 10~260，且去掉状态词/时间后还剩 ≥4 字的标题
  function rowFrom(el){
    var cur=el;
    for(var k=0;k<7 && cur;k++){
      var t=clean(cur.textContent||'');
      if(t.length>260) return null;
      if(t.length>=10){
        var rest=t;
        for(var si2=0; si2<STATUS_WORDS.length; si2++) rest=rest.split(STATUS_WORDS[si2]).join(' ');
        rest=clean(rest.replace(TIME_RE,' '));
        if(rest.length>=4) return cur;
      }
      cur=cur.parentElement;
    }
    return null;
  }
  // C. 状态词兜底：短状态文本向上找「只含这一个状态词」的那一行
  for(var ri3=0; ri3<roots.length; ri3++){
    var all;
    try{all=roots[ri3].querySelectorAll('span,div,em,i,p,b,strong,td,li,a,label');}catch(e){continue;}
    var lim3=Math.min(all.length, 3000);
    for(var bi=0; bi<lim3; bi++){
      var el2=all[bi];
      var tc=clean(el2.textContent);
      if(tc.length<2 || tc.length>8) continue;
      if(!hasStatus(tc)) continue;
      var row2=rowFrom(el2);
      if(row2) addBlock(row2);
    }
  }
  // D. 重复行结构兜底：同一父节点下 ≥2 个兄弟都带状态词 → 每个兄弟当成一行
  for(var ri4=0; ri4<roots.length; ri4++){
    var boxes;
    try{boxes=roots[ri4].querySelectorAll('div,ul,ol,tbody');}catch(e){continue;}
    var lim4=Math.min(boxes.length, 1200);
    for(var x=0; x<lim4; x++){
      var box=boxes[x];
      if(!box.children || box.children.length<2 || box.children.length>80) continue;
      var hits=0, rows=[];
      for(var c=0; c<box.children.length; c++){
        var ch=box.children[c];
        var ct=clean(ch.textContent);
        if(ct.length>=8 && ct.length<=260 && statusHits(ct)>=1){ hits++; rows.push(ch); }
      }
      if(hits>=2){
        for(var r=0; r<rows.length; r++) addBlock(rows[r]);
      }
    }
  }

  // E. 收集「作业」入口链接：导航里的「作业」文字，或 onclick/data-url 里藏的 work 地址
  var navWork=[];
  function addNav(h){
    if(!h || !/^https?:/i.test(h)) return;
    if(!/chaoxing\.(com|cn)/i.test(h)) return;
    if(navWork.indexOf(h)>=0) return;
    if(navWork.length<12) navWork.push(h);
  }
  function urlFromAttrs(el){
    var attr=(el.getAttribute('onclick')||'')+' '+(el.getAttribute('data-url')||'')+' '+(el.getAttribute('data-href')||'');
    if(!attr || attr.replace(/\s/g,'').length<4) return '';
    var m=/(https?:\/\/[^'")\s]+)/i.exec(attr);
    if(!m) m=/(?:location\.href|window\.open|openWin|openUrl)\s*[=(]\s*['"]([^'"]+)['"]/i.exec(attr);
    if(!m) m=/['"]([^'"]*(?:worklist|dowork|stuwork|homework)[^'"]*)['"]/i.exec(attr);
    return m ? abs(m[1]) : '';
  }
  for(var ni=0; ni<roots.length; ni++){
    var na;
    try{na=roots[ni].querySelectorAll('a[href],a[onclick],[onclick],[data-url],[data-href]');}catch(e){continue;}
    for(var nk=0; nk<na.length; nk++){
      var ael=na[nk];
      var at=textOf(ael);
      var ah=abs(ael.getAttribute('href'));
      if(!ah) ah=urlFromAttrs(ael);
      if(!ah) continue;
      var textHit = at.length>0 && at.length<=12 && at.indexOf('作业')>=0;
      var linkHit = LINK_HINT.test(ah) && /chaoxing\.(com|cn)/i.test(ah);
      if(textHit || linkHit) addNav(ah);
    }
  }

  // F. 侧栏「作业」导航是否存在（课程外壳页：章节/讨论/考试/资料 同屏出现，且不是作业列表行里的蓝色「作业」角标）
  var workTab = false;
  (function(){
    var cands;
    try{cands=document.querySelectorAll('a,li,dd,span,div,p');}catch(e){cands=[];}
    var lim=Math.min(cands.length, 4000);
    for(var i=0;i<lim;i++){
      var el=cands[i];
      var t=clean(el.innerText||el.textContent);
      if(t!=='作业') continue;
      var ctx='', up=el;
      for(var d=0; d<4 && up; d++){
        up=up.parentElement;
        if(up && (up.tagName||'').toLowerCase()!=='body') ctx+=' '+clean(up.innerText||'');
        if(ctx.length>400) break;
      }
      if(/已完成|未完成|未交|待批阅|已批阅/.test(ctx)) continue;
      if(!/章节/.test(ctx)) continue;
      if(!/讨论|考试|资料|任务/.test(ctx)) continue;
      workTab=true;
      break;
    }
  })();

  // G. 页面像不像「我的课程」：数一下同时带 courseid+clazzid 的学习页链接
  var courseCards=0;
  (function(){
    var seenK={};
    for(var ri5=0; ri5<roots.length; ri5++){
      var as5;
      try{as5=roots[ri5].querySelectorAll('a[href]');}catch(e){continue;}
      for(var ai5=0; ai5<as5.length; ai5++){
        var h5=abs(as5[ai5].getAttribute('href'));
        if(!h5 || !/chaoxing\.(com|cn)/i.test(h5)) continue;
        if(/(dowork|stuwork|worklist|homework|exam|passport|\/login|course\/portal|portal\.)/i.test(h5)) continue;
        if(!/(mycourse|mycourse-ans|studentcourse|visit\/interaction)/i.test(h5)) continue;
        var m1=/[?&](courseid|courseId)=([^&#]+)/i.exec(h5);
        var m2=/[?&](clazzid|clazzId)=([^&#]+)/i.exec(h5);
        if(!m1 || !m2) continue;
        seenK[(m1[2]+'|'+m2[2]).toLowerCase()]=1;
      }
    }
    for(var k in seenK){ if(seenK.hasOwnProperty(k)) courseCards++; }
  })();

  var bodyText='';
  try{bodyText=clean(document.body?document.body.innerText:'');}catch(e){}
  var diag={ver:3,blocks:scanned,items:items.length,docs:roots.length,shadows:shadows,
    frames:frameUrls.length,workTab:workTab?1:0,courseCards:courseCards,url:location.href,title:document.title||'',pageLen:bodyText.length};
  if(classHits.length) diag.classes=classHits.join(' ; ');
  if(linkSamples.length) diag.links=linkSamples.join(' ; ');
  var payload={items:items.slice(0,200),diag:diag,frames:frameUrls.slice(0,8),
    navWork:navWork.slice(0,8),pageUrl:location.href,workTab:workTab?1:0,courseCards:courseCards,pageText:bodyText.slice(0,600)};
  if(!items.length) payload.error='noitems';
  return JSON.stringify(payload);
})()
"""

        /**
         * 「我的课程」课程卡片抽取 v2：只认 chaoxing + courseid & clazzid + 学习页路径；
         * BAD_NAMES 过滤「课程已结束 / 已开始」这类状态文案，向上找卡片标题时防串卡。
         */
        private const val COURSE_LIST_EXTRACT_JS = """
(function(){
  // ---- 「我的课程」课程卡片抽取 v2 ----
  // 只认「学习页」链接：chaoxing 域名 + 同时带 courseid & clazzid + 路径是 mycourse / studentcourse / stu / visit/interaction，
  // 排除课程门户 / 作业 / 考试 / 登录等链接；同一门课多个链接时保留学习页（studentcourse / stu）那条。
  function clean(s){return (s==null?'':String(s)).replace(/\u00a0/g,' ').replace(/\s+/g,' ').trim();}
  function abs(h){
    if(!h) return '';
    h=String(h).trim();
    if(/^(javascript|mailto|tel|data|blob):/i.test(h)) return '';
    if(h.indexOf('//')===0) h=location.protocol+h;
    try{return new URL(h, location.href).href;}catch(e){return '';}
  }
  function textOf(el){
    if(!el) return '';
    var t=clean(el.innerText);
    if(t) return t;
    return clean(el.textContent);
  }
  var roots=[], seenDocs=[], frameUrls=[], seenFrames=[];
  function collect(root, depth){
    if(!root || seenDocs.indexOf(root)>=0 || depth>3) return;
    seenDocs.push(root);
    if(root.querySelectorAll) roots.push(root);
    var q;
    try{q=root.querySelectorAll('*');}catch(e){q=[];}
    for(var i=0;i<q.length;i++){
      var el=q[i];
      var sr=null;
      try{sr=el.shadowRoot;}catch(e){}
      if(sr) collect(sr,depth);
      var tag=(el.tagName||'').toLowerCase();
      if(tag==='iframe'||tag==='frame'){
        var src=abs(el.getAttribute('src'));
        var live='';
        try{
          var w=el.contentWindow;
          if(w && w.location && w.location.href) live=w.location.href;
        }catch(e){}
        var fu=abs(src||live);
        if(fu && fu.indexOf('about:blank')!==0 && seenFrames.indexOf(fu)<0){
          seenFrames.push(fu);
          frameUrls.push(fu);
        }
        var d=null;
        try{d=el.contentDocument||(el.contentWindow&&el.contentWindow.document);}catch(e){}
        if(d) collect(d,depth+1);
      }
    }
  }
  collect(document,0);

  function param(u, names){
    for(var i=0;i<names.length;i++){
      var re=new RegExp('[?&]'+names[i]+'=([^&#]+)','i');
      var m=re.exec(u);
      if(m){ try{return decodeURIComponent(m[1]);}catch(e){return m[1];} }
    }
    return '';
  }
  function isCourseUrl(h){
    if(!/^https?:/i.test(h)) return false;
    if(!/chaoxing\.(com|cn)/i.test(h)) return false;
    if(/(dowork|stuwork|worklist|homework|exam|passport|\/login|course\/portal|portal\.|\/sso)/i.test(h)) return false;
    var cid=param(h,['courseid','courseId']);
    var clz=param(h,['clazzid','clazzId']);
    if(!cid || !clz) return false;
    return /(mycourse|mycourse-ans|studentcourse|visit\/interaction)/i.test(h);
  }
  function urlScore(h){
    if(/\/mycourse\/(studentcourse|stu)/i.test(h)) return 3;
    if(/mooc2-ans\/mycourse\/stu/i.test(h)) return 3;
    if(/mycourse/i.test(h)) return 2;
    return 1;
  }
  var BAD_NAMES=['进入课程','查看','开始学习','去学习','学习','继续学习','课程详情','课程门户',
    '进入学习','查看详情','进入','打开','课程已结束','课程已开始','课程结束','已结束','已截止',
    '已过期','已完成','未完成','待考核','学习中'];
  function isBadName(t){
    if(!t || t.length<2 || t.length>50) return true;
    if(BAD_NAMES.indexOf(t)>=0) return true;
    if(/课程已结束|课程已开始|课程结束|已截止|已过期/.test(t)) return true;
    return false;
  }
  function nameOf(a){
    var t=clean(a.getAttribute('title')) || clean(a.getAttribute('data-name'));
    if(!isBadName(t)) return t;
    var img=a.querySelector ? a.querySelector('img[alt]') : null;
    if(img){
      t=clean(img.getAttribute('alt'));
      if(!isBadName(t)) return t;
    }
    var card=a;
    for(var up=0; up<5 && card.parentElement; up++){
      card=card.parentElement;
      // 爬出卡片边界（父容器里已经有两个以上课程链接）就停，避免拿到隔壁课程的标题
      var cnt=0;
      try{
        var aa=card.querySelectorAll('a[href]');
        for(var z=0; z<aa.length; z++){ if(isCourseUrl(abs(aa[z].getAttribute('href')))) cnt++; }
      }catch(e){}
      if(cnt>1) break;
      var tit=card.querySelector ? card.querySelector('.course-name,.courseName,.course_name,.course-title,.courseTitle,.title,.tit,h3,h4,h5,.color1') : null;
      if(tit){
        t=textOf(tit);
        if(!isBadName(t)) return t;
      }
      var im2=card.querySelector ? card.querySelector('img[alt]') : null;
      if(im2){
        t=clean(im2.getAttribute('alt'));
        if(!isBadName(t)) return t;
      }
    }
    t=clean(a.getAttribute('data-name'));
    if(!isBadName(t)) return t;
    t=clean(textOf(a)).split('\n')[0];
    if(!isBadName(t)) return t;
    return '';
  }
  var best={}, order=[], links=[];
  function addCourse(name, h){
    if(!h || !isCourseUrl(h)) return;
    var key=(param(h,['courseid','courseId'])+'|'+param(h,['clazzid','clazzId'])).toLowerCase();
    if(!key || key==='|') return;
    var sc=urlScore(h);
    if(!name || name.length<2 || name.length>50) name='';
    if(links.length<24) links.push((name||'-').slice(0,24)+' | '+h.slice(0,120));
    var cur=best[key];
    if(!cur){
      best[key]={key:key,name:name,url:h,score:sc};
      order.push(key);
    }else{
      if(sc>cur.score){ cur.url=h; cur.score=sc; }
      if(!cur.name && name) cur.name=name;
    }
  }
  for(var ri=0; ri<roots.length; ri++){
    var as;
    try{as=roots[ri].querySelectorAll('a[href]');}catch(e){continue;}
    for(var i=0;i<as.length;i++){
      var a=as[i];
      var h=abs(a.getAttribute('href'));
      if(!h || !isCourseUrl(h)) continue;
      addCourse(nameOf(a), h);
    }
  }
  // 卡片不是 <a> 而是 div + onclick 的版本
  for(var rj=0; rj<roots.length; rj++){
    var cs;
    try{cs=roots[rj].querySelectorAll('[onclick],[data-url],[data-href]');}catch(e){continue;}
    for(var j=0;j<cs.length;j++){
      var el=cs[j];
      var attr=(el.getAttribute('onclick')||'')+' '+(el.getAttribute('data-url')||'')+' '+(el.getAttribute('data-href')||'');
      if(!attr || attr.replace(/\s/g,'').length<4) continue;
      var m=/(https?:\/\/[^'")\s]+)/i.exec(attr);
      if(!m) m=/(?:location\.href|window\.open|openWin|openUrl)\s*[=(]\s*['"]([^'"]+)['"]/i.exec(attr);
      if(!m) continue;
      var ch=abs(m[1]);
      if(!ch || !isCourseUrl(ch)) continue;
      var nm='';
      var img=el.querySelector ? el.querySelector('img[alt]') : null;
      if(img) nm=clean(img.getAttribute('alt'));
      if(isBadName(nm)){
        var tit2=el.querySelector ? el.querySelector('.course-name,.courseName,.course_name,.course-title,.courseTitle,.title,.tit,h3,h4,h5,.color1') : null;
        if(tit2) nm=textOf(tit2);
      }
      if(isBadName(nm)) nm=clean(textOf(el)).split('\n')[0];
      addCourse(nm, ch);
    }
  }

  var courses=[];
  for(var k=0;k<order.length;k++){
    var c=best[order[k]];
    courses.push({key:c.key, name:c.name, url:c.url});
  }
  var bodyText='';
  try{bodyText=clean(document.body?document.body.innerText:'');}catch(e){}
  return JSON.stringify({
    courses:courses,
    frames:frameUrls.slice(0,8),
    diag:{ver:2,found:courses.length,docs:roots.length,frames:frameUrls.length,url:location.href,title:document.title||'',pageLen:bodyText.length},
    hrefs:links,
    pageText:bodyText.slice(0,600)
  });
})()
"""

        /**
         * 课程外壳页点左侧「作业」导航（排除作业行里的蓝色「作业」角标）。
         */
        private const val CLICK_WORK_TAB_JS = """
(function(){
  // 在课程外壳页（左侧栏同时有 章节 / 讨论 / 考试 / 资料）里点「作业」导航；
  // 作业列表行里的蓝色「作业」角标会被排除（它附近有 已完成/未完成 字样）。
  function clean(s){return (s==null?'':String(s)).replace(/\s+/g,' ').trim();}
  var cands;
  try{cands=document.querySelectorAll('a,li,dd,span,div,p,button');}catch(e){cands=[];}
  var lim=Math.min(cands.length, 4000);
  for(var i=0;i<lim;i++){
    var el=cands[i];
    var t=clean(el.innerText||el.textContent);
    if(t!=='作业') continue;
      var ctx='', up=el;
      for(var d=0; d<4 && up; d++){
        up=up.parentElement;
        if(up && (up.tagName||'').toLowerCase()!=='body') ctx+=' '+clean(up.innerText||'');
        if(ctx.length>400) break;
      }
      if(/已完成|未完成|未交|待批阅|已批阅/.test(ctx)) continue;
    if(ctx.indexOf('章节')<0) continue;
    if(!/讨论|考试|资料|任务/.test(ctx)) continue;
    var target=el, hit=null;
    for(var k=0;k<3 && target;k++){
      var tag=(target.tagName||'').toLowerCase();
      if(tag==='a' || tag==='button' || tag==='li' || target.getAttribute('onclick')){ hit=target; break; }
      target=target.parentElement;
    }
    if(!hit) hit=el;
    try{ hit.click(); return 'clicked:'+(hit.tagName||'')+':'+t; }catch(e){ return 'error:'+e; }
  }
  return 'notfound';
})()
"""

        /**
         * 成绩抓取脚本。正方成绩页每一行是一个 `<tr>`，每格带
         * `aria-describedby="tabGrid_<字段>"`，字段就是接口名：
         *   xnmmc / xqmmc / kch / kcmc / kcxzmc / xf / cj / jd / jsxm / cjbz / ksxz / xfjd
         * 这里只按该属性把每格「字段名 → 值」搬回来，认字段、算绩点全在 Kotlin 侧。
         *
         * 取值顺序：title 属性（正方把完整值放在 title）→ 自走文本（innerText 对隐藏列为
         * 空，不能只靠它）。空测量行、iframe 里的表都递归扫，选「有效行最多」的一张。
         */
        private const val GRADE_EXTRACT_JS = """
(function(){
  function clean(s){return (s==null?'':String(s)).replace(/\u00a0/g,' ').replace(/\s+/g,' ').trim();}
  function txt(el){
    if(!el) return '';
    var t=clean(el.getAttribute&&el.getAttribute('title'));
    if(t) return t;
    t=clean(el.getAttribute&&el.getAttribute('data-value'));
    if(t) return t;
    t=clean(el.value);
    if(t) return t;
    t=clean(el.innerText);
    if(t) return t;
    var buf=[];
    (function walk(n){
      if(!n) return;
      if(n.nodeType===3){buf.push(n.nodeValue);return;}
      if(n.nodeType!==1) return;
      var tag=(n.tagName||'').toLowerCase();
      if(tag==='script'||tag==='style') return;
      if(tag==='br'||tag==='p'||tag==='div') buf.push(' ');
      for(var c=n.firstChild;c;c=c.nextSibling) walk(c);
    })(el);
    return clean(buf.join(''));
  }
  function keyOf(td){
    var a=td.getAttribute&&td.getAttribute('aria-describedby');
    if(!a) return '';
    return clean(a).replace(/^tabGrid_/,'').replace(/^jqgh_/,'');
  }
  // 收一层 iframe / frame 内的表（正方成绩表偶尔嵌在框架里）
  var tables=[].slice.call(document.querySelectorAll('table'));
  var frames=document.querySelectorAll('iframe,frame');
  for(var f=0;f<frames.length;f++){
    try{
      var d=frames[f].contentDocument||(frames[f].contentWindow&&frames[f].contentWindow.document);
      if(!d) continue;
      var it=d.querySelectorAll('table');
      for(var k=0;k<it.length;k++) tables.push(it[k]);
    }catch(e){}
  }
  var best=null;
  var list=[];
  for(var ti=0;ti<tables.length;ti++){
    var tb=tables[ti];
    var trs=tb.querySelectorAll('tr');
    var rows=[];
    for(var r=0;r<trs.length;r++){
      var tr=trs[r];
      var cls=tr.className||'';
      if(cls.indexOf('jqgfirstrow')>=0) continue; // jqGrid 的 0 高测量行
      var tds=tr.querySelectorAll('td,th');
      if(tds.length<3) continue;
      var o={}, filled=0;
      for(var c=0;c<tds.length;c++){
        var td=tds[c];
        var key=keyOf(td);
        if(!key) continue;
        var v=txt(td);
        if(o[key]!=null) continue; // 重复列保留首个
        o[key]=v;
        if(v) filled++;
      }
      if(filled>=2) rows.push(o);
    }
    var score=rows.length*10+(rows.length?Math.min(rows[0]&&Object.keys(rows[0]).length,20):0);
    if(rows.length) list.push({index:ti,rows:rows,score:score});
  }
  list.sort(function(a,b){return b.score-a.score;});
  best=list[0]||null;
  var diag={tables:String(tables.length),picked:String(best?best.index:-1),candidates:String(list.length),url:location.href};
  if(best) diag.sampleKeys=Object.keys(best.rows[0]||{}).slice(0,16).join(',');
  if(!best) return JSON.stringify({rows:[],diag:diag,error:'no-table-with-rows'});
  return JSON.stringify({rows:best.rows,diag:diag});
})()
"""

        /**
         * 抓不到内容时最多再抓几次。
         *
         * 正方点「查询」后是**先出表格骨架、再异步填内容**，VPN 慢的时候能拖十几秒；
         * 抓早了看到的就是「9 列 × 14 行、0 个有字格子」。按 700 ms 递增退避，
         * 5 次合计约 10.5 秒，足够覆盖常见的慢查询。
         */
        private const val MAX_ATTEMPTS = 5

        /** 整页一个字都读不到时更耐心些（页面可能还在查、还在渲染），最多再等 8 次 */
        private const val MAX_ATTEMPTS_EMPTY = 8

        /**
         * 注入脚本：把页面里每张表按 rowspan / colspan 展开成网格，挑信息量最大的一张返回。
         * 只做「取格子」这一件事，任何解析规则都不在这里，改规则不用重装。
         *
         * 两个关键点（都是踩过的坑）：
         * 1. 取文本不能用 `innerText` —— 它遵循 CSS，查询前课表是 `display:none` 的，
         *    `innerText` 直接返回空串，整张表看起来「有骨架没内容」。这里改成自己走 DOM，
         *    遇到 `<br>` 和块级元素插换行，隐藏的表也能取到字。
         * 2. 空壳表不参与评选（`filled < 5` 直接跳过）—— 否则一张 12 列 × 3 行、
         *    0 个字的布局表会把真正有课的课表挤下去。
         */
        private const val EXTRACT_JS = """
(function(){
  try {
    /* 不受 CSS 影响的取文本：<br> 与块级元素当换行，空行丢掉 */
    function tidyLines(s) {
      return s.replace(/\u00a0/g, ' ').replace(/\r/g, '\n')
        .split('\n')
        .map(function (l) { return l.replace(/[ \t]+/g, ' ').trim(); })
        .filter(function (l) { return l.length > 0; })
        .join('\n');
    }

    /* 元素是否真的被排版出来（display:none 的子树 getClientRects 为空） */
    function rendered(el) {
      try { return el.getClientRects().length > 0; } catch (e) { return false; }
    }

    /* 这个元素的 computed display 是不是会独占一行 */
    function blockLike(el) {
      try {
        var d = window.getComputedStyle ? window.getComputedStyle(el).display : '';
        return d === 'block' || d === 'flex' || d === 'grid' || d === 'flow-root' ||
               d === 'list-item' || d === 'table' || d === 'table-row' ||
               d === 'table-row-group' || d === 'table-caption';
      } catch (e) {
        return false;
      }
    }

    function walkText(el) {
      var out = [];
      (function walk(n) {
        for (var c = n.firstChild; c; c = c.nextSibling) {
          if (c.nodeType === 3) {
            out.push(c.nodeValue);
          } else if (c.nodeType === 1) {
            var tag = c.tagName ? c.tagName.toLowerCase() : '';
            if (tag === 'br') { out.push('\n'); continue; }
            if (tag === 'script' || tag === 'style' || tag === 'noscript') continue;
            walk(c);
            if (tag === 'div' || tag === 'p' || tag === 'tr' || tag === 'td' || tag === 'li' ||
                tag === 'h1' || tag === 'h2' || tag === 'h3' || tag === 'table' || tag === 'ul' ||
                blockLike(c)) {
              out.push('\n');
            }
          }
        }
      })(el);
      return out.join('');
    }

    /*
     * 取格子文本。三条路都走一遍，取「换行最多、其次最长」的那份：
     *   a) innerText —— 排版过的元素按真实排版断行，`(1-2节)1-16周` 会和课名分开；
     *   b) walkText  —— 自己走 DOM，`<br>` / 块级元素都当换行，display:none 子树里也能取到；
     *   c) textContent —— 兜底，一定有字但可能整格糊成一行（Kotlin 侧 expandInline() 会再拆）。
     *
     * 为什么要三条都走：不同教务系统（甚至同一系统的不同版本）对同一个格子的 DOM 写法差别很大，
     * 只依赖 innerText 会在「隐藏 / 未排版 / WebView 兼容」的情况下拿到空串或一行糊字。
     */
    function lineCount(s) {
      if (!s) return 0;
      var n = 0, arr = s.split('\n');
      for (var i = 0; i < arr.length; i++) { if (arr[i].replace(/\s/g, '').length > 0) n++; }
      return n;
    }

    /*
     * 有些系统把课表格子做成表单控件（可编辑课表）或压根用 CSS 伪元素画字，
     * 这类格子的 textContent 是空的，但页面上明明看得见。下面两条兜底专门捞它们。
     */
    function fieldText(el) {
      var out = '';
      try {
        var tags = ['input', 'textarea', 'select'];
        for (var t = 0; t < tags.length; t++) {
          var n = el.getElementsByTagName ? el.getElementsByTagName(tags[t]) : [];
          for (var i = 0; i < n.length && i < 12; i++) {
            var v = n[i].value || n[i].getAttribute('value') || '';
            if (v) out += v + '\n';
          }
        }
        var imgs = el.getElementsByTagName ? el.getElementsByTagName('img') : [];
        for (var k = 0; k < imgs.length && k < 8; k++) {
          var alt = imgs[k].getAttribute('alt');
          if (alt) out += alt + '\n';
        }
      } catch (e) {}
      return out;
    }

    /* 伪元素里的文字（::before / ::after 的 content）不属于 DOM 文本，只能问 computed style */
    function pseudoText(el) {
      var out = '';
      try {
        if (!window.getComputedStyle) return '';
        var tree = [el];
        var kids = el.getElementsByTagName ? el.getElementsByTagName('*') : [];
        for (var i = 0; i < kids.length && tree.length < 6; i++) tree.push(kids[i]);
        var tags = ['::before', '::after'];
        for (var j = 0; j < tree.length; j++) {
          for (var t = 0; t < tags.length; t++) {
            var cs = window.getComputedStyle(tree[j], tags[t]);
            if (!cs) continue;
            var c = cs.content || '';
            if (!c || c === 'none' || c === 'normal') continue;
            c = c.replace(/^["']|["']$/g, '').trim();
            if (c) out += c + '\n';
          }
        }
      } catch (e) {}
      return out;
    }

    /* HTML 实体解码：`&nbsp;` / `&#160;` 这类不处理会污染课程名 */
    function decodeEntities(str) {
      return String(str)
        .replace(/&nbsp;/gi, ' ')
        .replace(/&lt;/gi, '<')
        .replace(/&gt;/gi, '>')
        .replace(/&quot;/gi, '"')
        .replace(/&#0*39;/gi, "'")
        .replace(/&apos;/gi, "'")
        .replace(/&middot;/gi, '.')
        .replace(/&mdash;/gi, '-')
        .replace(/&amp;/gi, '&')
        .replace(/&#(\d{1,6});/g, function (m, n) {
          var code = parseInt(n, 10);
          return isNaN(code) ? m : String.fromCharCode(code);
        })
        .replace(/&#x([0-9a-fA-F]{1,5});/g, function (m, n) {
          var code = parseInt(n, 16);
          return isNaN(code) ? m : String.fromCharCode(code);
        });
    }

    /*
     * 纯字符串取文本：innerHTML 去标签。
     *
     * 这一条完全不碰 DOM 文本节点，只做字符串处理 —— 只要格子里有字，
     * `innerHTML` 里就一定有（它是序列化结果，不受 shim / 渲染状态 / `textContent` 实现差异影响）。
     * 前面三条路都读不到字时用它救场，例如：
     *   - 页面脚本重写了 `innerText` / `textContent`（老 IE 兼容 shim 常见）；
     *   - 单元格里套了 `<span style="display:none">` 之类的怪结构；
     *   - WebView 与 Chrome 对隐藏子树处理不一致。
     */
    function stripTags(html) {
      if (!html) return '';
      var s = String(html);
      s = s.replace(/<script[\s\S]*?<\/script>/gi, ' ')
        .replace(/<style[\s\S]*?<\/style>/gi, ' ')
        .replace(/<br\s*\/?>/gi, '\n')
        .replace(/<\/(div|p|li|tr|td|th|table|h[1-6]|section|article)>/gi, '\n')
        .replace(/<[^>]*>/g, '');
      return decodeEntities(s);
    }

    function htmlText(el) {
      var h = '';
      try { h = el.innerHTML || ''; } catch (e) { return ''; }
      return stripTags(h);
    }

    function rawText(el) {
      var a = '', b = '', c = '';
      if (rendered(el)) {
        try { a = el.innerText || ''; } catch (e) { a = ''; }
      }
      try { b = walkText(el); } catch (e) { b = ''; }
      try { c = el.textContent || ''; } catch (e) { c = ''; }

      var best = a;
      if (lineCount(b) > lineCount(best) ||
          (lineCount(b) === lineCount(best) && b.length > best.length)) {
        best = b;
      }
      if (best.replace(/\s/g, '').length === 0) best = c;
      /* 有的系统把课表内容放在 title / aria-label 上、用 CSS 伪元素画出来，DOM 里一个字都没有 */
      if (best.replace(/\s/g, '').length === 0 && el.getAttribute) {
        best = el.getAttribute('title') || el.getAttribute('aria-label') || best;
      }
      /* 最后三条兜底：表单控件的 value、伪元素画的字、innerHTML 去标签 */
      if (best.replace(/\s/g, '').length === 0) best = fieldText(el) || best;
      if (best.replace(/\s/g, '').length === 0) best = pseudoText(el) || best;
      if (best.replace(/\s/g, '').length === 0) best = htmlText(el) || best;
      return tidyLines(best);
    }

    /* 一张表按 rowspan / colspan 展开成网格 */
    function gridOf(table) {
      var rows = table.rows, cells = [], maxCol = 0, occupied = {}, filled = 0;
      for (var r = 0; r < rows.length; r++) {
        var rowCells = rows[r].cells, c = 0;
        for (var i = 0; i < rowCells.length; i++) {
          while (occupied[r + '-' + c]) c++;
          var cell = rowCells[i];
          var rs = cell.rowSpan || 1, cs = cell.colSpan || 1;
          var txt = rawText(cell);
          if (txt.length > 0) filled++;
          cells.push({ r: r, c: c, rs: rs, cs: cs, t: txt });
          for (var dr = 0; dr < rs; dr++) {
            for (var dc = 0; dc < cs; dc++) { occupied[(r + dr) + '-' + (c + dc)] = 1; }
          }
          c += cs;
          if (c > maxCol) maxCol = c;
        }
      }
      return { rows: rows.length, cols: maxCol, cells: cells, filled: filled };
    }

    /*
     * 字符串重建：完全不碰 DOM 文本 API，只从 innerHTML 切 <tr>/<td>。
     *
     * v6 诊断里出现过自相矛盾的一组数：42 个 td 的 textContent 有字，
     * 但 gridOf 逐格取到的 filled 是 0。textContent / innerText / walkText
     * 任何一条路都不该出现这种结果 —— 与其继续猜哪条路坏了，不如换一条
     * 完全独立的路：innerHTML 是序列化出来的字符串，格子里有字它里面就一定有。
     * 直接正则切出行、格子、rowspan/colspan，用 stripTags 取纯文本。
     */
    function htmlGrid(table) {
      var html = '';
      try { html = table.innerHTML || ''; } catch (e) { return null; }
      if (!html || html.length < 40) return null;
      var rowRe = /<tr\b[^>]*>([\s\S]*?)<\/tr>/gi;
      var cellRe = /<t[dh]\b([^>]*)>([\s\S]*?)<\/t[dh]>/gi;
      var cells = [], maxCol = 0, occupied = {}, filled = 0, rm, r = 0;
      while ((rm = rowRe.exec(html)) !== null) {
        var rowHtml = rm[1];
        var cm, c = 0;
        cellRe.lastIndex = 0;
        while ((cm = cellRe.exec(rowHtml)) !== null) {
          while (occupied[r + '-' + c]) c++;
          var attrs = cm[1] || '';
          var body = cm[2] || '';
          var rs = parseInt((attrs.match(/rowspan\s*=\s*['"]?(\d+)/i) || [])[1], 10) || 1;
          var cs = parseInt((attrs.match(/colspan\s*=\s*['"]?(\d+)/i) || [])[1], 10) || 1;
          var txt = tidyLines(stripTags(body));
          if (txt.replace(/\s/g, '').length > 0) filled++;
          cells.push({ r: r, c: c, rs: rs, cs: cs, t: txt });
          for (var dr = 0; dr < rs; dr++) {
            for (var dc = 0; dc < cs; dc++) occupied[(r + dr) + '-' + (c + dc)] = 1;
          }
          c += cs;
          if (c > maxCol) maxCol = c;
        }
        r++;
        if (r > 80) break;
      }
      if (r === 0 || filled === 0) return null;
      return { rows: r, cols: maxCol, cells: cells, filled: filled, via: 'html' };
    }

    /*
     * 几何重建：DOM 归属靠不住时的最后一招。
     *
     * 有些课表把课程文字画在**绝对定位的 div 覆盖层**里（正方就是这种排版习惯），
     * 表格自己的 `<td>` 是空的 —— 于是 `table.textContent` 有字、
     * 但每个 td 的 textContent / innerHTML 都是空，任何「逐格取文本」的路子都读不到。
     *
     * 这里改成只认坐标：拿表格的行/列边界，把落在表格区域内的**所有文本节点**
     * 按中心点归位。文字在 td 里、在覆盖层里、在 <caption> 里都一样处理。
     */
    function geomGrid(table) {
      var doc = table.ownerDocument || document;
      var tb = null;
      try { tb = table.getBoundingClientRect(); } catch (e) { return null; }
      if (!tb || tb.width < 60 || tb.height < 40) return null;
      var body = doc.body;
      if (!body) return null;

      /* 行边界：表格自己的行矩形 */
      var rowBands = [];
      try {
        var trs = table.rows;
        for (var r = 0; r < trs.length; r++) {
          var rr = trs[r].getBoundingClientRect();
          if (!rr || rr.height < 2) continue;
          rowBands.push({ r: r, top: rr.top, bottom: rr.bottom });
        }
      } catch (e) { return null; }
      if (rowBands.length < 3) return null;

      /* 列边界：所有单元格的 left 聚类（rowspan 不影响，取并集即可） */
      var lefts = [];
      try {
        for (var i = 0; i < table.rows.length; i++) {
          var cs = table.rows[i].cells;
          for (var j = 0; j < cs.length; j++) {
            var cr = cs[j].getBoundingClientRect();
            if (!cr || cr.width < 2) continue;
            var l = Math.round(cr.left), dup = false;
            for (var k = 0; k < lefts.length; k++) {
              if (Math.abs(lefts[k] - l) <= 3) { dup = true; break; }
            }
            if (!dup) lefts.push(l);
          }
        }
      } catch (e) { return null; }
      lefts.sort(function (a, b) { return a - b; });
      if (lefts.length < 3) return null;

      /*
       * 用「容器」定位，而不是用文本节点本身：
       * 一门课的三行（课名 / 周次 / 地点）是三个独立文本节点，各自中心点会落到不同行、不同列。
       * 往上找第一个「够高（≥28px，能装下两行）、又够窄（不超过表格 60% 宽）」的祖先，
       * 用它的矩形定位 —— 同一门课的三行必然归到同一格。
       */
      function anchorRect(node) {
        var el = node.parentNode, guard = 0;
        while (el && el.nodeType === 1 && guard++ < 8) {
          var r = null;
          try { r = el.getBoundingClientRect(); } catch (e) { r = null; }
          if (r && r.width > 8 && r.height > 8) {
            if (r.height >= 28 && r.width <= tb.width * 0.6) return r;
            if (r.width > tb.width * 0.6 || r.height > tb.height * 0.6) break;
          }
          el = el.parentNode;
        }
        return null;
      }

      var texts = {}, count = 0;
      try {
        var walker = doc.createTreeWalker(body, NodeFilter.SHOW_TEXT, null, false);
        var range = doc.createRange();
        var node = walker.nextNode();
        var guard = 0;
        while (node && guard++ < 20000) {
          var val = node.nodeValue || '';
          if (val.replace(/\s/g, '').length > 0) {
            var rect = null;
            try { range.selectNodeContents(node); rect = range.getBoundingClientRect(); } catch (e) { rect = null; }
            var ar = anchorRect(node);
            if (ar) rect = ar;
            if (rect && rect.width > 0 && rect.height > 0) {
              var cx = rect.left + rect.width / 2;
              /* 纵向取容器靠上 30%（最多 20px）：跨两行的格子也不会滑到下一行去 */
              var cy = rect.top + Math.min(rect.height * 0.3, 20);
              if (cx >= tb.left - 2 && cx <= tb.right + 2 && cy >= tb.top - 2 && cy <= tb.bottom + 2) {
                /* 归属用「重叠最多」而不是「中心点落在哪」：覆盖层常常比格子宽几个像素，
                   按中心点会把差 1px 的格子判到隔壁列去 */
                var ri = -1, ci = -1, a, b2, ov, bestOv;
                bestOv = 0;
                for (a = 0; a < rowBands.length; a++) {
                  ov = Math.min(rect.bottom, rowBands[a].bottom) - Math.max(rect.top, rowBands[a].top);
                  if (ov > bestOv) { bestOv = ov; ri = rowBands[a].r; }
                }
                bestOv = 0;
                for (b2 = 0; b2 < lefts.length; b2++) {
                  var right = (b2 + 1 < lefts.length) ? lefts[b2 + 1] : (tb.right + 2);
                  ov = Math.min(rect.right, right) - Math.max(rect.left, lefts[b2]);
                  if (ov > bestOv) { bestOv = ov; ci = b2; }
                }
                if (ri >= 0 && ci >= 0) {
                  var key = ri + '-' + ci;
                  if (!texts[key]) texts[key] = { parts: [], w: 0, h: 0 };
                  texts[key].parts.push(val);
                  if (rect.width > texts[key].w) texts[key].w = rect.width;
                  if (rect.height > texts[key].h) texts[key].h = rect.height;
                  count++;
                }
              }
            }
          }
          node = walker.nextNode();
        }
      } catch (e) { return null; }
      if (count === 0) return null;

      /*
       * 合并格靠高度/宽度反推：一门课跨两节，覆盖层容器就有两行高。
       * `span` 在 Kotlin 侧是从 rowSpan 来的，这里不还原的话 1-2 节的课会被当成只有 1 节。
       */
      var rowH = tb.height / Math.max(1, table.rows.length);
      var colW = tb.width / Math.max(1, lefts.length);
      var cells = [], filled = 0, maxCol = 0;
      for (var key2 in texts) {
        if (!texts.hasOwnProperty(key2)) continue;
        var parts = key2.split('-');
        var rr2 = parseInt(parts[0], 10), cc2 = parseInt(parts[1], 10);
        var tinfo = texts[key2];
        var txt = tidyLines(tinfo.parts.join('\n'));
        if (!txt) continue;
        var rs = rowH > 4 ? Math.max(1, Math.round(tinfo.h / rowH)) : 1;
        var cs = colW > 4 ? Math.max(1, Math.round(tinfo.w / colW)) : 1;
        rs = Math.min(rs, Math.max(1, table.rows.length - rr2));
        cs = Math.min(cs, Math.max(1, lefts.length - cc2));
        cells.push({ r: rr2, c: cc2, rs: rs, cs: cs, t: txt });
        filled++;
        if (cc2 + cs > maxCol) maxCol = cc2 + cs;
      }
      if (filled === 0) return null;
      return { rows: table.rows.length, cols: maxCol, cells: cells, filled: filled, via: 'geom' };
    }

    /* 一格文本里有没有「课」的味道：周次 / 教学楼 / 教室 / 实验楼 */
    function courseHint(g) {
      var n = 0;
      for (var i = 0; i < g.cells.length; i++) {
        var t = g.cells[i].t || '';
        if (/周|楼|室|馆|场|机房|实验|校区|主讲|老师/.test(t)) n++;
      }
      return n;
    }

    /**
     * 一张表里「同一行最多有几个星期X表头」。
     *
     * 这一条是筛周课表最硬的判据：正方除了 7 列周课表，还会渲染一份 4 列的纵排版本
     * （星期一占 4 行、每行一节课），两者文字量差不多，只靠字数打分会把纵排版选走。
     * 周课表的星期一定在同一行，纵排版一定在同一个列，所以「同一行 ≥5 个」一刀切干净。
     */
    /* 一个格子文本 → 星期几（0 = 不是星期表头）。兼容 星期X / 周X / 礼拜X / 单字 / 数字 / 带括号与上午下午后缀 */
    var CN_DAY = { '一':1, '二':2, '三':3, '四':4, '五':5, '六':6, '日':7, '天':7 };
    function dayToken(s) {
      if (!s) return 0;
      var t = String(s).replace(/\s|\u00a0/g, '')
        .replace(/[（）()【】\[\]：:·.、]/g, '')
        .replace(/上午|下午|中午|晚上|第?[一二三四五六七八九十\d]+节/g, '');
      var m = /^(?:星期|周|礼拜)?([一二三四五六日天1-7])$/.exec(t);
      if (!m) return 0;
      var x = m[1];
      return /[1-7]/.test(x) ? parseInt(x, 10) : (CN_DAY[x] || 0);
    }

    function dayRowMax(g) {
      var byRow = {}, best = 0;
      for (var i = 0; i < g.cells.length; i++) {
        var c = g.cells[i];
        if (!c.t) continue;
        if (dayToken(c.t) > 0) {
          byRow[c.r] = (byRow[c.r] || 0) + 1;
          if (byRow[c.r] > best) best = byRow[c.r];
        }
      }
      return best;
    }

    /*
     * 不少教务系统把正文塞在 iframe / frameset 里，甚至套两层（VPN 门户 → 教务系统 → 查询页）。
     * 递归收集同源文档，最多三层；跨域会抛异常，直接跳过。
     * 顺带把 open shadow root 里的表也捞一遍 —— 新版组件化页面会把课表包进自定义元素，
     * `document.getElementsByTagName('table')` 穿不进去。
     */
    var docs = [];
    var tables = [];

    function pushTables(root) {
      try {
        var l = root.getElementsByTagName ? root.getElementsByTagName('table') : [];
        for (var i = 0; i < l.length; i++) tables.push(l[i]);
      } catch (e) {}
    }

    function pushShadowTables(host, depth) {
      if (!host || depth > 2) return;
      var sr = null;
      try { sr = host.shadowRoot; } catch (e) { sr = null; }
      if (!sr) return;
      pushTables(sr);
      var all = [];
      try { all = sr.querySelectorAll ? sr.querySelectorAll('*') : []; } catch (e) { all = []; }
      for (var i = 0; i < all.length && i < 300; i++) pushShadowTables(all[i], depth + 1);
    }

    (function collect(d, depth) {
      if (!d || depth > 3) return;
      for (var i = 0; i < docs.length; i++) { if (docs[i] === d) return; }
      docs.push(d);
      pushTables(d);
      /* 文档内所有元素的 open shadow root */
      var all = [];
      try { all = d.querySelectorAll ? d.querySelectorAll('*') : []; } catch (e) { all = []; }
      for (var s = 0; s < all.length && s < 600; s++) pushShadowTables(all[s], 0);

      var kids = [], k;
      try {
        var f1 = d.getElementsByTagName('iframe');
        for (k = 0; k < f1.length; k++) kids.push(f1[k]);
      } catch (e) {}
      try {
        var f2 = d.getElementsByTagName('frame');
        for (k = 0; k < f2.length; k++) kids.push(f2[k]);
      } catch (e) {}
      for (k = 0; k < kids.length; k++) {
        var sub = null;
        try {
          sub = kids[k].contentDocument;
          if (!sub && kids[k].contentWindow) sub = kids[k].contentWindow.document;
        } catch (e) { sub = null; }
        if (sub) collect(sub, depth + 1);
      }
    })(document, 0);

    /*
     * 正方 URP「学生个人课表」的专用提取器。
     *
     * 这套课表不是横排周课表，而是**每个星期一个 <tbody id="xq_N">**：
     *   - xq_N 的 N 就是星期几（xq_1=星期一 … xq_7=星期日）；
     *   - 第一个 tr 里 td#xq_rowspan_N 的 .week 是「星期一」；
     *   - 后续每个 tr：td#jc_N-起-止 的 .festival 是节次「5-6」，第二个 td 的
     *     div.timetable_con 里 .title 是课名、<p> 里是「周数/校区/上课地点/教师」。
     *
     * 常规 grid 路径对这套结构永远选不中（星期竖排，dayRow 恒为 1，过不了 ≥5 门槛），
     * 所以单独按 DOM 语义抽。这里直接产出结构化 rows，附 layout 标记，Kotlin 侧走专用分支。
     */
    /*
     * 遍历所有 table 的 innerHTML，用全局正则直接抓「xq_N tbody」块。
     * 诊断已证伪 rawText / textContent / getElementsByTagName 在这套结构上的可靠性，
     * 所以这里只信 innerHTML 字符串：诊断原文里 `<tbody id="xq_1" style="">` 明明白白。
     */
    function urpExtract(tables) {
      var rows = [], seen = 0, dbg = [];
      for (var i = 0; i < tables.length; i++) {
        var html = '';
        try { html = tables[i].innerHTML || ''; } catch (e) { html = ''; }
        if (!html || html.length < 100) continue;
        // 这张表里有没有 xq_N 的 tbody 块？
        if (html.indexOf('xq_') < 0) continue;
        // 全局抓所有 <tbody ...>...</tbody>，逐个找 id="xq_N"
        var tbRe = /<tbody\b([^>]*)>([\s\S]*?)<\/tbody>/gi;
        var tbm;
        while ((tbm = tbRe.exec(html)) !== null) {
          var attrs = tbm[1];
          var dm = /\bid\s*=\s*["']xq_([1-7])["']/i.exec(attrs);
          if (!dm) continue;
          var day = parseInt(dm[1], 10);
          if (day < 1 || day > 7) continue;
          seen++;
          var body = tbm[2];
          var got = 0;
          // 这个 tbody 里的所有 <tr>…</tr>
          var trRe = /<tr\b[^>]*>([\s\S]*?)<\/tr>/gi;
          var active = null, trm;
          while ((trm = trRe.exec(body)) !== null) {
            var rowHtml = trm[1];
            // 节次 td：id="jc_...-起-止"
            var jcRe = /<td\b[^>]*\bid\s*=\s*["']jc_\d+-(\d+)-(\d+)["']/i;
            var jm = jcRe.exec(rowHtml);
            if (jm) {
              var s1 = parseInt(jm[1], 10), e1 = parseInt(jm[2], 10);
              if (s1 >= 1 && s1 <= 12 && e1 >= s1) active = { s: s1, e: e1 };
            }
            // 课程 td：含 timetable_con 的那个 td，取它的纯文本
            var conRe = /<td\b[^>]*>([\s\S]*?)<\/td>/gi;
            var cm, con = null;
            while ((cm = conRe.exec(rowHtml)) !== null) {
              if (/timetable_con/.test(cm[1])) { con = cm[1]; break; }
            }
            if (con === null) continue;
            if (!active) continue;
            var text = stripTags(con);
            if (!text || text.replace(/\s/g, '').length === 0) continue;
            rows.push({ d: day, s: active.s, e: active.e, t: text });
            got++;
          }
          dbg.push('xq_' + day + '=' + got);
        }
      }
      if (seen === 0 || rows.length === 0) return { layout: 'urp_tbody', rows: rows, seen: seen, dbg: dbg, failed: true };
      return { layout: 'urp_tbody', rows: rows, seen: seen, dbg: dbg };
    }

    var best = null, bestScore = -1, bestIdx = -1, infos = [], geomTries = 0, htmlTries = 0;
    /* 原文最多、却一个字都没取到的那张表 —— 把它的 HTML 原文带回去，一次看清 DOM 结构 */
    var domHtml = '', domHtmlRaw = -1;
    /* 纵排版兜底：没有周课表时，退而求其次拿「星期占一列」的那张（Kotlin 侧能解析它） */
    var fallback = null, fallbackIdx = -1, fallbackFilled = 0;
    for (var i = 0; i < tables.length; i++) {
      var g = gridOf(tables[i]);
      var mark = (tables[i].id || '') + ' ' + (tables[i].className || '');
      var head = rawText(tables[i]).slice(0, 40).replace(/\n/g, ' / ');
      /* raw = textContent 里的非空白字数。有 raw 而 filled 为 0，说明是我们取文本的路子不对，不是页面没字 */
      var rawLen = 0;
      try { rawLen = (tables[i].textContent || '').replace(/\s/g, '').length; } catch (e) { rawLen = 0; }
      /* 记下「原文多、却取不到字」的那张：诊断时把它的 HTML 原文带回去看真实结构 */
      if (rawLen > domHtmlRaw && g.filled === 0) {
        domHtmlRaw = rawLen;
        try { domHtml = (tables[i].innerHTML || '').slice(0, 20000); } catch (e) { domHtml = ''; }
      }
      /*
       * 坐标重建的触发条件：表看起来是周课表（≥7 列、≥4 行、有原文），但逐格读到的字比几何算出来的少。
       * 正常页面两条路的字数基本一致，不会误换；「文字画在覆盖层里」的页面只有几何路能拿到课程。
       * 最多对 3 张表做（要遍历整页文本节点，不做无上限的浪费）。
       */
      /*
       * 只在「一节像课的都没有」时才启用坐标重建，避免正常页面被几何结果误替换
       * （几何路会把跨列标题算成另一格，字数反而多 1，用字数比较会误判）。
       */
      var hints = courseHint(g);
      /* v7：DOM 逐格一个字都取不到时，先走 innerHTML 字符串重建（不依赖任何 DOM 文本 API） */
      if (g.filled === 0 && rawLen > 0 && htmlTries < 4) {
        var gh = htmlGrid(tables[i]);
        if (gh && gh.filled > g.filled) { g = gh; htmlTries++; }
      }
      hints = courseHint(g);
      if (rawLen > 0 && g.cols >= 7 && g.rows >= 4 && hints < 3 && geomTries < 3) {
        var gg = geomGrid(tables[i]);
        if (gg && courseHint(gg) > hints) { g = gg; geomTries++; }
      }
      g.dayRow = dayRowMax(g);
      /*
       * 自证字段：只在「这格一个字都没取到」时才算，用来区分三种完全不同的病因：
       *   tds/withTd  —— DOM 里 <td> 不少、但 textContent 也空 → 字根本不在 td 里；
       *   htmlLen     —— innerHTML 有长度 → 字在字符串里，我们的取法不对；
       *   sample      —— 从 innerHTML 去标签捞到的第一段字，能直接看出它是课名还是脚本文本。
       */
      var tds = 0, withTd = 0, htmlLen = 0, sample = '';
      if (g.filled === 0) {
        try {
          var allTd = tables[i].getElementsByTagName('td');
          tds = allTd.length;
          for (var q = 0; q < allTd.length; q++) {
            var tc = '';
            try { tc = allTd[q].textContent || ''; } catch (e) { tc = ''; }
            if (tc.replace(/\s/g, '').length > 0) withTd++;
          }
        } catch (e) { tds = -1; }
        try { htmlLen = (tables[i].innerHTML || '').length; } catch (e) { htmlLen = -1; }
        try {
          var allTd2 = tables[i].getElementsByTagName('td');
          for (var q2 = 0; q2 < allTd2.length && !sample; q2++) {
            var t2 = htmlText(allTd2[q2]);
            if (t2.replace(/\s/g, '').length > 0) sample = t2.replace(/\n/g, ' ').slice(0, 40);
          }
        } catch (e) { sample = ''; }
      }
      infos.push({
        i: i, rows: g.rows, cols: g.cols, filled: g.filled, day: g.dayRow,
        raw: rawLen, head: head, tds: tds, withTd: withTd, html: htmlLen, sample: sample,
        via: g.via || 'dom'
      });

      if (g.filled >= 5 && g.dayRow >= 1 && g.filled > fallbackFilled) {
        fallback = g; fallbackIdx = i; fallbackFilled = g.filled;
      }

      /* 硬门槛：有字、够宽、同一行有 5 个以上「星期X」—— 空壳与纵排版都过不了 */
      if (g.filled < 5 || g.cols < 7 || g.rows < 4 || g.dayRow < 5) continue;

      var score = 0;
      for (var j = 0; j < g.cells.length; j++) {
        var t = g.cells[j].t;
        if (!t) continue;
        if (/星期|周[一二三四五六日天]/.test(t)) score += 3;
        if (t.length > 3) score += 1;
        if (/楼|室|馆/.test(t)) score += 1;
      }
      if (/课表|课程/.test(head)) score += 8;
      if (g.cols >= 8 && g.cols <= 10) score += 6;
      /* 正方类系统的表格自带 kbtable / kbgrid / kbcontent 这类命名，最可靠的信号 */
      if (/kbtable|kbgrid|kbcontent|kcmc|timetable|course-?table/i.test(mark)) score += 25;
      if (g.dayRow >= 7) score += 6;
      if (score > bestScore) { bestScore = score; best = g; bestIdx = i; }
    }

    var diag = { ver: 8, tables: tables.length, picked: bestIdx, docs: docs.length, list: infos };
    if (domHtml) diag.domHtml = domHtml;
    /*
     * 整页有多少字（不含空白、不含 script/style 源码）：判断「页面真的没内容」
     * 还是「我们没取到」的最后一根稻草。用 walkText 而不是 textContent，
     * 否则页面里内联的 JS 源码会被算成正文，数字虚高。
     */
    try {
      diag.pageText = walkText(document.body).replace(/\s/g, '').length;
    } catch (e) { diag.pageText = -1; }
    if (docs.length > 1) {
      /* 逐个文档报字数：课表在子文档里、还是压根没渲染，一眼能分出来 */
      diag.docText = [];
      for (var di = 0; di < docs.length; di++) {
        var n = -1;
        try { n = walkText(docs[di].body).replace(/\s/g, '').length; } catch (e) { n = -1; }
        diag.docText.push(n);
      }
    }
    if (!best && fallback) {
      best = fallback;
      bestIdx = fallbackIdx;
      diag.picked = bestIdx;
      diag.vertical = true;
    }
    /*
     * 正方 URP「每个星期一个 tbody」结构优先：xq_N 的 N 就是星期几，确定性最高。
     * 只要检测到这套结构且没选到横排周课表（best 的 dayRow < 5），就直接用 urp 结果，
     * 不给 fallback 的 grid 猜测抢在前面。
     */
    var urp = urpExtract(tables);
    /* urp 的中间状态写进 diag，失败也能看出卡在哪（seen 几个 tbody、每个抽了几门） */
    if (urp) {
      diag.urpSeen = urp.seen;
      diag.urpDbg = urp.dbg.join(' ');
      diag.urpFailed = !!urp.failed;
      if (urp.failed) urp = null;
    }
    var bestIsHorizontal = best && best.dayRow >= 5;
    if (urp && !bestIsHorizontal) {
      diag.urp = true;
      diag.urpRows = urp.rows.length;
      diag.picked = -1;
      return JSON.stringify({ rows: 0, cols: 0, cells: [], layout: 'urp_tbody', urpRows: urp.rows, diag: diag });
    }
    if (!best) {
      if (urp) {
        diag.urp = true;
        diag.urpRows = urp.rows.length;
        return JSON.stringify({ rows: 0, cols: 0, cells: [], layout: 'urp_tbody', urpRows: urp.rows, diag: diag });
      }
      return JSON.stringify({ rows: 0, cols: 0, cells: [], diag: diag });
    }
    best.diag = diag;
    return JSON.stringify(best);
  } catch (e) {
    return JSON.stringify({ rows: 0, cols: 0, cells: [], error: String(e) });
  }
})()
"""
    }
}

// 布局常量
private const val MP = -1
private const val WC = -2
