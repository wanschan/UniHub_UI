package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.toColorInt
import androidx.core.view.WindowCompat
import com.example.applicationoneapp.MainActivity
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui.mono

/**
 * 开屏：纯白底 + 居中 Logo 呼吸一次。
 *
 * Logo 淡入并做一次吸气—呼气缩放（0.94 → 1.06 → 1.0），下方浮出品牌字样；
 * 停顿片刻后按登录态分流：已登录进主页，未登录进登录页。
 * 开屏固定白底 + 深色系统栏图标，不读深浅色主题，避免系统闪屏与自绘首帧跳色。
 *
 * 点击屏幕任意处可跳过动画。
 */
@SuppressLint("CustomSplashScreen")
class LaunchActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val timers = mutableListOf<Runnable>()

    private lateinit var screen: FrameLayout
    private lateinit var mark: ImageView
    private lateinit var label: TextView

    private var done = false
    private var leaving = false

    private val s: Float get() = resources.displayMetrics.widthPixels / dpF(this, 392f)

    override fun onCreate(savedInstanceState: Bundle?) {
        // 必须在 super.onCreate 之前统一夜间模式：否则 LaunchActivity 以「跟随系统」
        // 运行，等 MainActivity 首次调 ThemePrefs.apply 把模式改成 MODE_NIGHT_NO 时，
        // 系统夜间模式下 LaunchActivity 会被 AppCompat 重建，新实例重播开屏并再次
        // startActivity(MainActivity)，表现为进入首页后整页横向平移一下（MainActivity→MainActivity）。
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        // 系统重建且本轮开屏已经完成分流：直接结束，不再重播 / 不再叠一层主页
        if (savedInstanceState != null && routed) {
            finish()
            return
        }
        buildUi()
        screen.post { sequence() }
    }

    // ------------------------------------------------------------------ UI

    private fun buildUi() {
        screen = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }

        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val logoSize = dpF(this, 112f * s).toInt()
        mark = ImageView(this).apply {
            setImageResource(R.drawable.ic_logo_mark)
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0f
            scaleX = 0.94f
            scaleY = 0.94f
        }
        group.addView(mark, LinearLayout.LayoutParams(logoSize, logoSize))

        label = TextView(this).apply {
            text = "UNIHUB"
            letterSpacing = 0.42f
            mono(9.5f * s)
            setTextColor("#66111214".toColorInt())
            alpha = 0f
        }
        group.addView(label, LinearLayout.LayoutParams(WC, WC).apply {
            topMargin = dpF(this@LaunchActivity, 22f * s).toInt()
        })

        screen.addView(group, FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })
        setContentView(screen)
        screen.setOnClickListener { if (!done) skip() }
        statusIconsDark()
    }

    // ------------------------------------------------------------- sequence

    private fun at(delayMs: Long, block: () -> Unit) {
        val r = Runnable { if (!leaving) block() }
        timers.add(r)
        handler.postDelayed(r, delayMs)
    }

    private fun sequence() {
        at(140) { breathe() }
        at(1250) { route() }
    }

    /** 呼吸一次：淡入 + 吸气放大到 1.06，再呼回 1.0 */
    private fun breathe() {
        mark.animate()
            .alpha(1f).scaleX(1.06f).scaleY(1.06f)
            .setDuration(300)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!leaving) {
                    mark.animate().scaleX(1f).scaleY(1f)
                        .setDuration(340)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
            }
            .start()
        label.animate().alpha(1f).setStartDelay(300).setDuration(420).start()
    }

    /** 点击跳过：定格到静止态后立刻分流 */
    private fun skip() {
        timers.forEach { handler.removeCallbacks(it) }
        done = true
        mark.animate().cancel()
        label.animate().cancel()
        mark.alpha = 1f
        mark.scaleX = 1f
        mark.scaleY = 1f
        label.alpha = 1f
        handler.postDelayed({ route() }, 80)
    }

    /** 按登录态分流 */
    private fun route() {
        if (leaving) return
        leaving = true
        done = true
        val next = if (AuthStore.isLoggedIn(this)) MainActivity::class.java else LoginActivity::class.java
        startActivity(Intent(this, next))
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
        // 淡入期间保留开屏窗口，立刻 finish 会先露出目标页底色的慢帧
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                finish()
                overridePendingTransition(0, 0)
            }
        }, 360)
    }

    /** 白底：状态栏 / 导航栏用深色图标 */
    private fun statusIconsDark() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
    }

    override fun onDestroy() {
        timers.forEach { handler.removeCallbacks(it) }
        if (::mark.isInitialized) mark.animate().cancel()
        if (::label.isInitialized) label.animate().cancel()
        super.onDestroy()
    }

    companion object {
        /** 本轮开屏是否已经完成分流；系统重建 Activity 时据此避免重复启动下一屏 */
        @Volatile
        private var routed = false
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -2 即 WRAP_CONTENT，写成字面量才能声明成 const
private const val WC = -2
