package com.example.applicationoneapp.ui.widget

import android.annotation.SuppressLint
import androidx.appcompat.widget.AppCompatTextView
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.dp
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui.mono
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** 全局缩放系数（相对 392dp 设计稿） */
fun Context.uiScale(): Float = resources.displayMetrics.widthPixels / dpF(this, 392f)

fun Context.sdp(v: Float): Float = dpF(this, v * uiScale())

fun Context.sdpI(v: Float): Int = (dpF(this, v * uiScale()) + 0.5f).toInt()

/** 轻触缩放反馈（返回 false，点击事件仍交给 View 自身处理） */
@SuppressLint("ClickableViewAccessibility")
fun View.pressFeedback(scale: Float = 0.965f) {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
        }
        false
    }
}

// --------------------------------------------------------------------- 页面骨架

/**
 * 每页拆两层：head 固定标题、sheet 纸面（随切换平移）。
 */
open class PageShell(context: Context) : LinearLayout(context) {

    val head: FrameLayout
    val sheet: FrameLayout
    val body: ScrollView
    val bodyContent: LinearLayout
    /** 页面底部固定区：在滚动容器之外，分组重绘 / 面板切换 / 下拉刷新都不会把它挤掉 */
    val footer: FrameLayout
    private var swipe: SwipeRefreshLayout? = null

    init {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(MP, MP)
        // 底纹统一画在 MainActivity 的根容器上，四个 PageShell 全部透明，
        // 切页时只有内容在平移，底纹始终是一整块，不会跟着动或出现接缝

        head = FrameLayout(context).apply {
            // 首页 AI 入口靠负 margin 往页头上方挪，这里不裁掉超出的绘制
            clipChildren = false
            clipToPadding = false
        }
        addView(head, LinearLayout.LayoutParams(MP, WC))

        val sheetBox = FrameLayout(context)
        addView(sheetBox, LinearLayout.LayoutParams(MP, 0, 1f))
        sheet = FrameLayout(context)
        sheetBox.addView(sheet, FrameLayout.LayoutParams(MP, MP))

        // 固定底栏：独立于 sheet 的滚动内容，切页时随整页平移，但不受分组重绘影响
        footer = FrameLayout(context).apply { visibility = View.GONE }
        addView(footer, LinearLayout.LayoutParams(MP, WC))

        body = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        bodyContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(bodyContent, FrameLayout.LayoutParams(MP, WC))
        sheet.addView(body, FrameLayout.LayoutParams(MP, MP))
    }

    /**
     * 给本页包一层下拉刷新。调用后 [body] 会被一个 [SwipeRefreshLayout] 包住，
     * 下拉触发 [onRefresh]；刷新完成后用 [finishRefresh] 收圈。
     */
    fun enablePullRefresh(onRefresh: () -> Unit) {
        if (swipe != null) return
        val ctx = context
        // 把 body 从 sheet 里摘出来，塞进 SwipeRefreshLayout 再放回
        (body.parent as? ViewGroup)?.removeView(body)
        val s = SwipeRefreshLayout(ctx).apply {
            addView(body, FrameLayout.LayoutParams(MP, MP))
            setOnRefreshListener { onRefresh() }
            setColorSchemeResources(
                R.color.tint_clay_bg,
                R.color.tint_blue_bg,
                R.color.tint_sage_bg,
            )
            setProgressBackgroundColorSchemeColor(Pal.card(ctx))
        }
        swipe = s
        sheet.addView(s, FrameLayout.LayoutParams(MP, MP))
    }

    /** 结束下拉刷新动画（刷新完成后调用） */
    fun finishRefresh() {
        swipe?.isRefreshing = false
    }

    /**
     * 往固定底栏放内容。底栏在 sheet 滚动区之外，任何 renderGroups / removeAllViews /
     * 面板切换动画都动不到它，调用多少次都只有一份，适合放「获取插件」这种常驻入口。
     */
    fun setFooter(view: View) {
        footer.removeAllViews()
        footer.addView(view, FrameLayout.LayoutParams(MP, WC))
        footer.visibility = View.VISIBLE
    }

    fun addHead(view: View, padH: Float = 20f) {
        val ctx = context
        head.setPadding(ctx.sdpI(padH), ctx.sdpI(56f), ctx.sdpI(padH), 0)
        head.addView(view, FrameLayout.LayoutParams(MP, WC))
    }

    private var bodyBottomBase = 0
    private var floatingBarInset = 0

