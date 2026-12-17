package com.example.applicationoneapp.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.util.UUID

/**
 * 智能门锁 BLE 测试台（独立调试面板）。
 *
 * 实测结论：~vTmallLock 能扫到、能连上，但预设特征值 UUID 00002760-...1001 在这批锁上
 * 对不上（厂家批次差异）。所以改成通用测试台：
 * - 连接后枚举全部服务/特征值并落日志
 * - 自动把第一个「可写」特征选为写目标，「切换特征」按钮循环切换
 * - 第一个「可通知」特征自动订阅
 * - 自由 hex 输入框，任意帧随便发；握手/开门按钮打 55AA 帧
 */
class SmartLockActivity : BasePageActivity() {

    companion object {
        // 逆向样本里的 UUID 只做日志标注用，不再做硬匹配
        private val KNOWN_SERVICE_UUID: UUID = UUID.fromString("00002760-08c2-11e1-9073-0e8ac72e1001")
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private val FRAME_HANDSHAKE = hex("55AA0010")
        private val FRAME_UNLOCK = hex("55AAFF0B0000")
        private val FRAME_UNLOCK_V2 = hex("55AAFF0B0001000A")

        private val LOCK_NAME_HINTS = listOf("lock", "door", "锁", "天猫", "tmall", "tm", "智能", "smart")

        // 常用设备持久化键
        private const val PREFS_NAME = "unihub_lock_fav"
        private const val KEY_FAV = "fav_devices"

        /** 常用设备：MAC|名称|UUID逗号列表，分号分隔条目 */
        private fun loadFav(ctx: Context): MutableList<Pair<String, FavDevice>> {
            val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_FAV, "") ?: ""
            if (raw.isBlank()) return mutableListOf()
            return raw.split(";").mapNotNull { part ->
                val i = part.indexOf('|')
                if (i <= 0) null else {
                    val mac = part.substring(0, i)
                    val rest = part.substring(i + 1)
                    // 兼容旧格式（无 UUID 段）：rest 就是名称
                    mac to FavDevice.decode(rest)
                }
            }.toMutableList()
        }

