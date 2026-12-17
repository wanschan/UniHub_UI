package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.util.Locale

/**
 * 虚拟定位（VirtualLocation）：基于 Android 自带「模拟位置」API 伪造 GPS。
 *
 * 原理（与 Fake Location 的「开发者模式」一致）：
 *   1. [LocationManager.addTestProvider] 注册一个 mock provider；
 *   2. [LocationManager.setTestProviderLocation] 写入任意经纬度/海拔；
 *   3. 系统把该 provider 上报为最新定位，装了「开发者选项 → 选择模拟位置信息应用
 *      设为 UniHub」后，其他 App 读到的就是这里设定的坐标。
 *
 * 无 root、无注入：纯系统 API。数据本地持久化（SharedPreferences），下次进来自动回填。
 */
class VirtualLocationActivity : BasePageActivity() {

    companion object {
        private const val PROVIDER = LocationManager.GPS_PROVIDER
        private const val PREFS = "unihub_virtual_loc"
        private const val KEY_LAT = "lat"
        private const val KEY_LNG = "lng"
        private const val KEY_ALT = "alt"

        private val DEFAULT_LAT = 38.3135   // 黄骅（默认坐标，可逆）
        private val DEFAULT_LNG = 117.3300
        private const val DEFAULT_ALT = 6.0
    }

    private var lat = DEFAULT_LAT
    private var lng = DEFAULT_LNG
    private var alt = DEFAULT_ALT
    private var active = false

    private lateinit var statusText: TextView
    private lateinit var statusCard: LinearLayout
    private lateinit var latInput: EditText
    private lateinit var lngInput: EditText
    private lateinit var altInput: EditText
    private lateinit var applyBtn: AppCompatTextView
    private lateinit var stopBtn: AppCompatTextView

    override fun pageTitle() = "虚拟定位"

    override fun pageSubtitle(): String =
        if (active) "模拟定位已开启 · provider=$PROVIDER" else "模拟位置 · 本地保存"