    fun setBodyPadding(h: Float, bottom: Float = 10f, top: Float = 0f) {
        bodyBottomBase = context.sdpI(bottom)
        body.setPadding(context.sdpI(h), context.sdpI(top), context.sdpI(h), bodyBottomBase + floatingBarInset)
        body.clipToPadding = false
    }

    /**
     * 悬浮导航条压在内容上，所以页面底部要多留一段内边距，
     * 否则滚到底时最后一行会藏在药丸底下。
     */
    fun setFloatingBarInset(px: Int) {
        floatingBarInset = px
        body.setPadding(body.paddingLeft, body.paddingTop, body.paddingRight, bodyBottomBase + floatingBarInset)
        // 底栏同样要让开悬浮导航条，否则「获取插件」会被药丸盖住
        footer.setPadding(footer.paddingLeft, footer.paddingTop, footer.paddingRight, floatingBarInset)
    }
}

/** 大标题 Today + 日期；传入 [onAi] 时右上角多一枚 AI 助手入口 */
fun buildTodayHead(
    context: Context,
    title: String,
    dateText: String,
    onAi: (() -> Unit)? = null,
): FrameLayout {
    val box = FrameLayout(context).apply {
        // 入口按钮用了负 topMargin 上移，父容器不能把超出顶部的部分裁掉
        clipChildren = false
        clipToPadding = false
    }
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply {
            text = title
            setTextColor(Pal.ink(context))
            textSize = Ui.Type.DISPLAY
            letterSpacing = -0.02f
            includeFontPadding = false
        })
        addView(TextView(context).apply {
            text = dateText
            mono(Ui.Type.SECTION)
            letterSpacing = 0.07f
            setTextColor(Pal.ink2(context))
            setPadding(0, context.sdpI(10f), 0, context.sdpI(4f))
        })
    }
    box.addView(column, FrameLayout.LayoutParams(MP, WC))
    if (onAi != null) {
        val size = context.sdpI(44f)
        box.addView(aiEntryButton(context, onAi), FrameLayout.LayoutParams(size, size).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = context.sdpI(-12f)
        })
    }
    return box
}

/**
 * 首页右上角 AI 入口：圆形玻璃底 + 星芒图标（配色随主题走 accent）。
 * 首页本体与首页总览层共用同一个按钮，位置和观感保持一致。
 */
fun aiEntryButton(context: Context, onClick: () -> Unit): View {
    val ctx = context
    val dark = ThemePrefs.isDark(ctx)
    val box = FrameLayout(ctx).apply {
        background = if (dark) {
            Ui.rounded(
                ctx, Ui.color(ctx, R.color.card), 999f,
                1f, Ui.color(ctx, R.color.hairline_2), withStroke = true,
            )
        } else {
            Ui.rounded(
                ctx, Color.WHITE, 999f,
                1f, Ui.color(ctx, R.color.hairline), withStroke = true,
            )
        }
        elevation = if (dark) 0f else dpF(ctx, 2.5f)
        isClickable = true
        contentDescription = "AI 助手"
        setOnClickListener { onClick() }
        pressFeedback(0.92f)
        addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_ai_sparkle)
            setColorFilter(Ui.color(ctx, R.color.accent), android.graphics.PorterDuff.Mode.SRC_IN)
        }, FrameLayout.LayoutParams(ctx.sdpI(22f), ctx.sdpI(22f)).apply {
            gravity = Gravity.CENTER
        })
    }
    return box
}

/** 真实今天的日期文案，如「December 7，2026」，替换掉原先写死的 June 22，2026 */
fun todayText(): String =
    java.text.SimpleDateFormat("MMMM d，yyyy", java.util.Locale.US)
        .format(java.util.Date())

// --------------------------------------------------------------------- Tab 栏

/**
 * 悬浮玻璃导航条。
 *
 * 形态是「半透明药丸」：圆角 22dp 的浮层浮在内容之上，半透明底 + 顶部高光 + 1px 细环，
 * 选中项是一枚会滑动的实心药丸，而不是直接把背景染色。
 *
 * 说明：Android 没有 CSS 的 `backdrop-filter`，这里用「半透明底 + 高光渐变 + 细环」
 * 近似磨砂玻璃——底下的内容会隐约透出来，但不会被真正模糊。
 *
 * 不用 View.elevation 出投影：系统投影是按 outline 模糊的，在模拟器 / 部分 ROM 上
 * 会被画成一块和药丸等宽、贴在下边缘的硬边矩形，看起来就是「导航条下面多了一条
 * 透明度不同的长条」。层次感改由「顶部高光 + 一圈等色细环」表达，不再有任何外扩绘制。
 */
class TabBar(context: Context) : FrameLayout(context) {

