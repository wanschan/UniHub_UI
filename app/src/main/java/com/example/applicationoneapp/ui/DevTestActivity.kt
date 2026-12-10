package com.example.applicationoneapp.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.data.FluidCloud
import com.example.applicationoneapp.data.FluidCloud.Snapshot
import com.example.applicationoneapp.data.TimetableStore
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 开发者测试插件：课程表「流体云」预览测试台。
 *
 * 页面内画一张深色胶囊卡（大字时间/地点、小字课程、橙色倒计时、免打扰按钮），
 * 另可一键把同一份内容推到系统下拉通知栏（[FluidCloudNotifier]）：
 * 标准 Android 能做到的最接近厂商流体云的形态，倒计时每分钟刷新。
 * 没导入课表时四个字段全部以「-」占位。
 */
class DevTestActivity : BasePageActivity() {

    private lateinit var cloudBox: LinearLayout
    private lateinit var stateLabel: TextView
    private lateinit var pushLabel: TextView

    private val tickHandler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (::cloudBox.isInitialized) refresh()
            tickHandler.postDelayed(this, 60_000L)
        }
    }

    private val requestPostNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) doPush()
        else toast("未授予通知权限，无法推送到下拉通知栏")
    }

    override fun pageTitle(): String = "开发者测试"

    override fun pageSubtitle(): String = "课程表流体云 · 预览测试台"

    override fun buildContent(container: LinearLayout) {
        container.addView(sectionLabel("FLUID CLOUD · 课程表流体云", top = 2f))

        container.addView(TextView(this).apply {
            text = "读取已导入课表的下一节课，模拟系统「流体云 / 灵动岛」的展示效果；也可推送到系统下拉通知栏。"
            textSize = 13f
            setTextColor(Pal.ink3(this@DevTestActivity))
            setLineSpacing(0f, 1.3f)
            setPadding(0, 0, 0, sdpI(14f))
        }, LinearLayout.LayoutParams(MP, WC))

        container.addView(actionButton("测试课程表流体云") {
            refresh()
            toast("已重新读取课表")
        }, LinearLayout.LayoutParams(MP, WC))

        pushLabel = TextView(this).apply {
            text = pushButtonText()
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@DevTestActivity, R.color.accent))
            background = Ui.rounded(
                this@DevTestActivity, Color.TRANSPARENT, 14f,
                1.2f, Ui.color(this@DevTestActivity, R.color.accent), true,
            )
            setPadding(sdpI(16f), sdpI(14f), sdpI(16f), sdpI(14f))
            isClickable = true
            setOnClickListener { onPushClicked() }
            pressFeedback(0.97f)
        }
        container.addView(pushLabel, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(10f) })

        stateLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(Pal.ink3(this@DevTestActivity))
            setPadding(0, sdpI(12f), 0, sdpI(8f))
        }
        container.addView(stateLabel, LinearLayout.LayoutParams(MP, WC))

        cloudBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(cloudBox, LinearLayout.LayoutParams(MP, WC))

        refresh()
        tickHandler.postDelayed(tick, 60_000L)
    }

    override fun onResume() {
        super.onResume()
        if (::cloudBox.isInitialized) {
            refresh()
            pushLabel.text = pushButtonText()
        }
    }

    override fun onDestroy() {
        tickHandler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun pushButtonText(): String =
        if (FluidCloudNotifier.isOn(this)) "从通知栏移除流体云" else "推送流体云到下拉通知栏"

    private fun onPushClicked() {
        if (FluidCloudNotifier.isOn(this)) {
            FluidCloudNotifier.cancel(this)
            pushLabel.text = pushButtonText()
            toast("已从通知栏移除")
            return
        }
        if (!FluidCloudNotifier.canPost(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPostNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            return
        }
        doPush()
    }

    private fun doPush() {
        FluidCloudNotifier.push(this)
        pushLabel.text = pushButtonText()
        toast("已推送到下拉通知栏")
    }

    private fun refresh() {
        val data = FluidCloud.snapshot(this)
        stateLabel.text = if (data.empty) "未检测到已导入的课表 · 以下为占位显示"
                          else "来源：" + TimetableStore.summary(this)
        renderCloud(data)
    }

    private fun actionButton(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = Ui.rounded(this@DevTestActivity, Ui.color(this@DevTestActivity, R.color.accent), 14f)
        setPadding(sdpI(16f), sdpI(14f), sdpI(16f), sdpI(14f))
        isClickable = true
        setOnClickListener { onClick() }
        pressFeedback(0.97f)
    }

    // ------------------------------------------------------------ 流体云卡片

    private fun renderCloud(d: Snapshot) {
        cloudBox.removeAllViews()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.rounded(
                this@DevTestActivity, Color.parseColor("#17191F"), 24f,
                1f, Color.parseColor("#2E313A"), true,
            )
            setPadding(sdpI(22f), sdpI(22f), sdpI(22f), sdpI(20f))
        }

        val cap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        cap.addView(View(this).apply {
            background = Ui.oval(Ui.color(this@DevTestActivity, R.color.accent))
            layoutParams = LinearLayout.LayoutParams(sdpI(7f), sdpI(7f))
        })
        cap.addView(TextView(this).apply {
            text = "  课程表流体云"
            textSize = 11f
            setTextColor(Color.parseColor("#9AA0AC"))
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(WC, WC))
        card.addView(cap, LinearLayout.LayoutParams(WC, WC).apply { bottomMargin = sdpI(14f) })

        card.addView(TextView(this).apply {
            text = d.time
            textSize = 30f
            typeface = Ui.MONO_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(MP, WC))

        card.addView(TextView(this).apply {
            text = d.place
            textSize = 23f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            includeFontPadding = false
            setPadding(0, sdpI(4f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        card.addView(TextView(this).apply {
            text = d.course
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#9AA0AC"))
            setPadding(0, sdpI(6f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        card.addView(TextView(this).apply {
            text = d.countdown
            textSize = 21f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@DevTestActivity, R.color.accent))
            includeFontPadding = false
            setPadding(0, sdpI(16f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        card.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#2E313A"))
            layoutParams = LinearLayout.LayoutParams(MP, 1).apply {
                topMargin = sdpI(18f)
                bottomMargin = sdpI(14f)
            }
        })

        val dndBtn = TextView(this).apply {
            text = if (d.dndOn) "关闭免打扰" else "开启免打扰"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            applyDndStyle(this, d.dndOn)
            isClickable = true
            setOnClickListener { toggleDnd(this) }
            pressFeedback(0.97f)
        }
        card.addView(dndBtn, LinearLayout.LayoutParams(MP, WC))

        cloudBox.addView(card, LinearLayout.LayoutParams(MP, WC))
    }

    // ------------------------------------------------------------ 免打扰

    private fun applyDndStyle(btn: TextView, on: Boolean) {
        val accent = Ui.color(this, R.color.accent)
        btn.setTextColor(if (on) Color.WHITE else accent)
        btn.background = Ui.rounded(
            this, if (on) accent else Color.TRANSPARENT,
            12f, 1.2f, accent, true,
        )
        btn.setPadding(sdpI(16f), sdpI(11f), sdpI(16f), sdpI(11f))
    }

    private fun toggleDnd(btn: TextView) {
        if (!FluidCloud.dndGranted(this)) {
            toast("需要「免打扰」访问权限，正在前往系统设置")
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
            }.onFailure { toast("无法打开系统设置，请手动授予权限") }
            return
        }
        val turnOn = !FluidCloud.dndOn(this)
        FluidCloud.setDnd(this, turnOn)
            .onSuccess {
                toast(if (turnOn) "已开启免打扰" else "已关闭免打扰")
                btn.text = if (turnOn) "关闭免打扰" else "开启免打扰"
                applyDndStyle(btn, turnOn)
                FluidCloudNotifier.refreshIfOn(this)
            }
            .onFailure { toast("切换失败：" + (it.message ?: "未知错误")) }
    }
}

private const val MP = -1
private const val WC = -2
