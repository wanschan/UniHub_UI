package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.CirclesApi
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * 发布动态页：从底部抽出，支持选圈子、写文字、传图（最多 9 张）。
 * 发布成功后带结果返回圈子页，由圈子页刷新。
 */
@SuppressLint("ViewConstructor")
class ComposePostActivity : AppCompatActivity() {

    companion object {
        const val RESULT_PUBLISHED = 1001
    }

    private val dark get() = ThemePrefs.isDark(this)

    private val circles = listOf(
        "考研互助", "二手书市", "美食探店", "电竞开黑",
    )

    // 已选图片的 URI（用于预览），上传时转 base64
    private val pickedUris = mutableListOf<Uri>()
    private lateinit var input: EditText
    private lateinit var thumbGrid: LinearLayout
    private lateinit var addTile: LinearLayout
    private lateinit var publishBtn: TextView
    private var chosen = "考研互助"
    private var submitting = false

    private val executor = Executors.newSingleThreadExecutor()

    private val pickImages = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        val remaining = 9 - pickedUris.size
        val toAdd = uris.take(remaining)
        pickedUris.addAll(toAdd)
        renderThumbs()
        if (uris.size > remaining) toast("最多 9 张，已忽略多余图片")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        // 底部抽出动画由 MainActivity 在 startActivity 后调用 overridePendingTransition 控制

        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@ComposePostActivity)) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MP, MP))

        column.addView(buildHeader(), LinearLayout.LayoutParams(MP, WC))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        column.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(8f), sdpI(20f), sdpI(16f))
        }
        scroll.addView(body, LinearLayout.LayoutParams(MP, WC))

        buildBody(body)

        column.addView(buildFooter(), LinearLayout.LayoutParams(MP, WC))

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

    private fun buildHeader(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(10f))
        }
        bar.addView(TextView(this).apply {
            text = "✕"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@ComposePostActivity))
            background = Ui.rounded(
                this@ComposePostActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@ComposePostActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "关闭"
            setOnClickListener { finish() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        bar.addView(TextView(this).apply {
            text = "发布动态"
            textSize = 19f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@ComposePostActivity))
            setPadding(sdpI(14f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        return bar
    }

    private fun buildBody(body: LinearLayout) {
        // 圈子选择
        body.addView(section("选择圈子"), LinearLayout.LayoutParams(MP, WC))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipViews = mutableListOf<TextView>()
        circles.forEach { c ->
            val chip = TextView(this).apply {
                text = c
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(sdpI(13f), sdpI(7f), sdpI(13f), sdpI(7f))
                isClickable = true
                setOnClickListener {
                    chosen = c
                    chipViews.forEach { cv ->
                        val on = cv.text == chosen
                        cv.background = if (on) Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 999f)
                        else Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 999f)
                        cv.setTextColor(if (on) Pal.onInk(this@ComposePostActivity) else Pal.ink2(this@ComposePostActivity))
                    }
                }
                pressFeedback(0.94f)
            }
            chipViews.add(chip)
            chips.addView(chip, LinearLayout.LayoutParams(WC, WC).apply {
                rightMargin = sdpI(8f)
            })
        }
        // 默认选中第一个
        chipViews.firstOrNull()?.callOnClick()
        body.addView(chips, LinearLayout.LayoutParams(MP, WC))

        // 文字输入
        body.addView(section("正文", top = 22f), LinearLayout.LayoutParams(MP, WC))
        input = EditText(this).apply {
            hint = "分享你在校园里的新鲜事…"
            textSize = 15f
            minLines = 6
            gravity = Gravity.TOP
            setTextColor(Pal.ink(this@ComposePostActivity))
            setHintTextColor(Ui.color(this@ComposePostActivity, R.color.ink_4))
            background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 14f)
            setPadding(sdpI(14f), sdpI(14f), sdpI(14f), sdpI(14f))
        }
        body.addView(input, LinearLayout.LayoutParams(MP, WC))

        // 图片
        body.addView(section("图片（最多 9 张）", top = 22f), LinearLayout.LayoutParams(MP, WC))
        thumbGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(thumbGrid, LinearLayout.LayoutParams(MP, WC))
        renderThumbs()
    }

    private fun buildFooter(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(20f), sdpI(10f), sdpI(20f), sdpI(10f))
        }
        publishBtn = TextView(this).apply {
            text = "发布"
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.onInk(this@ComposePostActivity))
            background = Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 999f)
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            isClickable = true
            setOnClickListener { submit() }
            pressFeedback(0.96f)
        }
        bar.addView(publishBtn, LinearLayout.LayoutParams(MP, WC))
        return bar
    }

    private fun section(text: String, top: Float = 0f): TextView = TextView(this).apply {
        this.text = text
        mono(10.5f)
        letterSpacing = 0.12f
        setTextColor(Pal.ink3(this@ComposePostActivity))
        setPadding(0, sdpI(top), 0, sdpI(9f))
    }

    private fun renderThumbs() {
        thumbGrid.removeAllViews()
        val cols = 3
        val tile = sdpI(100f)
        val gap = sdpI(8f)

        pickedUris.chunked(cols).forEach { rowUris ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowUris.forEach { uri ->
                val box = FrameLayout(this)
                val img = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageURI(uri)
                }
                box.addView(img, FrameLayout.LayoutParams(tile, tile))
                // 删除角标
                val idx = pickedUris.indexOf(uri)
                box.addView(TextView(this).apply {
                    text = "✕"
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = Ui.oval(Color.argb(160, 0, 0, 0))
                    isClickable = true
                    setOnClickListener {
                        pickedUris.removeAt(pickedUris.indexOf(uri))
                        renderThumbs()
                    }
                }, FrameLayout.LayoutParams(sdpI(24f), sdpI(24f)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    setMargins(0, sdpI(4f), sdpI(4f), 0)
                })
                row.addView(box, LinearLayout.LayoutParams(tile, tile).apply {
                    rightMargin = gap
                })
            }
            // 未满一行且还有空位，补「添加」块
            if (rowUris.size < cols && pickedUris.size < 9) {
                row.addView(makeAddTile(), LinearLayout.LayoutParams(tile, tile))
            }
            thumbGrid.addView(row, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = gap })
        }
        // 完全没有图片，只显示一个「添加」块
        if (pickedUris.isEmpty()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(makeAddTile(), LinearLayout.LayoutParams(tile, tile))
            thumbGrid.addView(row, LinearLayout.LayoutParams(MP, WC))
        }
    }

    private fun makeAddTile(): View {
        val box = FrameLayout(this).apply {
            background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            isClickable = true
            setOnClickListener { pickImages.launch("image/*") }
            pressFeedback(0.94f)
        }
        box.addView(TextView(this).apply {
            text = "＋"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink3(this@ComposePostActivity))
        }, FrameLayout.LayoutParams(MP, MP).apply { gravity = Gravity.CENTER })
        return box
    }

    private fun submit() {
        if (submitting) return
        val text = input.text.toString().trim()
        if (text.isEmpty()) {
            toast("写点什么再发布")
            return
        }
        if (!AuthStore.isLoggedIn(this)) {
            toast("请先登录")
            return
        }
        submitting = true
        publishBtn.text = "发布中…"
        publishBtn.isClickable = false

        executor.execute {
            try {
                // 上传图片
                val urls = ArrayList<String>(pickedUris.size)
                pickedUris.forEach { uri ->
                    val (base64, mime) = uriToBase64(uri)
                    val url = CirclesApi.uploadImage(base64, mime, "pic")
                    urls.add(url)
                }
                val ownerId = AuthStore.email(this).ifBlank { "anonymous" }
                val name = AuthStore.displayName(this).ifBlank { AuthStore.email(this).substringBefore('@') }
                CirclesApi.publish(chosen, text, name, ownerId, urls)
                runOnUiThread {
                    submitting = false
                    setResult(RESULT_PUBLISHED)
                    toast("已发布到「$chosen」")
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    submitting = false
                    publishBtn.text = "发布"
                    publishBtn.isClickable = true
                    toast("发布失败：${e.message}")
                }
            }
        }
    }

    private fun uriToBase64(uri: Uri): Pair<String, String> {
        val stream = contentResolver.openInputStream(uri)
            ?: throw RuntimeException("无法读取图片")
        val bmp = BitmapFactory.decodeStream(stream)
        stream.close()
        if (bmp == null) throw RuntimeException("图片解码失败")
        // 压缩到合理尺寸，避免 base64 过大
        val maxW = 1600
        val scaled = if (bmp.width > maxW) {
            val h = (bmp.height.toFloat() * maxW / bmp.width).toInt()
            Bitmap.createScaledBitmap(bmp, maxW, h, true)
        } else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        val mime = contentResolver.getType(uri) ?: "image/jpeg"
        return Pair(android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP), mime)
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}

private const val MP = -1
private const val WC = -2