    private val tabs = mutableListOf<TextView>()
    private val indicator = View(context)
    private val row = LinearLayout(context)

    var onSelect: ((Int) -> Unit)? = null

    var selected = 0
        private set

    // 圆角/内缩都用 dp 声明，再各自换算：Ui.rounded() 收的是 dp，Canvas/Outline 收的是 px，
    // 混用会让圆角被 density 放大（药丸会被画成椭圆）
    private val radiusDp = 22f
    private val gapHDp = 6f
    private val gapVDp = 6f

    // 选中药丸：实色，不再半透明。半透明黑压在亮色玻璃上会透出底图，
    // 边缘还会和玻璃底叠出一圈更浅的轮廓，看起来像「没选中」。
    private val indicatorAlpha = 0xFF

    private val radius = context.sdp(radiusDp)
    private val gapH = context.sdp(gapHDp)
    private val gapV = context.sdp(gapVDp)

    init {
        val dark = ThemePrefs.isDark(context)

        background = GlassBarDrawable(
            radius = radius,
            // 没有真模糊，底色不透明度就是唯一的「厚薄」旋钮：
            // 0xCC ≈ 80%，底下的内容能看出轮廓和色彩，但不会透成一条条亮度带。
            // 亮色用一点点偏冷的白（#F5F7FA），在白底页面上也能看出这是一块独立的面。
            tint = if (dark) 0xCC0D0F13.toInt() else 0xCCF5F7FA.toInt(),
            sheenTop = if (dark) 0x1FFFFFFF else 0x4DFFFFFF,
            sheenBottom = 0x00FFFFFF,
            // 整圈同一个颜色：之前是「上亮下暗」的渐变环，底边发灰，
            // 视觉上等于在药丸外面又描了一条长条，正是要消掉的那个东西
            ringColor = if (dark) 0x2EFFFFFF else 0xF2FFFFFF.toInt(),
            ringWidth = dpF(context, 1.2f),
        )

        // 滑动指示器：先加进来，保证压在文字下面。圆角按 dp 传，否则会被 dp→px 再放大一次。
        // 实色 + 无描边：加 1dp 白描边会在黑底上勾出一圈亮线，看起来又变成「半透明」的了
        indicator.background = Ui.rounded(
            context,
            withAlpha(Pal.ink(context), indicatorAlpha),
            radiusDp - gapVDp,
        )
        addView(indicator, LayoutParams(0, 0))

        row.orientation = LinearLayout.HORIZONTAL
        addView(row, LayoutParams(MP, MP))
        listOf("首页", "课表", "圈子", "我").forEachIndexed { index, label ->
            val tv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = Ui.Type.SECTION
                isClickable = true
                setOnClickListener { onSelect?.invoke(index) }
                // 参考站里按下会缩到 0.94，这里保留同样的手感
                pressFeedback(0.94f)
            }
            row.addView(tv, LinearLayout.LayoutParams(0, MP, 1f))
            tabs.add(tv)
        }
        select(0, animate = false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || tabs.isEmpty()) return
        indicator.animate().cancel()
        val tabW = w.toFloat() / tabs.size
        /*
         * 不能只改 layoutParams 等下一帧 layout：layout pass 进行中的 requestLayout
         * 在部分设备（模拟器实测）上不会重跑 measure，indicator 永远保持 0×0，
         * 选中的黑色药丸就消失了。这里手动 measure + layout 立即生效。
         */
        val iw = (tabW - gapH * 2).toInt().coerceAtLeast(1)
        val ih = (h - gapV * 2).toInt().coerceAtLeast(1)
        indicator.layoutParams = LayoutParams(iw, ih).apply {
            topMargin = gapV.toInt()
            // leftMargin 必须等于 gapH：onSizeChanged 里手动 layout(gapH,...) 之后，
            // FrameLayout.onLayout 还会按 LayoutParams 重摆一次，leftMargin=0 会把
            // 手动摆放覆盖回 x=0，药丸就贴着格子左缘、少掉 gapH 左内缩，看起来不居中。
            // 这里写对之后，两条路径（手动 layout / 系统布局）结果一致。
            leftMargin = gapH.toInt()
        }
        indicator.measure(
            View.MeasureSpec.makeMeasureSpec(iw, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(ih, View.MeasureSpec.EXACTLY),
        )
        layoutIndicator(w)
    }

