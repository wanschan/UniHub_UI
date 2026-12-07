package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.CirclesApi
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 动态详情页：点进单条动态后展示完整内容、多图、点赞，以及
 * 本人可删除 / 他人可举报的底部操作。
 */
class PostDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_POST = "post_json"
        const val RESULT_CHANGED = 2001
        const val RESULT_DELETED = 2002
    }

    private val dark get() = ThemePrefs.isDark(this)

    private val avatarPalette = listOf(
        R.color.tint_blue_bg to R.color.tint_blue_fg,
        R.color.tint_rose_bg to R.color.tint_rose_fg,
        R.color.tint_clay_bg to R.color.tint_clay_fg,
        R.color.tint_sand_bg to R.color.tint_sand_fg,
        R.color.tint_purple_bg to R.color.tint_purple_fg,
        R.color.tint_sage_bg to R.color.tint_sage_fg,
    )

    private val circleColors = mapOf(
        "考研互助" to (R.color.tint_blue_bg to R.color.tint_blue_fg),
        "二手书市" to (R.color.tint_sand_bg to R.color.tint_sand_fg),
        "美食探店" to (R.color.tint_clay_bg to R.color.tint_clay_fg),
        "电竞开黑" to (R.color.tint_sage_bg to R.color.tint_sage_fg),
    )

    private var post: CirclesApi.RemotePost? = null
    private var liked = false
    private var likeCount = 0
    private lateinit var likeView: TextView
    private lateinit var actionBox: LinearLayout

    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)

        post = parsePost(intent.getStringExtra(EXTRA_POST))
        likeCount = post?.likeCount ?: 0

        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@PostDetailActivity)) }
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

        column.addView(buildActions(), LinearLayout.LayoutParams(MP, WC))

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

    private fun parsePost(json: String?): CirclesApi.RemotePost? {
        if (json.isNullOrBlank()) return null
        return try {
            val o = JSONObject(json)
            val imgs = ArrayList<String>()
            val arr = o.optJSONArray("images") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val u = arr.optString(i)
                if (u.isNotBlank()) imgs.add(u)
            }
            CirclesApi.RemotePost(
                id = o.optLong("id"),
                circle = o.optString("circle"),
                authorName = o.optString("authorName"),
                ownerId = o.optString("ownerId"),
                content = o.optString("content"),
                images = imgs,
                likeCount = o.optInt("likeCount"),
                commentCount = o.optInt("commentCount"),
                createdAt = o.optString("createdAt"),
            )
        } catch (e: Exception) {
            null
        }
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
            setTextColor(Pal.ink(this@PostDetailActivity))
            background = Ui.rounded(
                this@PostDetailActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@PostDetailActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "返回"
            setOnClickListener { finish() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        bar.addView(TextView(this).apply {
            text = "动态详情"
            textSize = 19f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@PostDetailActivity))
            setPadding(sdpI(14f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        return bar
    }

    private fun buildBody(body: LinearLayout) {
        val p = post ?: run {
            body.addView(TextView(this).apply {
                text = "动态不存在或已被删除"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Pal.ink3(this@PostDetailActivity))
                setPadding(0, sdpI(40f), 0, 0)
            }, LinearLayout.LayoutParams(MP, WC))
            return
        }
        val circle = circleColors[p.circle] ?: circleColors.values.first()
        val avatar = avatarPalette[(p.ownerId.hashCode() and Int.MAX_VALUE) % avatarPalette.size]

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(16f), sdpI(16f), sdpI(16f), sdpI(16f))
            background = Ui.rounded(this@PostDetailActivity, Pal.card(this@PostDetailActivity), 18f)
        }
        body.addView(card, LinearLayout.LayoutParams(MP, WC))

        // 作者行
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = p.authorName.ifBlank { "?" }.take(1)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@PostDetailActivity, avatar.second))
            background = Ui.oval(Ui.color(this@PostDetailActivity, avatar.first))
        }, LinearLayout.LayoutParams(sdpI(42f), sdpI(42f)))
        top.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(12f), 0, 0, 0)
            addView(TextView(this@PostDetailActivity).apply {
                text = p.authorName.ifBlank { "同学" }
                textSize = 15.5f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Pal.ink(this@PostDetailActivity))
            })
            addView(TextView(this@PostDetailActivity).apply {
                text = fullTime(p.createdAt)
                mono(10.5f)
                setTextColor(Pal.ink3(this@PostDetailActivity))
                setPadding(0, sdpI(3f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))
        card.addView(top, LinearLayout.LayoutParams(MP, WC))

        // 圈子标签
        card.addView(TextView(this).apply {
            text = p.circle
            textSize = 11f
            setPadding(sdpI(9f), sdpI(5f), sdpI(9f), sdpI(5f))
            setTextColor(Ui.color(this@PostDetailActivity, circle.second))
            background = Ui.rounded(this@PostDetailActivity, Ui.color(this@PostDetailActivity, circle.first), 999f)
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(14f) })

        // 正文
        card.addView(TextView(this).apply {
            text = p.content
            textSize = 16f
            setTextColor(Pal.ink(this@PostDetailActivity))
            setLineSpacing(0f, 1.6f)
            setPadding(0, sdpI(12f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        // 图片
        if (p.images.isNotEmpty()) {
            p.images.forEach { url ->
                val box = FrameLayout(this).apply {
                    background = Ui.rounded(this@PostDetailActivity, Ui.color(this@PostDetailActivity, R.color.seg_track), 14f)
                }
                val img = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                box.addView(img, FrameLayout.LayoutParams(MP, MP))
                card.addView(box, LinearLayout.LayoutParams(MP, sdpI(220f)).apply { topMargin = sdpI(12f) })
                loadImage(url, img)
            }
        }

        // 点赞
        liked = false
        likeView = TextView(this).apply {
            text = "♡ $likeCount"
            mono(12f)
            setTextColor(Pal.ink3(this@PostDetailActivity))
            setPadding(sdpI(14f), sdpI(8f), sdpI(14f), sdpI(8f))
            isClickable = true
            setOnClickListener { toggleLike() }
            pressFeedback(0.9f)
        }
        card.addView(likeView, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(12f) })
    }

    private fun buildActions(): View {
        actionBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(sdpI(20f), sdpI(8f), sdpI(20f), sdpI(12f))
        }
        val p = post ?: return actionBox
        val isMine = p.ownerId == (AuthStore.email(this).ifBlank { "anonymous" })
        if (isMine) {
            actionBox.addView(actionBtn("删除", true) { confirmDelete() }, LinearLayout.LayoutParams(MP, WC))
        } else {
            actionBox.addView(actionBtn("举报", false) { toast("已收到举报，我们会尽快处理") }, LinearLayout.LayoutParams(MP, WC))
        }
        return actionBox
    }

    private fun actionBtn(label: String, destructive: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14.5f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            setTextColor(
                if (destructive) Ui.color(this@PostDetailActivity, R.color.tint_clay_fg)
                else Pal.ink(this@PostDetailActivity),
            )
            background = Ui.rounded(
                this@PostDetailActivity,
                if (destructive) Ui.color(this@PostDetailActivity, R.color.tint_clay_bg)
                else Ui.color(this@PostDetailActivity, R.color.seg_track),
                999f,
            )
            isClickable = true
            setOnClickListener { onClick() }
            pressFeedback(0.96f)
        }

    private fun confirmDelete() {
        val p = post ?: return
        android.app.AlertDialog.Builder(this)
            .setTitle("删除动态")
            .setMessage("删除后不可恢复，确定要删除这条动态吗？")
            .setPositiveButton("删除") { _, _ -> doDelete() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doDelete() {
        val p = post ?: return
        toast("删除中…")
        executor.execute {
            try {
                val ownerId = AuthStore.email(this).ifBlank { "anonymous" }
                CirclesApi.delete(p.id, ownerId)
                runOnUiThread {
                    setResult(RESULT_DELETED)
                    toast("已删除")
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread { toast("删除失败：${e.message}") }
            }
        }
    }

    private fun toggleLike() {
        val p = post ?: return
        if (!AuthStore.isLoggedIn(this)) {
            toast("请先登录")
            return
        }
        val target = !liked
        val ownerId = AuthStore.email(this).ifBlank { "anonymous" }
        liked = target
        likeCount = if (target) likeCount + 1 else (likeCount - 1).coerceAtLeast(0)
        refreshLike()
        executor.execute {
            try {
                val n = CirclesApi.like(p.id, ownerId, target)
                runOnUiThread {
                    likeCount = n
                    liked = target
                    refreshLike()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    liked = !target
                    likeCount = if (target) (likeCount - 1).coerceAtLeast(0) else likeCount + 1
                    refreshLike()
                    toast("操作失败：${e.message}")
                }
            }
        }
    }

    private fun refreshLike() {
        if (!::likeView.isInitialized) return
        likeView.text = if (liked) "♥ $likeCount" else "♡ $likeCount"
        likeView.setTextColor(if (liked) Ui.color(this, R.color.accent) else Pal.ink3(this))
    }

    private fun loadImage(url: String, target: ImageView) {
        executor.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = true
                val bmp = BitmapFactory.decodeStream(conn.inputStream)
                conn.disconnect()
                if (bmp != null) target.post { target.setImageBitmap(bmp) }
            } catch (e: Exception) {
                // 静默降级
            }
        }
    }

    private fun fullTime(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            val t = fmt.parse(iso.substringBefore('.').replace("Z", "")) ?: return ""
            SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(t)
        } catch (e: Exception) {
            ""
        }
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}

private const val MP = -1
private const val WC = -2
