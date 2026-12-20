package com.example.applicationoneapp.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 内置 PDF 查看器（对应鸿蒙 pages/PdfViewer.ets）：
 * 用系统 [PdfRenderer] 直接渲染沙箱里的 PDF，不跳出应用；
 * 纵向连续滚动、懒渲染（只保留视口附近的页面位图），底栏页码切换与 50%–400% 缩放。
 *
 * 路由参数：[EXTRA_PATH]（沙箱文件路径）、[EXTRA_TITLE]（资料标题）、[EXTRA_FILE_NAME]。
 */
class PdfViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_FILE_NAME = "file_name"
    }

    private val dark get() = ThemePrefs.isDark(this)

    private lateinit var subtitleView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var pagesBox: LinearLayout
    private lateinit var loadingBox: LinearLayout
    private lateinit var failedBox: LinearLayout
    private lateinit var failedMsg: TextView
    private lateinit var bottomWrap: LinearLayout
    private lateinit var prevBtn: TextView
    private lateinit var nextBtn: TextView
    private lateinit var pageText: TextView
    private lateinit var zoomMinus: TextView
    private lateinit var zoomPlus: TextView
    private lateinit var zoomText: TextView

    private var filePath = ""
    private var remoteUrl = ""
    private var fileName = ""

    // 以下渲染相关字段只在单线程 executor 上读写
    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null

    private var pageCount = 0
    private var currentPage = 1
    private var zoom = 1f
    private var basePageWidth = 0
    private var defaultAspect = 1.414f // 高 / 宽，首张页面尺寸；其余页面渲染后按真实尺寸修正
    private var renderGen = 0
    private var loaded = false
    private var failed = false
    private var visibleScheduled = false

    private data class PageHolder(
        val box: FrameLayout,
        val image: ImageView,
        var aspect: Float,
        var rendered: Boolean = false,
        var rendering: Boolean = false,
        var bitmap: Bitmap? = null,
        var token: Int = 0,
    )

    private val holders = mutableListOf<PageHolder>()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        val title = intent.getStringExtra(EXTRA_TITLE)?.trim().orEmpty().ifEmpty { "PDF 预览" }
        fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty()
        filePath = intent.getStringExtra(EXTRA_PATH).orEmpty()
        remoteUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        buildUi(title)
        openPdf()
    }

    override fun onDestroy() {
        renderGen++
        main.removeCallbacksAndMessages(null)
        executor.execute { closePdfInternal() }
        executor.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------ 界面

    private fun buildUi(title: String) {
        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@PdfViewerActivity)) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MP, MP))

        column.addView(buildHeader(title), LinearLayout.LayoutParams(MP, WC))

        val contentBox = FrameLayout(this)
        column.addView(contentBox, LinearLayout.LayoutParams(MP, 0, 1f))

        scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            visibility = View.INVISIBLE
        }
        pagesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(sdpI(10f), sdpI(6f), sdpI(10f), sdpI(24f))
        }
        scrollView.addView(pagesBox, FrameLayout.LayoutParams(MP, WC))
        scrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            if (loaded && !failed) scheduleVisibleUpdate()
        }
        contentBox.addView(scrollView, FrameLayout.LayoutParams(MP, MP))

        loadingBox = buildLoadingBox()
        contentBox.addView(loadingBox, FrameLayout.LayoutParams(MP, MP))

        failedBox = buildFailedBox()
        failedBox.visibility = View.GONE
        contentBox.addView(failedBox, FrameLayout.LayoutParams(MP, MP))

        bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        bottomWrap.addView(View(this).apply {
            setBackgroundColor(Ui.color(this@PdfViewerActivity, R.color.line))
        }, LinearLayout.LayoutParams(MP, 1))
        bottomWrap.addView(buildBottomBar(), LinearLayout.LayoutParams(MP, sdpI(58f)))
        column.addView(bottomWrap, LinearLayout.LayoutParams(MP, WC))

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

    private fun buildHeader(title: String): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(10f))
        }
        bar.addView(TextView(this).apply {
            text = "←"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@PdfViewerActivity))
            background = Ui.rounded(
                this@PdfViewerActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@PdfViewerActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "返回"
            setOnClickListener { finish() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(12f), 0, 0, 0)
        }
        col.addView(TextView(this).apply {
            text = title
            textSize = 21f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@PdfViewerActivity))
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        subtitleView = TextView(this).apply {
            text = if (fileName.isNotEmpty()) fileName else "内置 PDF 查看器"
            textSize = 11.5f
            setTextColor(Pal.ink3(this@PdfViewerActivity))
            setPadding(0, sdpI(4f), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(subtitleView)
        bar.addView(col, LinearLayout.LayoutParams(0, WC, 1f))
        return bar
    }

    private fun buildLoadingBox(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(ProgressBar(this@PdfViewerActivity).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.ink3(this@PdfViewerActivity))
            }, LinearLayout.LayoutParams(sdpI(36f), sdpI(36f)))
            addView(TextView(this@PdfViewerActivity).apply {
                text = "正在打开 PDF…"
                textSize = 12.5f
                setTextColor(Pal.ink3(this@PdfViewerActivity))
                setPadding(0, sdpI(10f), 0, 0)
            })
        }

    private fun buildFailedBox(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Pal.bg(this@PdfViewerActivity))
        }
        box.addView(TextView(this).apply {
            text = "打不开这份 PDF"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@PdfViewerActivity))
        })
        failedMsg = TextView(this).apply {
            text = "文件无法读取"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink3(this@PdfViewerActivity))
            setLineSpacing(0f, 1.45f)
            setPadding(sdpI(28f), sdpI(8f), sdpI(28f), 0)
        }
        box.addView(failedMsg)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        row.addView(TextView(this).apply {
            text = "重试"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@PdfViewerActivity))
            background = Ui.rounded(
                this@PdfViewerActivity, Color.TRANSPARENT, 999f,
                1.4f, Pal.line(this@PdfViewerActivity), withStroke = true,
            )
            setPadding(sdpI(20f), sdpI(10f), sdpI(20f), sdpI(10f))
            isClickable = true
            setOnClickListener { openPdf() }
            pressFeedback(0.95f)
        }, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = sdpI(10f) })
        row.addView(TextView(this).apply {
            text = "用其他应用打开"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@PdfViewerActivity))
            background = Ui.rounded(this@PdfViewerActivity, Pal.ink(this@PdfViewerActivity), 999f)
            setPadding(sdpI(20f), sdpI(10f), sdpI(20f), sdpI(10f))
            isClickable = true
            setOnClickListener { openExternal() }
            pressFeedback(0.95f)
        }, LinearLayout.LayoutParams(WC, WC))
        box.addView(row, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(20f) })
        return box
    }

    private fun buildBottomBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(18f), 0, sdpI(18f), 0)
            setBackgroundColor(Pal.bg(this@PdfViewerActivity))
        }
        prevBtn = toolButton("‹") {
            if (currentPage > 1) goToPage(currentPage - 1)
        }
        pageText = TextView(this).apply {
            text = "1 / 1"
            mono(13f, Pal.ink(this@PdfViewerActivity))
            gravity = Gravity.CENTER
        }
        nextBtn = toolButton("›") {
            if (currentPage < pageCount) goToPage(currentPage + 1)
        }
        bar.addView(prevBtn, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        bar.addView(pageText, LinearLayout.LayoutParams(sdpI(64f), WC).apply {
            leftMargin = sdpI(10f)
            rightMargin = sdpI(10f)
        })
        bar.addView(nextBtn, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        zoomMinus = toolButton("−") {
            if (zoom > 0.5f) zoomBy(-0.25f)
        }
        zoomText = TextView(this).apply {
            text = "100%"
            mono(12.5f, Pal.ink(this@PdfViewerActivity))
            gravity = Gravity.CENTER
        }
        zoomPlus = toolButton("+") {
            if (zoom < 4f) zoomBy(0.25f)
        }
        bar.addView(zoomMinus, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        bar.addView(zoomText, LinearLayout.LayoutParams(sdpI(56f), WC))
        bar.addView(zoomPlus, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        return bar
    }

    private fun toolButton(label: String, onTap: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 17f
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { onTap() }
            pressFeedback(0.92f)
        }

    private fun styleTool(btn: TextView, enabled: Boolean) {
        btn.setTextColor(if (enabled) Pal.ink(this) else Ui.color(this, R.color.ink_4))
        btn.background = if (enabled) {
            Ui.rounded(this, Color.TRANSPARENT, 999f, 1.4f, Pal.line(this), withStroke = true)
        } else {
            Ui.rounded(this, Color.TRANSPARENT, 999f, 1.4f, Pal.card(this), withStroke = true)
        }
    }

    private fun updateBottomBar() {
        if (!::pageText.isInitialized) return
        pageText.text = "$currentPage / $pageCount"
        styleTool(prevBtn, currentPage > 1)
        styleTool(nextBtn, currentPage < pageCount)
        styleTool(zoomMinus, zoom > 0.5f)
        styleTool(zoomPlus, zoom < 4f)
        zoomText.text = "${(zoom * 100).roundToInt()}%"
    }

    // ------------------------------------------------------------ 打开 / 关闭 PDF

    private fun openPdf() {
        loaded = false
        failed = false
        pageCount = 0
        currentPage = 1
        val gen = ++renderGen
        loadingBox.visibility = View.VISIBLE
        failedBox.visibility = View.GONE
        bottomWrap.visibility = View.GONE
        scrollView.visibility = View.INVISIBLE
        if (filePath.isEmpty()) {
            showFailed(gen, "文件路径为空")
            return
        }
        val path = filePath
        val url = remoteUrl
        executor.execute {
            closePdfInternal()
            try {
                val file = File(path)
                if (!file.exists() || file.length() == 0L) {
                    // 别的设备上传的资料：先下载到本机沙箱再打开
                    if (url.isNotEmpty()) {
                        downloadTo(file, url)
                    } else {
                        throw IllegalStateException("文件不存在或已被删除")
                    }
                }
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val r = try {
                    PdfRenderer(descriptor)
                } catch (e: Exception) {
                    descriptor.close()
                    throw e
                }
                val count = r.pageCount
                if (count <= 0) {
                    r.close()
                    descriptor.close()
                    throw IllegalStateException("这份 PDF 没有页面")
                }
                var aspect = 1.414f
                try {
                    val first = r.openPage(0)
                    aspect = first.height.toFloat() / max(1, first.width)
                    first.close()
                } catch (_: Exception) {
                }
                pfd = descriptor
                renderer = r
                main.post {
                    if (isDestroyed || gen != renderGen) {
                        // 已被新的打开请求 / 页面销毁取代：关掉刚打开的资源
                        executor.execute { closePdfInternal() }
                        return@post
                    }
                    onPdfLoaded(count, aspect)
                }
            } catch (e: SecurityException) {
                main.post { showFailed(gen, "PDF 已加密，需要密码") }
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() } ?: "文件无法读取"
                main.post { showFailed(gen, msg) }
            }
        }
    }

    private fun closePdfInternal() {
        try {
            renderer?.close()
        } catch (_: Exception) {
        }
        renderer = null
        try {
            pfd?.close()
        } catch (_: Exception) {
        }
        pfd = null
    }

    private fun onPdfLoaded(count: Int, aspect: Float) {
        pageCount = count
        defaultAspect = aspect.coerceIn(0.1f, 10f)
        currentPage = 1
        loaded = true
        failed = false
        loadingBox.visibility = View.GONE
        failedBox.visibility = View.GONE
        scrollView.visibility = View.VISIBLE
        bottomWrap.visibility = View.VISIBLE
        buildPages()
        updateBottomBar()
        scrollView.post {
            if (isDestroyed) return@post
            scrollView.scrollTo(0, 0)
            scheduleVisibleUpdate()
        }
    }

    private fun showFailed(gen: Int, msg: String) {
        if (isDestroyed || gen != renderGen) return
        loaded = false
        failed = true
        loadingBox.visibility = View.GONE
        scrollView.visibility = View.INVISIBLE
        bottomWrap.visibility = View.GONE
        failedBox.visibility = View.VISIBLE
        failedMsg.text = msg
    }

    private fun openExternal() {
        if (filePath.isEmpty()) {
            toast("文件路径为空")
            return
        }
        val file = File(filePath)
        if (file.exists() && file.length() > 0L) {
            launchExternal(file)
            return
        }
        if (remoteUrl.isNotEmpty()) {
            toast("正在下载…")
            executor.execute {
                try {
                    downloadTo(file, remoteUrl)
                    main.post { if (!isDestroyed) launchExternal(file) }
                } catch (e: Exception) {
                    main.post { if (!isDestroyed) toast("下载失败：${e.message ?: "网络错误"}") }
                }
            }
            return
        }
        toast("文件不存在")
    }

    private fun launchExternal(file: File) {
        try {
            val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "打开 PDF"))
        } catch (e: Exception) {
            toast("没有找到能打开 PDF 的应用")
        }
    }

    /**
     * 下载远端 PDF 到本机路径（阻塞，只在 executor 线程调用）。
     * 先写 .part 再改名，避免半截文件被当成已下载。
     */
    private fun downloadTo(dest: File, url: String) {
        if (dest.exists() && dest.length() > 0L) return
        val parent = dest.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("无法创建资料目录")
        }
        val tmp = File(parent, dest.name + ".part")
        if (tmp.exists()) runCatching { tmp.delete() }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 300_000
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("下载失败（HTTP $code）")
            conn.inputStream.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst, 256 * 1024) } }
        } finally {
            conn.disconnect()
        }
        if (tmp.length() <= 0L) {
            runCatching { tmp.delete() }
            throw IllegalStateException("下载的文件为空")
        }
        if (dest.exists()) runCatching { dest.delete() }
        if (!tmp.renameTo(dest)) {
            runCatching { tmp.delete() }
            throw IllegalStateException("无法保存下载的文件")
        }
    }

    // ------------------------------------------------------------ 页面布局与懒渲染

    private fun buildPages() {
        renderGen++
        holders.forEach { h ->
            h.token++
            h.bitmap?.let {
                h.image.setImageDrawable(null)
                it.recycle()
            }
            h.bitmap = null
        }
        pagesBox.removeAllViews()
        holders.clear()

        val avail = resources.displayMetrics.widthPixels - sdpI(10f) * 2
        basePageWidth = max(sdpI(120f), avail)
        val targetW = max(1, (basePageWidth * zoom).toInt())
        val targetH = max(1, (targetW * defaultAspect).toInt())
        for (i in 0 until pageCount) {
            val box = FrameLayout(this).apply {
                background = Ui.rounded(
                    this@PdfViewerActivity,
                    if (dark) 0xFF23262C.toInt() else Color.WHITE,
                    2f,
                )
                elevation = if (dark) 0f else Ui.dpF(this@PdfViewerActivity, 1.5f)
            }
            val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
            box.addView(image, FrameLayout.LayoutParams(MP, MP))
            pagesBox.addView(
                box,
                LinearLayout.LayoutParams(targetW, targetH).apply {
                    if (i > 0) topMargin = sdpI(10f)
                },
            )
            holders.add(PageHolder(box, image, defaultAspect))
        }
    }

    private fun scheduleVisibleUpdate() {
        if (visibleScheduled) return
        visibleScheduled = true
        scrollView.post {
            visibleScheduled = false
            if (!isDestroyed && loaded && !failed) updateVisiblePages()
        }
    }

    private fun updateVisiblePages() {
        if (holders.isEmpty() || scrollView.height <= 0) return
        val top = scrollView.scrollY
        val vh = scrollView.height
        val renderTop = top - vh * 0.5f
        val renderBottom = top + vh * 1.5f
        val keepTop = top - vh
        val keepBottom = top + vh * 2f
        val probe = top + vh * 0.35f

        var curIdx = 0
        for (i in holders.indices) {
            val h = holders[i]
            val y0 = h.box.top.toFloat()
            val y1 = h.box.bottom.toFloat()
            if (y0 <= probe) curIdx = i
            if (y1 >= renderTop && y0 <= renderBottom) {
                if (!h.rendered && !h.rendering) renderPage(i)
            } else if (y1 < keepTop || y0 > keepBottom) {
                releasePage(i)
            }
        }
        val newPage = curIdx + 1
        if (newPage != currentPage) {
            currentPage = newPage
            updateBottomBar()
        }
    }

    private fun renderPage(index: Int) {
        val h = holders.getOrNull(index) ?: return
        if (h.rendered || h.rendering) return
        h.rendering = true
        val gen = renderGen
        val token = h.token
        val targetW = max(1, (basePageWidth * zoom).toInt())
        executor.execute {
            val r = renderer
            if (r == null) {
                main.post { holders.getOrNull(index)?.rendering = false }
                return@execute
            }
            try {
                val page = r.openPage(index)
                try {
                    val pw = max(1, page.width)
                    val ph = max(1, page.height)
                    var bmpW = min(targetW, 2048)
                    var bmpH = max(1, (bmpW.toFloat() * ph / pw).toInt())
                    if (bmpH > 3200) {
                        val k = 3200f / bmpH
                        bmpH = 3200
                        bmpW = max(1, (bmpW * k).toInt())
                    }
                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val aspect = ph.toFloat() / pw
                    main.post {
                        val cur = holders.getOrNull(index)
                        if (isDestroyed || gen != renderGen || cur == null || token != cur.token) {
                            bmp.recycle()
                            return@post
                        }
                        cur.bitmap?.recycle()
                        cur.bitmap = bmp
                        cur.image.setImageBitmap(bmp)
                        cur.rendered = true
                        cur.rendering = false
                        if (abs(cur.aspect - aspect) > 0.005f) {
                            cur.aspect = aspect
                            val w = max(1, (basePageWidth * zoom).toInt())
                            val lp = cur.box.layoutParams as? LinearLayout.LayoutParams
                            if (lp != null) {
                                lp.height = max(1, (w * aspect).toInt())
                                cur.box.layoutParams = lp
                            }
                        }
                        scheduleVisibleUpdate()
                    }
                } finally {
                    page.close()
                }
            } catch (e: Exception) {
                main.post {
                    val cur = holders.getOrNull(index)
                    if (gen == renderGen && cur != null && token == cur.token) {
                        cur.rendering = false
                    }
                }
            }
        }
    }

    private fun releasePage(index: Int) {
        val h = holders.getOrNull(index) ?: return
        h.token++
        val bmp = h.bitmap
        if (bmp != null) {
            h.image.setImageDrawable(null)
            bmp.recycle()
            h.bitmap = null
        }
        h.rendered = false
        h.rendering = false
    }

    private fun goToPage(page: Int) {
        if (!loaded || pageCount <= 0) return
        val target = page.coerceIn(1, pageCount)
        val h = holders.getOrNull(target - 1) ?: return
        currentPage = target
        updateBottomBar()
        scrollView.post {
            if (isDestroyed) return@post
            scrollView.scrollTo(0, max(0, h.box.top - sdpI(4f)))
            scheduleVisibleUpdate()
        }
    }

    private fun zoomBy(delta: Float) {
        if (!loaded) return
        val next = ((zoom + delta) * 100f).roundToInt() / 100f
        val clamped = next.coerceIn(0.5f, 4f)
        if (abs(clamped - zoom) < 0.001f) return
        zoom = clamped
        val keep = currentPage
        buildPages()
        loaded = true
        updateBottomBar()
        scrollView.post {
            if (isDestroyed) return@post
            val h = holders.getOrNull(keep - 1) ?: return@post
            scrollView.scrollTo(0, max(0, h.box.top - sdpI(4f)))
            scheduleVisibleUpdate()
        }
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