    override fun buildContent(container: LinearLayout) {
        loadPrefs()

        container.addView(buildStatusCard(), LinearLayout.LayoutParams(MP, WC))
        container.addView(sectionLabel("坐标", top = 20f))
        container.addView(buildCoordCard(), LinearLayout.LayoutParams(MP, WC))
        container.addView(sectionLabel("常用位置", top = 18f))
        container.addView(buildPresetCard(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildGuideCard(), LinearLayout.LayoutParams(MP, WC))
        refreshUi()
    }

    override fun onPause() {
        super.onPause()
        savePrefs()
    }

    // ------------------------------------------------------------ 持久化

    private fun sp() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadPrefs() {
        val s = sp()
        lat = s.getFloat(KEY_LAT, DEFAULT_LAT.toFloat()).toDouble()
        lng = s.getFloat(KEY_LNG, DEFAULT_LNG.toFloat()).toDouble()
        alt = s.getFloat(KEY_ALT, DEFAULT_ALT.toFloat()).toDouble()
    }

    private fun savePrefs() {
        sp().edit()
            .putFloat(KEY_LAT, lat.toFloat())
            .putFloat(KEY_LNG, lng.toFloat())
            .putFloat(KEY_ALT, alt.toFloat())
            .apply()
    }

    // ------------------------------------------------------------ UI 卡片

    private fun buildStatusCard(): View {
        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@VirtualLocationActivity, 0xFF15171C.toInt(), 20f)
        }
        statusCard.addView(TextView(this).apply {
            text = "MOCK STATUS"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })
        statusText = TextView(this).apply {
            text = "未开启"
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
            setPadding(0, sdpI(8f), 0, 0)
        }
        statusCard.addView(statusText)
        return statusCard
    }

    private fun buildCoordCard(): View {
        val card = card().apply { setPadding(sdpI(18f), sdpI(18f), sdpI(18f), sdpI(18f)) }

        latInput = coordField("纬度 Latitude", "-90 ~ 90")
        lngInput = coordField("经度 Longitude", "-180 ~ 180")
        altInput = coordField("海拔 Altitude (米)", "可留空")

        card.addView(coordRow("纬度", latInput))
        card.addView(hairline())
        card.addView(coordRow("经度", lngInput))
        card.addView(hairline())
        card.addView(coordRow("海拔", altInput))

        applyBtn = AppCompatTextView(this).apply {
            text = "应用此位置"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@VirtualLocationActivity))
            background = Ui.rounded(this@VirtualLocationActivity, Pal.accent(this@VirtualLocationActivity), 12f)
            setPadding(sdpI(16f), sdpI(13f), sdpI(16f), sdpI(13f))
            isClickable = true
            pressFeedback(0.97f)
            setOnClickListener { applyLocation() }
        }
        stopBtn = AppCompatTextView(this).apply {
            text = "停止模拟"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@VirtualLocationActivity))
            background = Ui.rounded(
                this@VirtualLocationActivity, 0x00000000, 12f,
                1.5f, Pal.line(this@VirtualLocationActivity), withStroke = true,
            )
            setPadding(sdpI(16f), sdpI(13f), sdpI(16f), sdpI(13f))
            isClickable = true
            pressFeedback(0.97f)
            setOnClickListener { stopMock() }
        }
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(16f), 0, 0)
        }
        btns.addView(applyBtn, LinearLayout.LayoutParams(0, WC, 1f))
        btns.addView(View(this), LinearLayout.LayoutParams(sdpI(10f), 1))
        btns.addView(stopBtn, LinearLayout.LayoutParams(0, WC, 1f))
        card.addView(btns)
        return card
    }

    private fun coordField(hint: String, sub: String): EditText {
        val field = EditText(this).apply {
            this.hint = "$hint · $sub"
            setHintTextColor(Pal.ink4(this@VirtualLocationActivity))
            setTextColor(Pal.ink(this@VirtualLocationActivity))
            textSize = 15f
            typeface = Ui.MONO
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED
            background = null
            setPadding(0, sdpI(4f), 0, sdpI(4f))
        }
        return field
    }

    private fun coordRow(label: String, field: EditText): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(6f), 0, sdpI(6f))
            addView(TextView(this@VirtualLocationActivity).apply {
                text = label
                textSize = 14f
                setTextColor(Pal.ink2(this@VirtualLocationActivity))
            }, LinearLayout.LayoutParams(sdpI(72f), WC))
            addView(field, LinearLayout.LayoutParams(0, WC, 1f))
        }

    private fun buildPresetCard(): View {
        val card = card().apply { setPadding(sdpI(4f), sdpI(4f), sdpI(4f), sdpI(4f)) }
        val presets = listOf(
            "黄骅校区" to (38.3135 to 117.3300),
            "沧州学院" to (38.3010 to 117.3400),
            "北京天安门" to (39.9087 to 116.3975),
            "上海外滩" to (31.2397 to 121.4900),
        )
        presets.forEachIndexed { index, (name, c) ->
            if (index > 0) card.addView(hairline())
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(16f), sdpI(13f), sdpI(16f), sdpI(13f))
                isClickable = true
                pressFeedback(0.985f)
                setOnClickListener { pickPreset(name, c.first, c.second) }
                addView(LinearLayout(this@VirtualLocationActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@VirtualLocationActivity).apply {
                        text = name
                        textSize = 14.5f
                        setTextColor(Pal.ink(this@VirtualLocationActivity))
                    })
                    addView(TextView(this@VirtualLocationActivity).apply {
                        text = String.format(Locale.US, "%.5f, %.5f", c.first, c.second)
                        mono(10.5f, Pal.ink3(this@VirtualLocationActivity))
                        setPadding(0, sdpI(3f), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, WC, 1f))
                addView(TextView(this@VirtualLocationActivity).apply {
                    text = "设为当前位置"
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setTextColor(Pal.onInk(this@VirtualLocationActivity))
                    background = Ui.rounded(this@VirtualLocationActivity, Pal.ink(this@VirtualLocationActivity), 9f)
                    setPadding(sdpI(12f), sdpI(7f), sdpI(12f), sdpI(7f))
                })
            }, LinearLayout.LayoutParams(MP, WC))
        }
        return card
    }

    private fun buildGuideCard(): View {
        val card = card().apply { setPadding(sdpI(18f), sdpI(16f), sdpI(18f), sdpI(16f)) }
        card.addView(TextView(this).apply {
            text = "首次使用前设置一次"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@VirtualLocationActivity))
        })
        card.addView(TextView(this).apply {
            text = "1. 打开「设置 → 开发者选项 → 选择模拟位置信息应用」\n2. 选 UniHub\n3. 回到这里填入坐标，点「应用此位置」\n\n无需 root，纯系统 API。其他 App 读到的定位即为这里设定的坐标。"
            textSize = 12.5f
            setTextColor(Pal.ink3(this@VirtualLocationActivity))
            setLineSpacing(0f, 1.6f)
            setPadding(0, sdpI(10f), 0, 0)
        })
        card.addView(AppCompatTextView(this).apply {
            text = "打开开发者选项"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@VirtualLocationActivity))
            background = Ui.rounded(this@VirtualLocationActivity, Pal.accent(this@VirtualLocationActivity), 11f)
            setPadding(sdpI(18f), sdpI(11f), sdpI(18f), sdpI(11f))
            isClickable = true
            pressFeedback(0.97f)
            setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                } catch (_: Exception) {
                    toast("无法打开开发者选项，请手动进入系统设置")
                }
            }
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(14f) })
        return card
    }

    // ------------------------------------------------------------ mock 逻辑

    private fun pickPreset(name: String, la: Double, lo: Double) {
        lat = la
        lng = lo
        latInput.setText(String.format(Locale.US, "%.5f", lat))
        lngInput.setText(String.format(Locale.US, "%.5f", lng))
        toast("已填入「$name」坐标")
        applyLocation()
    }

    @SuppressLint("MissingPermission")
    private fun applyLocation() {
        val la = latInput.text.toString().toDoubleOrNull()
        val lo = lngInput.text.toString().toDoubleOrNull()
        val al = altInput.text.toString().toDoubleOrNull() ?: 0.0
        if (la == null || lo == null) {
            toast("请填写有效的经纬度")
            return
        }
        if (la !in -90.0..90.0 || lo !in -180.0..180.0) {
            toast("经纬度超出范围")
            return
        }
        lat = la; lng = lo; alt = al

        val mgr = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val result = try {
            ensureTestProvider(mgr)
            val loc = Location(PROVIDER).apply {
                this.latitude = lat
                this.longitude = lng
                this.altitude = alt
                this.time = System.currentTimeMillis()
                this.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                this.accuracy = 5f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    this.verticalAccuracyMeters = 5f
                }
                this.speed = 0f
                this.bearing = 0f
            }
            mgr.setTestProviderLocation(PROVIDER, loc)
            active = true
            ""
        } catch (e: SecurityException) {
            "err:需要授予「模拟位置」权限，或系统未把 UniHub 设为模拟位置应用"
        } catch (e: IllegalArgumentException) {
            "err:${e.message ?: "参数不合法"}"
        } catch (e: Exception) {
            "err:${e.message ?: "设置失败"}"
        }
        savePrefs()
        refreshUi()
        if (result.startsWith("err:")) toast(result.removePrefix("err:"))
        else toast(String.format(Locale.US, "已定位到 %.5f, %.5f", lat, lng))
    }

    @SuppressLint("MissingPermission")
    private fun ensureTestProvider(mgr: LocationManager) {
        // GPS_PROVIDER 是系统内置 provider，getProvider() 永远非 null，
        // 不能用「不存在才添加」判断。只有把本 App 设为「模拟位置信息应用」后，
        // addTestProvider 才被系统允许接管这个 provider，否则抛 SecurityException。
        // 已添加过（重复调用）会抛 IllegalArgumentException，视为成功继续。
        try {
            mgr.addTestProvider(
                PROVIDER,
                false,   // requiresNetwork
                false,   // requiresSatellite
                true,    // requiresCell
                false,   // hasMonetaryCost
                true,    // supportsAltitude
                true,    // supportsSpeed
                true,    // supportsBearing
                1,       // powerRequirement: POWER_LOW
                1,       // accuracy: ACCURACY_FINE
            )
        } catch (e: IllegalArgumentException) {
            // provider 已经是测试 provider（上次运行添加的），继续复用
        }
        @Suppress("DEPRECATION")
        mgr.setTestProviderEnabled(PROVIDER, true)
    }

    @SuppressLint("MissingPermission")
    private fun stopMock() {
        val mgr = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            mgr.removeTestProvider(PROVIDER)
        } catch (_: Exception) {
        }
        active = false
        refreshUi()
        toast("已停止模拟定位")
    }

    private fun refreshUi() {
        statusText.text = if (active) {
            String.format(Locale.US, "%.5f, %.5f", lat, lng)
        } else "未开启"
        val color = if (active) 0xFF4CD07D.toInt() else 0x99FFFFFF.toInt()
        statusText.setTextColor(color)
        if (::latInput.isInitialized) {
            latInput.setText(String.format(Locale.US, "%.5f", lat))
            lngInput.setText(String.format(Locale.US, "%.5f", lng))
            altInput.setText(String.format(Locale.US, "%.1f", alt))
        }
        stopBtn.visibility = if (active) View.VISIBLE else View.GONE
    }
}

private const val MP = -1
private const val WC = -2
