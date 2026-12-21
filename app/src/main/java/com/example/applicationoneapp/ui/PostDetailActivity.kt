package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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
import com.example.applicationoneapp.data.LibraryStore
import com.example.applicationoneapp.data.PlaceStore
import com.example.applicationoneapp.ui.widget.AvatarView
import com.example.applicationoneapp.ui.widget.placeChip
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

    private val circleColors = mapOf(
        "学习互助" to (R.color.tint_blue_bg to R.color.tint_blue_fg),
        "考研互助" to (R.color.tint_blue_bg to R.color.tint_blue_fg),
        "二手书市" to (R.color.tint_sand_bg to R.color.tint_sand_fg),
        "美食探店" to (R.color.tint_clay_bg to R.color.tint_clay_fg),
        "电竞开黑" to (R.color.tint_sage_bg to R.color.tint_sage_fg),
    )

    private var post: CirclesApi.RemotePost? = null
    private var liked = false
    private var likeCount = 0
    private lateinit var likeView: LinearLayout
    private lateinit var likeIcon: ImageView
    private lateinit var likeCountView: TextView
    private lateinit var actionBox: LinearLayout

    /** 全屏看图层；非空表示正在看图，返回键优先关它而不是退出详情页 */
    private var fullScreenOverlay: View? = null
    private lateinit var imageBackCallback: androidx.activity.OnBackPressedCallback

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

        // 看图遮罩打开时，返回键先关遮罩（而不是退出详情页）
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { closeFullScreen() }
        }.also { imageBackCallback = it })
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
                circle = CirclesApi.normalizeCircle(o.optString("circle")),
                authorName = o.optString("authorName"),
                ownerId = o.optString("ownerId"),
                content = o.optString("content"),
                images = imgs,
                likeCount = o.optInt("likeCount"),
                commentCount = o.optInt("commentCount"),
                createdAt = o.optString("createdAt"),
                likedByMe = o.optBoolean("likedByMe"),
                authorAvatar = o.optString("authorAvatar"),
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

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(16f), sdpI(16f), sdpI(16f), sdpI(16f))
            background = Ui.rounded(this@PostDetailActivity, Pal.card(this@PostDetailActivity), 18f)
        }
        body.addView(card, LinearLayout.LayoutParams(MP, WC))

        // 作者行：点头像 / 昵称进入发帖人主页
        val authorBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setOnClickListener { openAuthor(p) }
            pressFeedback(0.95f)
        }
        card.addView(authorBox, LinearLayout.LayoutParams(MP, WC))
        authorBox.addView(AvatarView(this).apply {
            bind(p.ownerId, p.authorName, p.authorAvatar, 15f)
        }, LinearLayout.LayoutParams(sdpI(42f), sdpI(42f)))
        authorBox.addView(LinearLayout(this).apply {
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
        authorBox.addView(TextView(this).apply {
            text = "主页 ›"
            textSize = 11f
            setTextColor(Pal.ink3(this@PostDetailActivity))
            setPadding(sdpI(6f), sdpI(4f), 0, sdpI(4f))
        })

        // 圈子标签
        card.addView(TextView(this).apply {
            text = p.circle
            textSize = 11f
            setPadding(sdpI(9f), sdpI(5f), sdpI(9f), sdpI(5f))
            setTextColor(Ui.color(this@PostDetailActivity, circle.second))
            background = Ui.rounded(this@PostDetailActivity, Ui.color(this@PostDetailActivity, circle.first), 999f)
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(14f) })

        // 正文
        val linked = LibraryStore.splitLink(p.content)
        val placed = PlaceStore.splitPlace(linked.body)
        card.addView(TextView(this).apply {
            text = placed.body
            textSize = 16f
            setTextColor(Pal.ink(this@PostDetailActivity))
            setLineSpacing(0f, 1.6f)
            setPadding(0, sdpI(12f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        // 地点标签
        if (placed.place.isNotEmpty()) {
            card.addView(placeChip(this, placed.place), LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(12f) })
        }

        // 关联的资料库资料
        if (linked.itemId.isNotEmpty()) {
            card.addView(
                linkedCard(linked.itemId, linked.itemTitle),
                LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(12f) },
            )
        }

        // 图片：多图横排叠加（选中居中放大提亮、两侧缩小压暗），点图放大全屏
        if (p.images.isNotEmpty()) {
            val strip = PhotoStripView(this, p.images) { url -> showFullScreen(p.images, p.images.indexOf(url)) }
            card.addView(strip, LinearLayout.LayoutParams(MP, sdpI(190f)).apply { topMargin = sdpI(12f) })
        }

        // 点赞：爱心图标 + 数字（进来就按服务端返回的 likedByMe 显示）
        liked = p.likedByMe
        likeView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(14f), sdpI(8f), sdpI(14f), sdpI(8f))
            isClickable = true
            setOnClickListener { toggleLike() }
            pressFeedback(0.9f)
        }
        likeIcon = ImageView(this).apply {
            setImageResource(if (liked) R.drawable.ic_like_on else R.drawable.ic_like_off)
        }
        likeView.addView(likeIcon, LinearLayout.LayoutParams(sdpI(18f), sdpI(18f)))
        likeCountView = TextView(this).apply {
            text = "$likeCount"
            mono(12f)
            setTextColor(if (liked) Ui.color(this@PostDetailActivity, R.color.accent) else Pal.ink3(this@PostDetailActivity))
            setPadding(sdpI(6f), 0, 0, 0)
        }
        likeView.addView(likeCountView)
        card.addView(likeView, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(12f) })
    }

    /** 关联的资料库资料卡片：点击带 openId 跳资料库，直接打开对应资料详情 */
    private fun linkedCard(itemId: String, itemTitle: String): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(12f), sdpI(10f), sdpI(12f), sdpI(10f))
            background = Ui.rounded(this@PostDetailActivity, Ui.color(this@PostDetailActivity, R.color.seg_track), 12f)
            isClickable = true
            setOnClickListener { openLibrary(itemId) }
            pressFeedback(0.97f)

            addView(TextView(this@PostDetailActivity).apply {
                text = "资料"
                textSize = 10.5f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(this@PostDetailActivity))
                background = Ui.rounded(this@PostDetailActivity, Pal.ink(this@PostDetailActivity), 10f)
            }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

            val col = LinearLayout(this@PostDetailActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sdpI(10f), 0, 0, 0)
            }
            col.addView(TextView(this@PostDetailActivity).apply {
                text = "《$itemTitle》"
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@PostDetailActivity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(this@PostDetailActivity).apply {
                text = "资料库 · 点击查看资料详情"
                textSize = 10.5f
                setTextColor(Pal.ink3(this@PostDetailActivity))
                setPadding(0, sdpI(3f), 0, 0)
            })
            addView(col, LinearLayout.LayoutParams(0, WC, 1f))

            addView(TextView(this@PostDetailActivity).apply {
                text = "→"
                textSize = 15f
                setTextColor(Pal.ink3(this@PostDetailActivity))
            }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(6f) })
        }
    }

    private fun openLibrary(id: String) {
        startActivity(Intent(this, LibraryActivity::class.java).apply {
            putExtra(LibraryActivity.EXTRA_OPEN_ID, id)
        })
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    /** 点头像 / 昵称进入发帖人主页 */
    private fun openAuthor(p: CirclesApi.RemotePost) {
        startActivity(Intent(this, UserProfileActivity::class.java).apply {
            putExtra(UserProfileActivity.EXTRA_OWNER_ID, p.ownerId)
            putExtra(UserProfileActivity.EXTRA_AUTHOR_NAME, p.authorName)
            putExtra(UserProfileActivity.EXTRA_AVATAR_URL, p.authorAvatar)
        })
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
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
                    setResult(RESULT_CHANGED)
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
        likeIcon.setImageResource(if (liked) R.drawable.ic_like_on else R.drawable.ic_like_off)
        likeCountView.text = "$likeCount"
        likeCountView.setTextColor(if (liked) Ui.color(this, R.color.accent) else Pal.ink3(this))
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

    // ---------------- 图片叠加 + 全屏查看 ----------------

    /**
     * 横排叠加图片条：滚动时选中图滑向视口中央并放大、提亮，
     * 两侧图片按离中心的距离同步缩小、压暗，越靠外越暗、越透明。
     * 点击某张图进入全屏查看。
     */
    @SuppressLint("ViewConstructor")
    private inner class PhotoStripView(
        context: android.content.Context,
        urls: List<String>,
        private val cardHeightDp: Float = 180f,
        onTap: (String) -> Unit = {},
    ) : HorizontalScrollView(context) {

        private val track: LinearLayout
        private val cardW: Int

        init {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            val screenW = resources.displayMetrics.widthPixels
            // 卡片宽：约 60% 屏宽，两侧露出下一张被压暗缩小的边缘
            cardW = (screenW * 0.60f).toInt()
            val cardH = sdpI(cardHeightDp)
            val gap = sdpI(8f)
            // 左右各留半张屏的空隙，让第一张/最后一张也能滑到正中央
            val sidePad = (screenW - cardW) / 2

            track = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(sidePad, 0, sidePad, 0)
                gravity = Gravity.CENTER_VERTICAL
            }
            addView(track, FrameLayout.LayoutParams(MP, MP))

            urls.forEachIndexed { i, url ->
                val holder = FrameLayout(context)
                val img = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = Ui.rounded(context, Ui.color(this@PostDetailActivity, R.color.seg_track), 14f)
                    clipToOutline = true
                }
                holder.addView(img, FrameLayout.LayoutParams(MP, MP))
                val lp = LinearLayout.LayoutParams(cardW, cardH)
                if (i > 0) lp.leftMargin = gap
                track.addView(holder, lp)
                holder.setOnClickListener { onTap(url) }
                loadImage(url, img)
            }

            post { snapTo(0, false) }
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            applyParallax()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            applyParallax()
        }

        /** 把第 index 张图滑到视口中央 */
        fun snapTo(index: Int, animate: Boolean) {
            val child = track.getChildAt(index) ?: return
            val targetX = child.left - (width - cardW) / 2
            if (animate) smoothScrollTo(targetX, 0) else scrollTo(targetX, 0)
            applyParallax()
        }

        /** 按每张图相对视口中心的偏移做缩放 / 压暗 / 透明 */
        private fun applyParallax() {
            val centerX = scrollX + width / 2
            for (i in 0 until track.childCount) {
                val child = track.getChildAt(i)
                val childCenter = child.left + child.width / 2
                val dist = Math.abs(childCenter - centerX)
                // 中心 0 → scale 1.0 / alpha 1.0；越靠边越小越暗越透明
                val norm = (dist.toFloat() / (cardW * 1.15f)).coerceIn(0f, 1f)
                val scale = 1f - 0.16f * norm
                val alpha = 1f - 0.45f * norm
                child.scaleX = scale
                child.scaleY = scale
                child.alpha = alpha
            }
        }
    }

    /**
     * 全屏图片查看器：
     * - 背景半透明压黑，底下的详情页（这一级菜单）仍可见；
     * - 点图片或任意空白处关闭，返回键也只关这一层；
     * - 每张图按方向强制渲染：纵向 1080×1920、横向 1920×1080，再多图横滑。
     */
    private fun showFullScreen(urls: List<String>, index: Int) {
        val content = findViewById<FrameLayout>(android.R.id.content) ?: return
        if (fullScreenOverlay != null) closeFullScreen()

        // 不是纯黑：0x99 ≈ 60% 黑，底下的动态详情页透出来（压黑效果）
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
            setOnClickListener { closeFullScreen() }
        }
        fullScreenOverlay = overlay
        imageBackCallback.isEnabled = true

        val screenW = resources.displayMetrics.widthPixels
        val pager = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val track = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pager.addView(track, FrameLayout.LayoutParams(WC, MP))

        urls.forEachIndexed { i, url ->
            // 每页占满一屏；点图片本身或空白处都能关掉
            val page = FrameLayout(this).apply {
                isClickable = true
                setOnClickListener { closeFullScreen() }
            }
            val img = ImageView(this).apply {
                isClickable = true
                setOnClickListener { closeFullScreen() }
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            page.addView(img, FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })
            track.addView(page, LinearLayout.LayoutParams(screenW, MP))
            loadOriginalImage(url, img)
        }

        overlay.addView(pager, FrameLayout.LayoutParams(MP, MP))
        content.addView(overlay, FrameLayout.LayoutParams(MP, MP))
        pager.post { pager.scrollTo(index * screenW, 0) }
    }

    /** 关掉看图遮罩：移除 View，并让返回键不再拦截 */
    private fun closeFullScreen() {
        val overlay = fullScreenOverlay ?: return
        (overlay.parent as? ViewGroup)?.removeView(overlay)
        fullScreenOverlay = null
        imageBackCallback.isEnabled = false
    }

    /**
     * 解码图片后按原图宽高比等比缩放：不强制 1080×1920 / 1920×1080，
     * 只保证整张图落进屏幕内（长边不超过屏幕），居中显示、不变形、不裁切。
     */
    private fun loadOriginalImage(url: String, target: ImageView) {
        executor.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = true
                val src = BitmapFactory.decodeStream(conn.inputStream)
                conn.disconnect()
                if (src == null) return@execute

                target.post {
                    if (target.parent == null) return@post
                    val dm = resources.displayMetrics
                    // 仅当原图超出屏幕时才等比缩小；原本比屏幕小的图保持原像素不动
                    val scale = minOf(
                        1f,
                        dm.widthPixels.toFloat() / src.width,
                        dm.heightPixels.toFloat() / src.height,
                    )
                    val w = maxOf(1, (src.width * scale).toInt())
                    val h = maxOf(1, (src.height * scale).toInt())
                    target.layoutParams = FrameLayout.LayoutParams(w, h).apply { gravity = Gravity.CENTER }
                    target.scaleType = ImageView.ScaleType.FIT_CENTER
                    target.clipToOutline = true
                    target.outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, sdpI(16f).toFloat())
                        }
                    }
                    target.setImageBitmap(src)
                }
            } catch (e: Exception) {
                // 静默降级：加载失败就留空，仍可点空白处关闭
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