        private fun saveFav(ctx: Context, list: List<Pair<String, FavDevice>>) {
            val raw = list.joinToString(";") { "${it.first}|${it.second.encode()}" }
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_FAV, raw).apply()
        }

        fun hex(s: String): ByteArray {
            val clean = s.replace(" ", "").replace("0x", "").replace("0X", "").uppercase()
            val out = ByteArray(clean.length / 2)
            for (i in out.indices) {
                out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return out
        }

        fun bytesToHex(b: ByteArray?): String {
            if (b == null || b.isEmpty()) return "(空)"
            return b.joinToString("") { "%02X".format(it) }
        }

        /** 合法 hex 归一化成大写返回；空或格式不对返回空串（用于存码） */
        fun validHexOrEmpty(raw: String?): String {
            val clean = raw?.trim().orEmpty()
            return if (clean.length % 2 == 0 && clean.matches(Regex("[0-9a-fA-F]+"))) {
                clean.uppercase()
            } else ""
        }
    }

    private data class AdvEntry(
        val device: BluetoothDevice,
        var name: String?,
        var rssi: Int,
        val uuids: MutableList<String> = mutableListOf(),
    ) {
        val isLockHint: Boolean
            get() {
                val n = (name ?: "").lowercase()
                if (LOCK_NAME_HINTS.any { n.contains(it) }) return true
                return uuids.any { it.contains("2760-08c2-11e1") || it.contains("ffe0") || it.contains("fee7") }
            }
    }

    private val handler = Handler(Looper.getMainLooper())

    private var adapter: BluetoothAdapter? = null
    private var gatt: BluetoothGatt? = null

    /** 写目标（可写特征列表 + 当前下标） */
    private val writableChars = mutableListOf<BluetoothGattCharacteristic>()
    private var targetIndex = 0
    private lateinit var targetLabel: TextView

    private var connectedDevice: BluetoothDevice? = null
    private var scanning = false

    /** 一键开门：目标常用设备 MAC；非空表示「扫描 → 连接 → 开门」流程进行中 */
    private var pendingUnlockMac: String? = null
    private var unlockScanTimeout: Runnable? = null

    private var retryCount = 0
    private var pendingConnectDevice: BluetoothDevice? = null
    private var connectTimeoutRunnable: Runnable? = null

    /** 连上并发现服务后自动发开门帧（一键开门流程的最后一环） */
    private var unlockAfterConnect = false

    /** 一键开门已发起连接：防扫描回调在 post 执行前重复触发 connectWithRetry */
    private var unlockConnecting = false

    /**
     * BLE 同一时刻只允许一个 pending 写；未收到 onCharacteristicWrite 前的帧排队。
     * 连续点「发送」/换码时才不会丢帧、卡死。
     */
    private val pendingWrites = ArrayDeque<Pair<ByteArray, String>>()
    private var writeInFlight = false
    private var writeTimeoutRunnable: Runnable? = null

    /** CCCD 订阅写未回调前不写开门帧（两个 GATT 写不能并发） */
    private var cccdWritePending = false
    private var pendingUnlockFlush = false

    // UI
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var favBox: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var logBox: LinearLayout
    private lateinit var scanBtn: AppCompatTextView
    private lateinit var handshakeBtn: AppCompatTextView
    private lateinit var unlockBtn: AppCompatTextView
    private lateinit var hexInput: AppCompatEditText

    /** 常用设备：MAC → 设备信息（显示名 + 广播特征） */
    private val favDevices = LinkedHashMap<String, FavDevice>()

    /**
     * 常用设备记录：显示名 + 广播 UUID 特征 + 调好的开门码 + 写目标特征。
     * code 是用户实测能开门的 hex 帧，写目标特征是当时选中的可写特征 UUID，
     * 固定设备时一并保存，下次一键开门直接用，不必每次重输/重选。
     */
    private data class FavDevice(
        val name: String,
        val uuids: List<String> = emptyList(),
        val code: String = "",
        val writeUuid: String = "",
    ) {
        /** 序列化为 name|uuid1,uuid2|code|writeUuid；向后兼容 1~2 段的旧格式 */
        fun encode(): String {
            val tag = uuids.filter { it.isNotBlank() }.joinToString(",")
            return listOf(name, tag, code, writeUuid).joinToString("|")
        }

        companion object {
            fun decode(raw: String): FavDevice {
                val parts = raw.split('|', limit = 4)
                val name = parts.getOrNull(0).orEmpty()
                val uuids = parts.getOrNull(1).orEmpty().split(',').filter { it.isNotBlank() }
                return FavDevice(
                    name = name,
                    uuids = uuids,
                    code = parts.getOrNull(2).orEmpty(),
                    writeUuid = parts.getOrNull(3).orEmpty(),
                )
            }
        }
    }
    /** 只显示门锁类设备的开关 */
    private var onlyLock = false

    private val advMap = LinkedHashMap<String, AdvEntry>()
    private val logLines = ArrayDeque<String>()

    private val uiTicker = object : Runnable {
        override fun run() {
            if (scanning) renderScanResults()
            flushLog()
            if (scanning || logLines.isNotEmpty()) handler.postDelayed(this, 500)
            else uiTickerRunning = false
        }
    }
    private var uiTickerRunning = false

    private fun ensureTicker() {
        if (!uiTickerRunning) {
            uiTickerRunning = true
            handler.post(uiTicker)
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) {
            // 一键开门可能是在请求权限前发起的，授权后接着走完整流程
            pendingUnlockMac?.let { beginUnlockFlow(it) } ?: run {
                logUi("权限已授予，开始扫描")
                startScan()
            }
        } else {
            logUi("权限被拒绝，无法扫描 BLE")
            pendingUnlockMac = null
        }
    }

    override fun pageTitle() = "智能门锁"

    override fun pageSubtitle() = "BLE 测试台 · 枚举特征 + 自由发帧"

    override fun buildContent(container: LinearLayout) {
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        adapter = manager.adapter

        // 加载常用设备
        favDevices.clear()
        loadFav(this).forEach { favDevices[it.first] = it.second }

        container.addView(buildStatusCard(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildButtons(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildTargetRow(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildHexRow(), LinearLayout.LayoutParams(MP, WC))

        // 常用设备（置顶，长按附近设备可固定到这里）
        container.addView(buildFavHeader(), LinearLayout.LayoutParams(MP, WC))
        favBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(favBox, LinearLayout.LayoutParams(MP, WC))

        // 附近设备 + 过滤开关
        container.addView(buildNearbyHeader(), LinearLayout.LayoutParams(MP, WC))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("收发日志", top = 20f))
        val logCard = card().apply {
            setPadding(sdpI(16f), sdpI(14f), sdpI(16f), sdpI(14f))
        }
        logBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        logCard.addView(logBox, LinearLayout.LayoutParams(MP, WC))
        container.addView(logCard, LinearLayout.LayoutParams(MP, WC))

        setStatus("未连接", "扫到 ~vTmallLock 就是宿舍门")
        logUi("就绪。连接后自动枚举全部特征值，不预设 UUID")
        renderFavBox()
    }

    override fun onDestroy() {
        stopScan()
        cancelUnlockScanTimeout()
        cancelConnectTimeout()
        unlockAfterConnect = false
        unlockConnecting = false
        pendingUnlockMac = null
        closeGatt()
        super.onDestroy()
    }

    // ------------------------------------------------------------ UI 构建

    private fun buildStatusCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@SmartLockActivity, 0xFF15171C.toInt(), 20f)
        }
        card.addView(TextView(this).apply {
            text = "LOCK · BLE TEST"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })
        statusTitle = TextView(this).apply {
            text = "未连接"
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
            setPadding(0, sdpI(6f), 0, 0)
        }
        card.addView(statusTitle)
        statusSub = TextView(this).apply {
            text = ""
            mono(11f, 0x99FFFFFF.toInt())
            setPadding(0, sdpI(8f), 0, 0)
        }
        card.addView(statusSub)
        return card
    }

    private fun buildButtons(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(14f), 0, 0)
        }
        scanBtn = actionPill("开始扫描") { onScanTap() }
        handshakeBtn = actionPill("握手") { writeFrame(FRAME_HANDSHAKE, "握手") }
        unlockBtn = actionPill("开门 0B") { writeFrame(FRAME_UNLOCK, "开门0B") }
        row.addView(scanBtn, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(handshakeBtn, LinearLayout.LayoutParams(0, WC, 1f).apply { leftMargin = sdpI(8f) })
        row.addView(unlockBtn, LinearLayout.LayoutParams(0, WC, 1f).apply { leftMargin = sdpI(8f) })
        return row
    }

    /** 写目标显示 + 切换 + 开门变体帧 */
    private fun buildTargetRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(12f), 0, 0)
        }
        targetLabel = TextView(this).apply {
            text = "写目标：—"
            mono(11.5f, Pal.ink2(this@SmartLockActivity))
        }
        row.addView(targetLabel, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(actionPill("切换特征") { cycleTarget() }, LinearLayout.LayoutParams(WC, WC))
        row.addView(actionPill("开门0B10") {
            writeFrame(FRAME_UNLOCK_V2, "开门0B10")
        }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(8f) })
        return row
    }

    /** 自由 hex 发送行 */
    private fun buildHexRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(12f), 0, 0)
        }
        hexInput = AppCompatEditText(this).apply {
            hint = "自定义 hex，如 55AAFF0B0000"
            mono(12f, Pal.ink(this@SmartLockActivity))
            setTextColor(Pal.ink(this@SmartLockActivity))
            setHintTextColor(Pal.ink3(this@SmartLockActivity))
            background = Ui.rounded(
                this@SmartLockActivity,
                androidx.core.content.ContextCompat.getColor(context, R.color.card_2), 11f,
                1f, Ui.color(context, R.color.line),
            )
            setPadding(sdpI(12f), sdpI(10f), sdpI(12f), sdpI(10f))
            isSingleLine = true
        }
        row.addView(hexInput, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(actionPill("发送") {
            val text = hexInput.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                logUi("hex 输入为空")
            } else if (text.length % 2 != 0 || !text.matches(Regex("[0-9a-fA-F]+"))) {
                logUi("hex 格式不对：$text")
            } else {
                writeFrame(hex(text), "自定义")
            }
        }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(8f) })
        // 把当前 hex + 写目标存到已连接的常用设备，下次一键开门直接用
        row.addView(actionPill("存码") {
            saveCurrentCodeAsUnlock()
        }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(8f) })
        return row
    }

    private fun actionPill(label: String, onClick: () -> Unit): AppCompatTextView =
        AppCompatTextView(this).apply {
            text = label
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(sdpI(14f), sdpI(11f), sdpI(14f), sdpI(11f))
            isClickable = true
            setOnClickListener { onClick() }
            setTextColor(Pal.ink(this@SmartLockActivity))
            background = Ui.rounded(
                this@SmartLockActivity, android.graphics.Color.TRANSPARENT, 11f, 1.4f,
                Pal.ink(this@SmartLockActivity), withStroke = true,
            )
            pressFeedback(0.96f)
        }

    /** 「常用设备」标题行 */
    private fun buildFavHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(20f), 0, sdpI(9f))
        }
        row.addView(TextView(this).apply {
            text = "常用设备"
            mono(10.5f, Pal.ink3(this@SmartLockActivity))
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(TextView(this).apply {
            text = "长按附近设备可固定 ›"
            mono(9.5f, Pal.ink3(this@SmartLockActivity))
        })
        return row
    }

    /** 「附近设备」标题行 + 只显示门锁开关 */
    private fun buildNearbyHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(20f), 0, sdpI(9f))
        }
        row.addView(TextView(this).apply {
            text = "附近设备"
            mono(10.5f, Pal.ink3(this@SmartLockActivity))
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(TextView(this).apply {
            text = if (onlyLock) "只看门锁 · 开" else "只看门锁 · 关"
            mono(10f, if (onlyLock) 0xFFE8663A.toInt() else Pal.ink3(this@SmartLockActivity))
            setPadding(sdpI(10f), sdpI(4f), sdpI(10f), sdpI(4f))
            background = Ui.rounded(
                this@SmartLockActivity, android.graphics.Color.TRANSPARENT, 999f, 1.2f,
                if (onlyLock) 0xFFE8663A.toInt() else Pal.line(this@SmartLockActivity), withStroke = true,
            )
            isClickable = true
            setOnClickListener {
                onlyLock = !onlyLock
                renderScanResults()
                // 重建这行文字（靠 renderScanResults 前先刷新开关字）
                (this as TextView).text = if (onlyLock) "只看门锁 · 开" else "只看门锁 · 关"
                (this as TextView).setTextColor(if (onlyLock) 0xFFE8663A.toInt() else Pal.ink3(this@SmartLockActivity))
                (this as TextView).background = Ui.rounded(
                    this@SmartLockActivity, android.graphics.Color.TRANSPARENT, 999f, 1.2f,
                    if (onlyLock) 0xFFE8663A.toInt() else Pal.line(this@SmartLockActivity), withStroke = true,
                )
            }
            pressFeedback(0.96f)
        })
        return row
    }

    private fun onScanTap() {
        // 手动操作扫描视为放弃一键开门，清掉自动流程标记
        pendingUnlockMac = null
        unlockAfterConnect = false
        unlockConnecting = false
        cancelUnlockScanTimeout()
        if (!hasPermissions()) {
            requestPermissions()
            return
        }
        if (adapter?.isEnabled != true) {
            logUi("蓝牙未开启，请打开系统蓝牙后重试")
            setStatus("蓝牙未开启", "")
            return
        }
        if (scanning) stopScan() else startScan()
    }

    /**
     * 常用设备一键开门：扫描 → 连上目标 MAC → 发开门帧。
     * 不需要目标已在本次扫描缓存里；扫到后自动停扫、连接，服务就绪后自动发帧。
     */
    @SuppressLint("MissingPermission")
    private fun beginUnlockFlow(mac: String, name: String = favDevices[mac]?.name ?: "常用设备") {
        if (!hasPermissions()) {
            pendingUnlockMac = mac
            requestPermissions()
            return
        }
        if (adapter?.isEnabled != true) {
            logUi("蓝牙未开启，请打开系统蓝牙后重试")
            setStatus("蓝牙未开启", "")
            pendingUnlockMac = null
            return
        }
        pendingUnlockMac = mac
        unlockAfterConnect = false
        unlockConnecting = false
        cancelConnectTimeout()
        closeGatt()
        // 关键：清掉旧连接，否则同一台锁再次开门时扫描回调的
        // connectedDevice?.address != addr 判定为假，永远不触发连接
        connectedDevice = null
        pendingConnectDevice = null
        setStatus("扫描中", "正在寻找「$name」…")
        logUi("一键开门「$name」：开始扫描")
        if (!scanning) startScan()
        scheduleUnlockScanTimeout(mac, name)
    }

    /** 一键开门扫描超时：15 秒没扫到目标就停掉，避免一直扫 */
    private fun scheduleUnlockScanTimeout(mac: String, name: String) {
        unlockScanTimeout?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            if (pendingUnlockMac == mac && !unlockConnecting) {
                logUi("一键开门「$name」：15 秒未扫到，已停止扫描")
                setStatus("未找到设备", "确认门锁在附近并已激活")
                pendingUnlockMac = null
                stopScan()
            }
        }
        unlockScanTimeout = task
        handler.postDelayed(task, 15_000)
    }

    private fun cancelUnlockScanTimeout() {
        unlockScanTimeout?.let { handler.removeCallbacks(it) }
        unlockScanTimeout = null
    }

    private fun hasPermissions(): Boolean {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed += Manifest.permission.BLUETOOTH_SCAN
            needed += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return needed.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            needed += Manifest.permission.BLUETOOTH_SCAN
            needed += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        permissionLauncher.launch(needed.toTypedArray())
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        if (scanning) return
        advMap.clear()
        renderScanResults()
        scanning = true
        scanBtn.text = "停止扫描"
        setStatus("扫描中", "宿舍门锁会标 ⭐")
        logUi("开始扫描…")
        ensureTicker()

        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            logUi("BluetoothLeScanner 不可用")
            scanning = false
            scanBtn.text = "开始扫描"
            return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .build()
        scanner.startScan(null, settings, scanCallback)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        scanBtn.text = "开始扫描"
        adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        logUi("停止扫描")
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val addr = result.device?.address ?: return
            val entry = advMap.getOrPut(addr) {
                AdvEntry(result.device, result.scanRecord?.deviceName, result.rssi)
            }
            result.scanRecord?.deviceName?.let { if (it.isNotBlank()) entry.name = it }
            entry.rssi = result.rssi
            result.scanRecord?.serviceUuids?.forEach { u ->
                val s = u.toString()
                if (!entry.uuids.contains(s)) entry.uuids.add(s)
            }
            // 一键开门：扫到目标常用设备就自动停扫、连接
            // 同步置位 unlockConnecting + 清 pendingUnlockMac，防止扫描高频回调
            // 在 handler.post 执行前重复 post 出多个 connectWithRetry
            if (!unlockConnecting && addr == pendingUnlockMac) {
                unlockConnecting = true
                pendingUnlockMac = null
                val dev = result.device
                val favName = favDevices[addr]?.name ?: "(常用设备)"
                handler.post {
                    cancelUnlockScanTimeout()
                    stopScan()
                    logUi("一键开门：扫到「$favName」，开始连接")
                    unlockAfterConnect = true
                    connectWithRetry(dev)
                }
            }
            ensureTicker()
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(1, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            handler.post {
                scanBtn.text = "开始扫描"
                logUi("扫描失败，错误码 $errorCode")
            }
        }
    }

    private fun renderScanResults() {
        // 过滤：只显示门锁时，把非门锁设备排掉（常用设备里的除外，仍显示在常用区）
        val filtered = advMap.values.filter { !onlyLock || it.isLockHint }
        val sorted = filtered.sortedWith(
            compareByDescending<AdvEntry> { it.isLockHint }.thenByDescending { it.rssi },
        )
        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        if (sorted.isEmpty()) {
            box.addView(TextView(this).apply {
                text = if (onlyLock) "没扫到门锁（关掉「只看门锁」看看）" else "暂无设备"
                mono(12f, Pal.ink3(this@SmartLockActivity))
                setPadding(0, sdpI(12f), 0, sdpI(12f))
            }, LinearLayout.LayoutParams(MP, WC))
        }
        sorted.take(15).forEachIndexed { index, entry ->
            if (index > 0) box.addView(hairline())
            box.addView(deviceRow(entry), LinearLayout.LayoutParams(MP, WC))
        }
        if (sorted.size > 15) {
            box.addView(TextView(this).apply {
                text = "…还有 ${sorted.size - 15} 台（信号弱的已折叠）"
                mono(10.5f, Pal.ink3(this@SmartLockActivity))
                setPadding(0, sdpI(8f), 0, sdpI(8f))
            })
        }
        listBox.removeAllViews()
        listBox.addView(box, LinearLayout.LayoutParams(MP, WC))
    }

    @SuppressLint("MissingPermission")
    private fun deviceRow(entry: AdvEntry): View {
        val star = if (entry.isLockHint) "⭐ " else ""
        val name = entry.name?.takeIf { it.isNotBlank() } ?: "(未知设备)"
        val isFav = favDevices.containsKey(entry.device.address)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(12f), 0, sdpI(12f))
            addView(LinearLayout(this@SmartLockActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@SmartLockActivity).apply {
                    text = "$star$name"
                    textSize = 14.5f
                    setTextColor(
                        if (entry.isLockHint) 0xFFE8663A.toInt() else Pal.ink(this@SmartLockActivity),
                    )
                })
                addView(TextView(this@SmartLockActivity).apply {
                    val uuidTag = if (entry.uuids.isNotEmpty()) {
                        " · ${entry.uuids.firstOrNull()?.takeLast(8) ?: ""}"
                    } else ""
                    text = "${entry.device.address} · ${entry.rssi}dBm$uuidTag"
                    mono(11f, Pal.ink3(this@SmartLockActivity))
                    setPadding(0, sdpI(3f), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, WC, 1f))
            addView(TextView(this@SmartLockActivity).apply {
                text = if (isFav) "开门" else "连接"
                textSize = 12f
                gravity = Gravity.CENTER
                if (isFav) {
                    setTextColor(0xFFFFFFFF.toInt())
                    background = Ui.rounded(this@SmartLockActivity, 0xFFE8663A.toInt(), 11f)
                } else {
                    setTextColor(Pal.ink(this@SmartLockActivity))
                    background = Ui.rounded(
                        this@SmartLockActivity, android.graphics.Color.TRANSPARENT, 11f, 1.4f,
                        Pal.ink(this@SmartLockActivity), withStroke = true,
                    )
                }
                setPadding(sdpI(14f), sdpI(7f), sdpI(14f), sdpI(7f))
                isClickable = true
                setOnClickListener {
                    if (isFav) {
                        beginUnlockFlow(entry.device.address, favDevices[entry.device.address]?.name ?: name)
                    } else {
                        pendingUnlockMac = null
                        stopScan()
                        connectWithRetry(entry.device)
                    }
                }
                pressFeedback(0.96f)
            })
            // 长按整行：加入 / 移出常用
            setOnLongClickListener {
                toggleFavorite(entry)
                true
            }
        }
    }

    /** 长按设备行：加入或移出常用设备 */
    private fun toggleFavorite(entry: AdvEntry) {
        val mac = entry.device.address ?: return
        if (favDevices.containsKey(mac)) {
            favDevices.remove(mac)
            Toast.makeText(this, "已移出常用设备", Toast.LENGTH_SHORT).show()
        } else {
            val name = entry.name?.takeIf { it.isNotBlank() } ?: "门锁"
            // 顺带存下当前调试好的开门码 + 写目标特征，省得每次重输
            val code = validHexOrEmpty(hexInput.text?.toString())
            val writeUuid = writableChars.getOrNull(targetIndex)?.uuid?.toString().orEmpty()
            favDevices[mac] = FavDevice(name, entry.uuids.toList(), code, writeUuid)
            val uuids = entry.uuids
            if (uuids.isNotEmpty()) {
                logUi("已固定「$name」并记录 ${uuids.size} 个广播特征")
            }
            if (code.isNotBlank()) logUi("已保存「$name」的开门码 $code")
            if (writeUuid.isNotBlank()) logUi("已保存「$name」的写目标特征 ${writeUuid.takeLast(8)}")
            Toast.makeText(
                this,
                if (code.isNotBlank()) "已固定并保存开门码" else "已固定「$name」到常用设备",
                Toast.LENGTH_SHORT,
            ).show()
        }
        saveFav(this, favDevices.map { it.key to it.value })
        renderFavBox()
    }

    /**
     * 把当前 hex 输入 + 当前写目标存到已连接的常用设备。
     * 换码后点一下「存码」即可，下次一键开门直接用新码，不用重输。
     */
    private fun saveCurrentCodeAsUnlock() {
        val code = validHexOrEmpty(hexInput.text?.toString())
        if (code.isEmpty()) {
            logUi("存码失败：hex 为空或格式不对")
            Toast.makeText(this, "先输入合法的 hex 开门码", Toast.LENGTH_SHORT).show()
            return
        }
        val mac = connectedDevice?.address
        if (mac == null) {
            logUi("存码失败：还没连接设备")
            Toast.makeText(this, "先连接门锁再存码", Toast.LENGTH_SHORT).show()
            return
        }
        val fav = favDevices[mac]
        if (fav == null) {
            logUi("存码失败：$mac 不是常用设备")
            Toast.makeText(this, "先长按附近设备把它设为常用", Toast.LENGTH_SHORT).show()
            return
        }
        // 当前枚举到的写目标优先；没枚举到就保留原来保存的
        val currentUuid = writableChars.getOrNull(targetIndex)?.uuid?.toString().orEmpty()
        val writeUuid = currentUuid.ifBlank { fav.writeUuid }
        favDevices[mac] = fav.copy(code = code, writeUuid = writeUuid)
        saveFav(this, favDevices.map { it.key to it.value })
        renderFavBox()
        val targetTag = if (writeUuid.isNotBlank()) " · 写目标 ${writeUuid.takeLast(8)}" else ""
        logUi("已为「${fav.name}」保存开门码 $code$targetTag")
        Toast.makeText(this, "开门码已保存，下次一键开门直接用", Toast.LENGTH_SHORT).show()
    }

    /** 渲染常用设备区：离线也显示（点连接会自动先扫描） */
    @SuppressLint("MissingPermission")
    private fun renderFavBox() {
        favBox.removeAllViews()
        if (favDevices.isEmpty()) {
            favBox.addView(TextView(this).apply {
                text = "还没有常用设备，长按「附近设备」里的某台设备即可固定"
                mono(11f, Pal.ink3(this@SmartLockActivity))
                setPadding(sdpI(4f), 0, sdpI(4f), sdpI(8f))
            }, LinearLayout.LayoutParams(MP, WC))
            return
        }
        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        favDevices.entries.forEachIndexed { index, (mac, fav) ->
            val name = fav.name
            if (index > 0) box.addView(hairline())
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, sdpI(12f), 0, sdpI(12f))
                addView(LinearLayout(this@SmartLockActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@SmartLockActivity).apply {
                        text = "⭐ $name"
                        textSize = 14.5f
                        setTextColor(0xFFE8663A.toInt())
                    })
                    addView(TextView(this@SmartLockActivity).apply {
                        val uuidTag = if (fav.uuids.isNotEmpty()) {
                            " · ${fav.uuids.first().takeLast(8)}${if (fav.uuids.size > 1) " +${fav.uuids.size - 1}" else ""}"
                        } else ""
                        text = "$mac$uuidTag"
                        mono(11f, Pal.ink3(this@SmartLockActivity))
                        setPadding(0, sdpI(3f), 0, 0)
                    })
                    if (fav.code.isNotBlank()) {
                        addView(TextView(this@SmartLockActivity).apply {
                            val targetTag = if (fav.writeUuid.isNotBlank()) {
                                " · 目标 ${fav.writeUuid.takeLast(8)}"
                            } else ""
                            text = "开门码 ${fav.code}$targetTag"
                            mono(10f, 0xFFE8663A.toInt())
                            setPadding(0, sdpI(2f), 0, 0)
                        })
                    }
                }, LinearLayout.LayoutParams(0, WC, 1f))
                addView(TextView(this@SmartLockActivity).apply {
                    text = "开门"
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(0xFFFFFFFF.toInt())
                    background = Ui.rounded(this@SmartLockActivity, 0xFFE8663A.toInt(), 11f)
                    setPadding(sdpI(14f), sdpI(7f), sdpI(14f), sdpI(7f))
                    isClickable = true
                    setOnClickListener { beginUnlockFlow(mac, name) }
                    pressFeedback(0.96f)
                })
                setOnLongClickListener {
                    favDevices.remove(mac)
                    saveFav(this@SmartLockActivity, favDevices.map { it.key to it.value })
                    Toast.makeText(this@SmartLockActivity, "已移出常用设备", Toast.LENGTH_SHORT).show()
                    renderFavBox()
                    true
                }
            }
            box.addView(row, LinearLayout.LayoutParams(MP, WC))
        }
        favBox.addView(box, LinearLayout.LayoutParams(MP, WC))
    }

    // ------------------------------------------------------------ 连接 / GATT

    @SuppressLint("MissingPermission")
    private fun connectWithRetry(device: BluetoothDevice) {
        retryCount = 0
        pendingConnectDevice = device
        connectedDevice = device
        setStatus("连接中", device.name ?: device.address ?: "")
        logUi("连接 ${device.name ?: "(未知)"} ${device.address}")
        attemptConnect(device)
    }

    @SuppressLint("MissingPermission")
    private fun attemptConnect(device: BluetoothDevice) {
        cancelConnectTimeout()
        closeGatt()
        gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } else {
            @Suppress("DEPRECATION")
            device.connectGatt(this, false, gattCallback)
        }
        val timeout = Runnable {
            logUi("连接超时（第 ${retryCount + 1} 次）")
            retryAttempt(device)
        }
        connectTimeoutRunnable = timeout
        handler.postDelayed(timeout, 12_000)
    }

    private fun retryAttempt(device: BluetoothDevice) {
        if (retryCount >= 2) {
            logUi("连续 3 次连不上，锁可能在休眠")
            setStatus("连接失败", "稍后再试，或先让锁被激活")
            cancelConnectTimeout()
            unlockAfterConnect = false
            unlockConnecting = false
            pendingUnlockMac = null
            return
        }
        retryCount++
        logUi("重试连接（第 ${retryCount + 1} / 3 次）…")
        attemptConnect(device)
    }

    private fun cancelConnectTimeout() {
        connectTimeoutRunnable?.let { handler.removeCallbacks(it) }
        connectTimeoutRunnable = null
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: Exception) {
            }
        }
        gatt = null
        writableChars.clear()
        targetIndex = 0
        cancelWriteTimeout()
        pendingWrites.clear()
        writeInFlight = false
        cccdWritePending = false
        pendingUnlockFlush = false
    }

    private fun shortUuid(u: UUID): String = u.toString().takeLast(8)

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    logUi("已连接（status=$status），发现服务…")
                    setStatus("已连接", "发现服务中…")
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    logUi("已断开（status=$status）")
                    val dev = pendingConnectDevice
                    if (status != 0 && dev != null && retryCount < 2) {
                        logUi("GATT 错误，自动重试")
                        handler.post { retryAttempt(dev) }
                    } else {
                        handler.post {
                            setStatus("未连接", "连接已断开")
                            writableChars.clear()
                            cancelWriteTimeout()
                            pendingWrites.clear()
                            writeInFlight = false
                            unlockAfterConnect = false
                            unlockConnecting = false
                            pendingUnlockFlush = false
                        }
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                logUi("服务发现失败 status=$status")
                val dev = pendingConnectDevice
                if (dev != null && retryCount < 2) handler.post { retryAttempt(dev) }
                return
            }
            cancelConnectTimeout()
            val services = gatt.services
            logUi("服务发现完成，共 ${services.size} 个服务")
            writableChars.clear()
            var notifyChar: BluetoothGattCharacteristic? = null
            services.forEach { service ->
                val isKnown = service.uuid == KNOWN_SERVICE_UUID
                logUi("服务 ${shortUuid(service.uuid)}${if (isKnown) " ★(逆向样本)" else ""}")
                service.characteristics.forEach { c ->
                    val p = c.properties
                    val flags = buildString {
                        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) append("W")
                        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) append("w")
                        if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) append("N")
                        if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) append("I")
                        if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) append("R")
                    }
                    logUi("  ${shortUuid(c.uuid)} [$flags]")
                    val writable = p and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                        BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    if (writable) writableChars.add(c)
                    if (notifyChar == null &&
                        (p and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                            BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
                    ) notifyChar = c
                }
            }

            if (writableChars.isEmpty()) {
                logUi("没有任何可写特征值——这台设备接不了指令")
                handler.post { setStatus("已连接 · 无可写特征", "可能需要先配对/绑定，或这不是锁") }
                return
            }

            // 订阅通知特征（任意 UUID）。若需写 CCCD，开门帧必须等它回调后再发，
            // 否则两个 GATT 写并发，后一个会被系统丢弃
            cccdWritePending = false
            notifyChar?.let { c ->
                gatt.setCharacteristicNotification(c, true)
                c.getDescriptor(CCCD_UUID)?.let { cccd ->
                    val indicate = (c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                    cccd.setValue(
                        if (indicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
                    )
                    cccdWritePending = true
                    gatt.writeDescriptor(cccd)
                    logUi("已订阅通知特征 ${shortUuid(c.uuid)}（${if (indicate) "indicate" else "notify"}）")
                }
            }

            targetIndex = 0
            handler.post {
                updateTargetLabel()
                setStatus("已连接 · 测试台就绪", "目标特征已选第一个可写项，可发帧")
            }
            logUi("可写特征 ${writableChars.size} 个，默认写第一个；用「切换特征」换目标")

            // 一键开门：扫描 → 连接已完成，发最后一环的开门帧。
            // 若 CCCD 订阅写还在进行，挂起等 onDescriptorWrite 回调再发
            if (unlockAfterConnect) {
                pendingUnlockFlush = true
                handler.post { flushUnlockFrameIfReady() }
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            logUi("← ${bytesToHex(characteristic.value)}")
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            logUi("写 ${shortUuid(characteristic.uuid)} status=$status")
            // 当前帧完成，放行队列下一帧
            cancelWriteTimeout()
            writeInFlight = false
            handler.post { pumpWrite() }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            logUi("写 CCCD status=$status")
            cccdWritePending = false
            // CCCD 写完，开门帧才安全，补发挂起的那一帧
            handler.post { flushUnlockFrameIfReady() }
        }
    }

    // ------------------------------------------------------------ 写帧 / 目标切换

    private fun cycleTarget() {
        if (writableChars.isEmpty()) {
            logUi("还没有可写特征（未连接）")
            return
        }
        targetIndex = (targetIndex + 1) % writableChars.size
        updateTargetLabel()
        val c = writableChars[targetIndex]
        logUi("写目标切到 ${shortUuid(c.uuid)}（第 ${targetIndex + 1}/${writableChars.size} 个）")
    }

    private fun updateTargetLabel() {
        targetLabel.text = if (writableChars.isEmpty()) {
            "写目标：—"
        } else {
            "写目标 ${targetIndex + 1}/${writableChars.size}：${shortUuid(writableChars[targetIndex].uuid)}"
        }
    }

    /** 入队一帧并尝试发送；BLE 同一时刻只允许一个 pending 写 */
    private fun writeFrame(frame: ByteArray, tag: String) {
        if (gatt == null || writableChars.isEmpty()) {
            logUi("未连接或没有可写特征，无法发送「$tag」")
            return
        }
        pendingWrites.addLast(frame to tag)
        pumpWrite()
    }

    /** 串行发送队列：只有上一帧收到回调才发下一帧。换码连点也不会卡死或丢帧 */
    @SuppressLint("MissingPermission")
    private fun pumpWrite() {
        if (writeInFlight || cccdWritePending) return
        val g = gatt
        if (g == null || writableChars.isEmpty()) {
            cancelWriteTimeout()
            pendingWrites.clear()
            writeInFlight = false
            return
        }
        val (frame, tag) = pendingWrites.removeFirstOrNull() ?: return
        val c = writableChars[targetIndex]
        c.value = frame
        writeInFlight = true
        // 3 秒还没回调就强制放行，防止设备不回应导致队列永久卡死
        cancelWriteTimeout()
        val timeout = Runnable {
            if (writeInFlight) {
                logUi("写 $tag 超时未回调，继续下一帧")
                writeInFlight = false
                pumpWrite()
            }
        }
        writeTimeoutRunnable = timeout
        handler.postDelayed(timeout, 3_000)
        val ok = g.writeCharacteristic(c)
        logUi("→ [$tag] ${shortUuid(c.uuid)} ${bytesToHex(frame)} (write=$ok)")
        if (!ok) {
            // 系统直接拒绝，放行下一帧，避免整条队列卡死
            cancelWriteTimeout()
            writeInFlight = false
            handler.post { pumpWrite() }
        }
    }

    private fun cancelWriteTimeout() {
        writeTimeoutRunnable?.let { handler.removeCallbacks(it) }
        writeTimeoutRunnable = null
    }

    /** 一键开门帧：等 CCCD 订阅写完、且连接标记仍在时才发。优先用保存的码/写目标 */
    @SuppressLint("MissingPermission")
    private fun flushUnlockFrameIfReady() {
        if (!pendingUnlockFlush || cccdWritePending) return
        pendingUnlockFlush = false
        if (!unlockAfterConnect) return
        unlockAfterConnect = false
        pendingUnlockMac = null
        unlockConnecting = false
        cancelUnlockScanTimeout()

        // 用保存的写目标特征（如果这台设备枚举到了它）
        val fav = connectedDevice?.address?.let { favDevices[it] }
        val savedUuid = fav?.writeUuid.orEmpty()
        if (savedUuid.isNotBlank()) {
            val idx = writableChars.indexOfFirst { it.uuid.toString() == savedUuid }
            if (idx >= 0) {
                targetIndex = idx
                updateTargetLabel()
                logUi("一键开门：切到保存的写目标 ${savedUuid.takeLast(8)}")
            } else {
                logUi("一键开门：保存的写目标不在这台设备上，用默认第一个")
            }
        }
        // 用保存的开门码，没有就退回默认 55AAFF0B0000
        val savedCode = validHexOrEmpty(fav?.code)
        val frame = if (savedCode.isNotBlank()) hex(savedCode) else FRAME_UNLOCK
        logUi("一键开门：已连接，发送${if (savedCode.isNotBlank()) "保存的" else ""}开门帧 ${bytesToHex(frame)}")
        writeFrame(frame, "一键开门")
        handler.post { setStatus("已开门", "开门帧已发出") }
    }

    // ------------------------------------------------------------ 日志 / 状态

    private fun setStatus(title: String, sub: String) {
        handler.post {
            statusTitle.text = title
            statusSub.text = sub
        }
    }

    private fun logUi(msg: String) {
        logLines.addLast("[$now] $msg")
        if (logLines.size > 300) logLines.removeFirst()
        ensureTicker()
    }

    private val now: String
        get() = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())

    private fun flushLog() {
        if (logLines.isEmpty()) return
        while (logLines.isNotEmpty()) {
            val line = logLines.removeFirst()
            val tv = TextView(this).apply {
                text = line
                mono(11f, Pal.ink2(this@SmartLockActivity))
                setPadding(0, sdpI(2f), 0, sdpI(2f))
            }
            logBox.addView(tv, LinearLayout.LayoutParams(MP, WC))
        }
        while (logBox.childCount > 300) logBox.removeViewAt(0)
        (logBox.parent as? android.view.ViewGroup)?.let { parent ->
            (parent.parent as? android.widget.ScrollView)?.fullScroll(android.view.View.FOCUS_DOWN)
        }
    }
}

private const val MP = -1
private const val WC = -2