    /** 按 selected 位置把指示药丸摆放到位（不含动画；动画由 select() 用 translationX 做） */
    private fun layoutIndicator(w: Int) {
        val tabW = w.toFloat() / tabs.size
        // 药丸固定 layout 在第 0 格，select() 的动画靠 translationX 平移到目标格
        val lp = indicator.layoutParams
        indicator.layout(gapH.toInt(), gapV.toInt(), gapH.toInt() + lp.width, gapV.toInt() + lp.height)
        indicator.translationX = tabW * selected
    }

    fun select(index: Int, animate: Boolean = true) {
        selected = index
        tabs.forEachIndexed { i, tv ->
            val on = i == index
            tv.setTextColor(if (on) Pal.onInk(context) else Ui.color(context, R.color.tab_fg))
            tv.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        if (width <= 0) return
        /* 药丸 layout 在第 0 格左缘（gapH 处），平移 tabW*index 即落到第 index 格 */
        val target = width.toFloat() / tabs.size * index
        indicator.animate().cancel()
        if (animate) {
            indicator.animate().translationX(target).setDuration(420)
                .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.9f, 0.28f, 1f))
                .start()
        } else {
            indicator.translationX = target
        }
    }
}

/**
 * 玻璃药丸底：一层半透明色 + 顶部高光渐变 + 一圈等色细环。
 *
 * 全部按圆角矩形绘制，不依赖 outline / elevation，所以任何 ROM 上都只有这一块形状，
 * 不会额外冒出一条投影矩形。
 */
private class GlassBarDrawable(
    private val radius: Float,
    private val tint: Int,
    private val sheenTop: Int,
    private val sheenBottom: Int,
    private val ringColor: Int,
    private val ringWidth: Float,
) : android.graphics.drawable.Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringWidth
    }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val inset = ringWidth / 2f
        rect.set(
            bounds.left + inset, bounds.top + inset,
            bounds.right - inset, bounds.bottom - inset,
        )
        if (rect.width() <= 0f || rect.height() <= 0f) return

        fillPaint.color = tint
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        sheenPaint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.top + rect.height() * 0.66f,
            sheenTop, sheenBottom, Shader.TileMode.CLAMP,
        )
        canvas.drawRoundRect(rect, radius, radius, sheenPaint)

        ringPaint.shader = null
        ringPaint.color = ringColor
        canvas.drawRoundRect(rect, radius, radius, ringPaint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

// --------------------------------------------------------------------- Toast

class ToastView(context: Context) : AppCompatTextView(context) {

    private var hide: Runnable? = null

    init {
        setTextColor(Color.WHITE)
        textSize = 13.5f
        gravity = Gravity.CENTER
        setPadding(context.sdpI(18f), context.sdpI(11f), context.sdpI(18f), context.sdpI(11f))
        background = Ui.rounded(context, Ui.color(context, R.color.toast_bg), 999f)
        alpha = 0f
        maxWidth = (context.resources.displayMetrics.widthPixels * 0.86f).toInt()
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    fun show(msg: String) {
        text = msg
        animate().cancel()
        animate().alpha(1f).translationY(0f).setDuration(200).start()
        hide?.let { removeCallbacks(it) }
        val r = Runnable { animate().alpha(0f).translationY(this@ToastView.context.sdp(10f)).setDuration(230).start() }
        hide = r
        postDelayed(r, 1900)
    }
}

// --------------------------------------------------------------------- 底部弹层

class SheetController(private val context: Context) {

    private var dialog: BottomSheetDialog? = null

    fun isShowing(): Boolean = dialog?.isShowing == true

    fun show(builder: (LinearLayout) -> Unit) {
        dismiss()
        val dlg = BottomSheetDialog(context, R.style.SheetDialog)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.sdpI(20f), context.sdpI(10f), context.sdpI(20f), context.sdpI(28f))
        }
        container.addView(View(context).apply {
            background = Ui.rounded(context, Ui.color(context, R.color.ink_4), 4f)
        }, LinearLayout.LayoutParams(context.sdpI(40f), context.sdpI(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = context.sdpI(16f)
        })
        builder(container)

        // 内容可能比一屏还高（设置页三段选项、常见问题、插件库），
        // 包一层可滚动容器，撑不下时能滑，而不是被弹层裁掉
        val scroll = androidx.core.widget.NestedScrollView(context).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(container)
        }

        dlg.setContentView(scroll)
        dlg.setCanceledOnTouchOutside(true)
        dlg.setOnDismissListener { dialog = null }
        dialog = dlg
        dlg.show()
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.isDraggable = true
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}

// --------------------------------------------------------------------- 常用小件

fun Context.titleText(text: String, size: Float = 19f, bold: Boolean = true): TextView =
    TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Pal.ink(this@titleText))
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2

/** 只换 alpha，保留 RGB（0..255） */
private fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
