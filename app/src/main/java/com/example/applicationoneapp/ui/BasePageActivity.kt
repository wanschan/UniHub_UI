package com.example.applicationoneapp.ui

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 二级页面骨架：原生返回圆钮 + 大标题 + 副标题，下面一整块可滚动内容。
 *
 * 所有通过首页「校园服务」或自定义启动页进入的页面都继承它，
 * 保证字号、描边、间距和弹层、开屏保持一致。
 */
abstract class BasePageActivity : AppCompatActivity() {

    protected lateinit var content: LinearLayout
    protected val dark: Boolean get() = ThemePrefs.isDark(this)
    private var subtitleView: TextView? = null

    abstract fun pageTitle(): String

    abstract fun pageSubtitle(): String

    /** 子类往这里堆内容 */
    abstract fun buildContent(container: LinearLayout)

    /** 顶栏右侧操作文案（如资料库的「上传」）；空表示没有 */
    protected open fun headerActionLabel(): String? = null

    protected open fun onHeaderAction() {}

    /** 动态刷新顶栏副标题（例如资料库上传后更新份数） */
    protected fun updateSubtitle(text: String) {
        subtitleView?.text = text
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@BasePageActivity)) }

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MP, MP))

        column.addView(buildHeader(), LinearLayout.LayoutParams(MP, WC))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        column.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(6f), sdpI(20f), sdpI(32f))
        }
        scroll.addView(content, LinearLayout.LayoutParams(MP, WC))

        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark

        buildContent(content)
    }

    private fun buildHeader(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(10f))
        }

        bar.addView(TextView(this).apply {
            text = "←"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@BasePageActivity))
            background = Ui.rounded(
                this@BasePageActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@BasePageActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "返回"
            setOnClickListener { finishWithAnim() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

        bar.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(12f), 0, 0, 0)
            addView(TextView(this@BasePageActivity).apply {
                text = pageTitle()
                textSize = 21f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@BasePageActivity))
                includeFontPadding = false
            })
            val sub = TextView(this@BasePageActivity).apply {
                text = pageSubtitle()
                textSize = 11.5f
                setTextColor(Pal.ink3(this@BasePageActivity))
                setPadding(0, sdpI(4f), 0, 0)
            }
            subtitleView = sub
            addView(sub)
        }, LinearLayout.LayoutParams(0, WC, 1f))

        val action = headerActionLabel()
        if (!action.isNullOrBlank()) {
            bar.addView(TextView(this).apply {
                text = action
                textSize = 13f
                setTextColor(Pal.ink2(this@BasePageActivity))
                setPadding(sdpI(8f), sdpI(8f), sdpI(4f), sdpI(8f))
                isClickable = true
                setOnClickListener { onHeaderAction() }
                pressFeedback(0.92f)
            }, LinearLayout.LayoutParams(WC, WC))
        }

        return bar
    }

    fun finishWithAnim() {
        finish()
    }

    // ------------------------------------------------------------ 子类可用的小件

    /** 小节标题（等宽小字 + 上方留白） */
    protected fun sectionLabel(text: String, top: Float = 22f): TextView =
        TextView(this).apply {
            this.text = text
            mono(10.5f)
            letterSpacing = 0.12f
            setTextColor(Pal.ink3(this@BasePageActivity))
            setPadding(0, sdpI(top), 0, sdpI(9f))
        }

    /** 白 / 深灰卡片 */
    protected fun card(radiusDp: Float = 18f): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = if (dark) {
                Ui.rounded(this@BasePageActivity, Ui.color(this@BasePageActivity, R.color.card), radiusDp, 1f, Ui.color(this@BasePageActivity, R.color.hairline_2))
            } else {
                Ui.rounded(this@BasePageActivity, Color.WHITE, radiusDp)
            }
            elevation = if (dark) 0f else Ui.dpF(this@BasePageActivity, 2.5f)
        }

    /** 一行「左标题 + 右侧等宽值」 */
    protected fun infoRow(left: String, right: String, rightColor: Int = Pal.ink3(this)): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(12f), 0, sdpI(12f))
            addView(TextView(this@BasePageActivity).apply {
                text = left
                textSize = 14.5f
                setTextColor(Pal.ink(this@BasePageActivity))
            }, LinearLayout.LayoutParams(0, WC, 1f))
            addView(TextView(this@BasePageActivity).apply {
                text = right
                mono(12.5f, rightColor)
            })
        }

    protected fun hairline(): View = View(this).apply {
        setBackgroundColor(Ui.color(this@BasePageActivity, R.color.line))
        layoutParams = LinearLayout.LayoutParams(MP, 1)
    }

    protected fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }
}

// 布局常量
private const val MP = -1
private const val WC = -2
