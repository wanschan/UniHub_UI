package com.example.applicationoneapp.ui

import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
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
 * 页面内画一张深色胶囊卡（大字时间/地点、小字课程、橙色倒计时），
 * 卡片里的四行文字都可以直接点开修改（自定义样例存进 [FluidCloud] 的 SharedPreferences，
 * 通知栏同步使用这份样例）；另可一键把同一份内容推到系统下拉通知栏（[FluidCloudNotifier]）：
 * 标准 Android 能做到的最接近厂商流体云的形态，倒计时每分钟刷新。
 * 没导入课表时四个字段全部以「-」占位。
 */
class DevTestActivity : BasePageActivity() {

    private lateinit var cloudBox: LinearLayout
    private lateinit var stateLabel: TextView
    private lateinit var pushLabel: TextView

    private lateinit var timeField: EditText
    private lateinit var placeField: EditText
    private lateinit var courseField: EditText
    private lateinit var countdownField: EditText

    /** 程序填值期间置 true，避免 TextWatcher 把它当成用户编辑 */
    private var filling = false

    private val tickHandler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (::cloudBox.isInitialized) refresh()
            tickHandler.postDelayed(this, 60_000L)
        }
    }

    /** 用户改字后 300ms 把新内容同步到已显示的通知（防抖） */
    private val syncNotify = Runnable {
        if (!isFinishing) FluidCloudNotifier.refreshIfOn(this)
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
            text = "读取已导入课表的下一节课，模拟系统「流体云 / 灵动岛」的展示效果；也可推送到系统下拉通知栏。卡片里的文字都可以直接点开修改，改完立即生效。"
            textSize = 13f
            setTextColor(Pal.ink3(this@DevTestActivity))
            setLineSpacing(0f, 1.3f)
            setPadding(0, 0, 0, sdpI(14f))
        }, LinearLayout.LayoutParams(MP, WC))

        container.addView(actionButton("测试课程表流体云") {
            resetToTimetable()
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

        buildCard()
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

    override fun onPause() {
        super.onPause()
        syncNotify.let { tickHandler.removeCallbacks(it) }
    }

    override fun onDestroy() {
        tickHandler.removeCallbacks(tick)
        tickHandler.removeCallbacks(syncNotify)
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

    // ------------------------------------------------------------ 样例读取 / 编辑

    /** 每分钟 / 回到页面时刷新：有自定义样例就保持不动，否则跟着课表更新 */
    private fun refresh() {
        if (!::stateLabel.isInitialized) return
        val custom = FluidCloud.custom(this)
        if (custom != null) {
            stateLabel.text = "当前为自定义样例 · 点卡片里的文字可直接修改，点上方按钮恢复课表内容"
            if (!fieldHasFocus()) fillFields(custom)
            return
        }
        val data = FluidCloud.snapshot(this)
        stateLabel.text = if (data.empty) "未检测到已导入的课表 · 以下为占位显示（文字可改）"
                          else "来源：" + TimetableStore.summary(this)
        if (!fieldHasFocus()) fillFields(data)
    }

    /** 「测试课程表流体云」：丢掉自定义样例，重新按课表计算 */
    private fun resetToTimetable() {
        clearFieldFocus()
        FluidCloud.clearCustom(this)
        val data = FluidCloud.snapshot(this)
        stateLabel.text = if (data.empty) "未检测到已导入的课表 · 以下为占位显示（文字可改）"
                          else "来源：" + TimetableStore.summary(this)
        fillFields(data)
        scheduleNotifySync()
    }

    private fun fieldHasFocus(): Boolean =
        ::timeField.isInitialized && (
            timeField.hasFocus() || placeField.hasFocus() ||
                courseField.hasFocus() || countdownField.hasFocus()
        )

    private fun clearFieldFocus() {
        if (!::timeField.isInitialized) return
        listOf(timeField, placeField, courseField, countdownField).forEach { it.clearFocus() }
    }

    private fun fillFields(s: Snapshot) {
        filling = true
        timeField.setText(s.time)
        placeField.setText(s.place)
        courseField.setText(s.course)
        countdownField.setText(s.countdown)
        filling = false
    }

    private fun currentSnapshot(): Snapshot = Snapshot(
        time = timeField.text?.toString() ?: "",
        place = placeField.text?.toString() ?: "",
        course = courseField.text?.toString() ?: "",
        countdown = countdownField.text?.toString() ?: "",
    )

    private fun onUserEdited() {
        if (filling) return
        FluidCloud.saveCustom(this, currentSnapshot())
        stateLabel.text = "当前为自定义样例 · 点卡片里的文字可直接修改，点上方按钮恢复课表内容"
        scheduleNotifySync()
    }

    private fun scheduleNotifySync() {
        tickHandler.removeCallbacks(syncNotify)
        tickHandler.postDelayed(syncNotify, 300L)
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

    private fun buildCard() {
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

        timeField = sampleField(
            hint = "--:-- – --:--",
            size = 30f,
            color = Color.WHITE,
            typeface = Ui.MONO_BOLD,
        )
        card.addView(timeField, LinearLayout.LayoutParams(MP, WC))

        placeField = sampleField(
            hint = "-",
            size = 23f,
            color = Color.WHITE,
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL),
            topPad = sdpI(4f),
        )
        card.addView(placeField, LinearLayout.LayoutParams(MP, WC))

        courseField = sampleField(
            hint = "-",
            size = 13f,
            color = Color.parseColor("#9AA0AC"),
            topPad = sdpI(6f),
        )
        card.addView(courseField, LinearLayout.LayoutParams(MP, WC))

        countdownField = sampleField(
            hint = "-",
            size = 21f,
            color = Ui.color(this, R.color.accent),
            typeface = Typeface.create("sans-serif", Typeface.BOLD),
            topPad = sdpI(16f),
        )
        card.addView(countdownField, LinearLayout.LayoutParams(MP, WC))

        cloudBox.addView(card, LinearLayout.LayoutParams(MP, WC))
    }

    /** 外观和原来的大字文本一致，但点进去就能改字（无下划线、无边框的 EditText） */
    private fun sampleField(
        hint: String,
        size: Float,
        color: Int,
        typeface: Typeface? = null,
        topPad: Int = 0,
    ): EditText = EditText(this).apply {
        background = null
        gravity = Gravity.CENTER
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        isSingleLine = true
        textSize = size
        setTextColor(color)
        setHintTextColor(Color.parseColor("#5A606C"))
        this.hint = hint
        includeFontPadding = false
        if (typeface != null) this.typeface = typeface
        setPadding(0, topPad, 0, 0)
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                onUserEdited()
            }
        })
        setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                v.clearFocus()
                val imm = getSystemService(InputMethodManager::class.java)
                imm?.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else {
                false
            }
        }
    }
}

private const val MP = -1
private const val WC = -2
