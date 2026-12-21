package com.example.applicationoneapp.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.CirclesApi
import com.example.applicationoneapp.data.LibraryStore
import com.example.applicationoneapp.data.PlaceStore
import com.example.applicationoneapp.ui.LibraryActivity
import com.example.applicationoneapp.ui.widget.AvatarView
import com.example.applicationoneapp.ui.widget.placeChip
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** 圈子：四个圈子卡片 + 按圈子筛选、按热度排序的动态流（真实云端数据） */
@SuppressLint("ViewConstructor")
class CirclesPage(
    context: Context,
    private val toast: (String) -> Unit,
    private val onCompose: () -> Unit = {},
    private val onOpenDetail: (CirclesApi.RemotePost) -> Unit = {},
    /** 点头像 / 昵称进入发帖人主页 */
    private val onOpenAuthor: (CirclesApi.RemotePost) -> Unit = {},
) : PageShell(context) {

    private data class Circle(
        val name: String,
        val meta: String,
        val iconRes: Int,
        val bg: Int,
        val fgName: String,
        val tagBg: Int,
        val tagFg: Int,
    )

    private val circles = listOf(
        Circle("学习互助", "学习 · 资料 · 打卡", R.drawable.ic_book, R.color.tint_blue_bg, "#26374F", R.color.tint_blue_bg, R.color.tint_blue_fg),
        Circle("二手书市", "教材 · 闲置 · 求购", R.drawable.ic_books, R.color.tint_sand_bg, "#6A530D", R.color.tint_sand_bg, R.color.tint_sand_fg),
        Circle("美食探店", "食堂 · 校外 · 避坑", R.drawable.ic_food, R.color.tint_clay_bg, "#7A3823", R.color.tint_clay_bg, R.color.tint_clay_fg),
        Circle("电竞开黑", "组队 · 赛事 · 心得", R.drawable.ic_gamepad, R.color.tint_sage_bg, "#255034", R.color.tint_sage_bg, R.color.tint_sage_fg),
    )

    private val cardViews = mutableListOf<LinearLayout>()
    private lateinit var feedTitle: TextView
    private lateinit var feedAll: TextView
    private lateinit var feed: LinearLayout
    private lateinit var sortLatest: TextView
    private lateinit var sortHot: TextView
    private var active: String? = null
    private var hotSort = false
    private var loading = false
    /** 地点筛选（点动态里的地点标签触发）；空串表示不筛 */
    private var placeFilter = ""

    // 当前展示的远程数据
    private var remotePosts: List<CirclesApi.RemotePost> = emptyList()
    private val likedIds = mutableSetOf<Long>()

    private val executor = Executors.newSingleThreadExecutor()

    init {
        buildHead()
        setBodyPadding(20f, bottom = 30f, top = 4f)
        buildBody()
        enablePullRefresh { reload() }
        reload()
    }

    private fun buildHead() {
        addHead(object : LinearLayout(context) {
            init {
                orientation = VERTICAL
                addView(TextView(context).apply {
                    text = "Circles"
                    mono(15f)
                    letterSpacing = 0.07f
                    setTextColor(Ui.color(context, R.color.ink_2))
                })
                addView(TextView(context).apply {
                    text = "圈子"
                    textSize = 34f
                    setTextColor(Pal.ink(context))
                    letterSpacing = -0.02f
                    setPadding(0, context.sdpI(6f), 0, 0)
                })
            }
        })
    }

    private fun buildBody() {
        val ctx = context
        val root = bodyContent

        // ---- 圈子卡片 2×2
        val grid = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ctx.sdpI(22f), 0, 0)
        }
        root.addView(grid, LinearLayout.LayoutParams(MP, WC))
        circles.chunked(2).forEach { pair ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row, LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(12f) })
            pair.forEachIndexed { i, circle ->
                val card = circleCard(circle)
                row.addView(card, LinearLayout.LayoutParams(0, WC, 1f).apply {
                    if (i == 0) rightMargin = ctx.sdpI(6f) else leftMargin = ctx.sdpI(6f)
                })
                cardViews.add(card)
            }
        }

        // ---- 发布入口
        root.addView(composer(), LinearLayout.LayoutParams(MP, WC).apply {
            topMargin = ctx.sdpI(22f)
        })

        // ---- 动态标题 + 排序
        val feedHead = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.sdpI(24f), 0, ctx.sdpI(12f))
        }
        root.addView(feedHead, LinearLayout.LayoutParams(MP, WC))
        feedTitle = TextView(ctx).apply {
            text = "最新动态"
            textSize = 16.5f
            setTextColor(Pal.ink(ctx))
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        feedHead.addView(feedTitle, LinearLayout.LayoutParams(0, WC, 1f))
        feedAll = TextView(ctx).apply {
            text = "查看全部"
            textSize = 14.5f
            setTextColor(Ui.color(ctx, R.color.accent))
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setOnClickListener { applyCircle(null) }
            visibility = View.GONE
        }
        feedHead.addView(feedAll, LinearLayout.LayoutParams(WC, WC))

        val sortBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, ctx.sdpI(12f))
            background = Ui.rounded(ctx, Ui.color(ctx, R.color.seg_track), 11f)
        }
        root.addView(sortBox, LinearLayout.LayoutParams(MP, WC))
        sortLatest = sortPill("最新", true)
        sortHot = sortPill("最热", false)
        sortBox.addView(sortLatest, LinearLayout.LayoutParams(0, WC, 1f))
        sortBox.addView(sortHot, LinearLayout.LayoutParams(0, WC, 1f))
        sortLatest.setOnClickListener { setSort(false) }
        sortHot.setOnClickListener { setSort(true) }

        // ---- 动态列表
        feed = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(feed, LinearLayout.LayoutParams(MP, WC))
    }

    private fun sortPill(label: String, on: Boolean): TextView = TextView(context).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(0, context.sdpI(9f), 0, context.sdpI(9f))
        setOn(on)
        pressFeedback(0.96f)
    }

    private fun TextView.setOn(on: Boolean) {
        setTextColor(if (on) Pal.onInk(context) else Pal.ink2(context))
        background = if (on) Ui.rounded(context, Pal.ink(context), 9f) else null
        typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun composer(): View {
        val ctx = context
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(11f), ctx.sdpI(9f), ctx.sdpI(11f), ctx.sdpI(9f))
            background = if (ThemePrefs.isDark(ctx)) {
                Ui.rounded(ctx, Ui.color(ctx, R.color.card), 16f, 1f, Ui.color(ctx, R.color.hairline_2))
            } else {
                Ui.rounded(ctx, Color.WHITE, 16f)
            }
            elevation = if (ThemePrefs.isDark(ctx)) 0f else Ui.dpF(ctx, 2.5f)
            isClickable = true
            setOnClickListener { onCompose() }
            addView(AvatarView(ctx).apply {
                bind(AuthStore.email(ctx), AuthStore.displayName(ctx), AuthStore.avatarUrl(ctx), 13f)
            }, LinearLayout.LayoutParams(ctx.sdpI(32f), ctx.sdpI(32f)))
            addView(TextView(ctx).apply {
                text = "  分享你在校园里的新鲜事…"
                textSize = 14f
                setTextColor(Ui.color(ctx, R.color.ink_3))
            }, LinearLayout.LayoutParams(0, WC, 1f))
            addView(TextView(ctx).apply {
                text = "发布"
                textSize = 12.5f
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(ctx))
                background = Ui.rounded(ctx, Pal.ink(ctx), 999f)
                setPadding(ctx.sdpI(13f), ctx.sdpI(6f), ctx.sdpI(13f), ctx.sdpI(6f))
            }, LinearLayout.LayoutParams(WC, WC))
        }
    }

    // ---------------- 删除动态 ----------------

    private fun confirmDelete(post: CirclesApi.RemotePost) {
        val ctx = context
        val dlg = android.app.AlertDialog.Builder(ctx)
            .setTitle("删除动态")
            .setMessage("删除后不可恢复，确定要删除这条动态吗？")
            .setPositiveButton("删除") { _, _ -> doDelete(post) }
            .setNegativeButton("取消", null)
            .create()
        dlg.show()
    }

    private fun doDelete(post: CirclesApi.RemotePost) {
        val ctx = context
        toast("删除中…")
        executor.execute {
            try {
                val ownerId = AuthStore.email(ctx).ifBlank { "anonymous" }
                CirclesApi.delete(post.id, ownerId)
                ctx.mainHandler().post {
                    toast("已删除")
                    reload()
                }
            } catch (e: Exception) {
                ctx.mainHandler().post { toast("删除失败：${e.message}") }
            }
        }
    }

    private fun Context.mainHandler() = android.os.Handler(android.os.Looper.getMainLooper())

    /** 宿主 Activity onResume 时调用：从发布页 / 详情页返回后刷新列表 */
    fun refreshFromHost() {
        reload()
    }

    // ---------------- 圈子卡片 ----------------

    private fun circleCard(circle: Circle): LinearLayout {
        val ctx = context
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(ctx.sdpI(12f), ctx.sdpI(13f), ctx.sdpI(12f), ctx.sdpI(12f))
            background = circleBg(false)
            elevation = if (ThemePrefs.isDark(ctx)) 0f else Ui.dpF(ctx, 2.5f)
            isClickable = true
            setOnClickListener {
                applyCircle(if (active == circle.name) null else circle.name)
            }
            pressFeedback(0.965f)
        }
        val iconBox = FrameLayout(ctx).apply { background = Ui.rounded(ctx, Ui.color(ctx, circle.bg), 9f) }
        iconBox.addView(ImageView(ctx).apply { setImageResource(circle.iconRes) },
            FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })
        card.addView(iconBox, LinearLayout.LayoutParams(ctx.sdpI(34f), ctx.sdpI(34f)))
        card.addView(TextView(ctx).apply {
            text = circle.name
            textSize = 15.5f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Pal.ink(ctx))
            setPadding(0, ctx.sdpI(11f), 0, 0)
        })
        card.addView(TextView(ctx).apply {
            text = circle.meta
            mono(10.5f)
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(0, ctx.sdpI(4f), 0, 0)
        })
        card.tag = circle
        return card
    }

    private fun circleBg(isOn: Boolean): android.graphics.drawable.Drawable {
        val ctx = context
        return if (ThemePrefs.isDark(ctx)) {
            if (isOn) Ui.rounded(ctx, Ui.color(ctx, R.color.card), 15f, 1.5f, Pal.ink(ctx), withStroke = true)
            else Ui.rounded(ctx, Ui.color(ctx, R.color.card), 15f, 1f, Ui.color(ctx, R.color.hairline_2))
        } else {
            if (isOn) Ui.rounded(ctx, Color.WHITE, 15f, 1.5f, Pal.ink(ctx), withStroke = true)
            else Ui.rounded(ctx, Color.WHITE, 15f, 1f, Ui.color(ctx, R.color.hairline))
        }
    }

    // ---------------- 动态卡片 ----------------

    private fun postCard(post: CirclesApi.RemotePost): View {
        val ctx = context
        val circle = circles.firstOrNull { it.name == post.circle } ?: circles.first()
        val isMine = post.ownerId == (AuthStore.email(ctx).ifBlank { "anonymous" })
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(15f), ctx.sdpI(14f), ctx.sdpI(15f), ctx.sdpI(13f))
            background = Ui.rounded(ctx, Pal.card(ctx), 18f)
            isClickable = true
            setOnClickListener { onOpenDetail(latestPost(post)) }
        }

        // 作者行
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        card.addView(top, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = ctx.sdpI(10f) })
        // 头像 + 昵称：点击进入发帖人主页
        val authorBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            setOnClickListener { onOpenAuthor(latestPost(post)) }
            pressFeedback(0.95f)
        }
        top.addView(authorBox, LinearLayout.LayoutParams(0, WC, 1f))
        authorBox.addView(AvatarView(ctx).apply {
            bind(post.ownerId, post.authorName, post.authorAvatar, 13f)
        }, LinearLayout.LayoutParams(ctx.sdpI(34f), ctx.sdpI(34f)))
        authorBox.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(10f), 0, 0, 0)
            addView(TextView(ctx).apply {
                text = post.authorName.ifBlank { "同学" }
                textSize = 14.5f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Pal.ink(ctx))
            })
            addView(TextView(ctx).apply {
                text = friendlyTime(post.createdAt)
                mono(10.5f)
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, ctx.sdpI(3f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))
        // 本人「删除」/ 他人「举报」入口（右上角）
        top.addView(TextView(ctx).apply {
            text = if (isMine) "删除" else "举报"
            textSize = 11.5f
            setTextColor(Ui.color(ctx, if (isMine) R.color.tint_clay_fg else R.color.ink_3))
            setPadding(ctx.sdpI(8f), ctx.sdpI(4f), ctx.sdpI(4f), ctx.sdpI(4f))
            isClickable = true
            setOnClickListener {
                if (isMine) confirmDelete(post) else toast("已收到举报，我们会尽快处理")
            }
            pressFeedback(0.9f)
        })

        val linked = LibraryStore.splitLink(post.content)
        val placed = PlaceStore.splitPlace(linked.body)
        card.addView(TextView(ctx).apply {
            text = placed.body
            textSize = 14.5f
            setTextColor(Ui.color(ctx, R.color.ink_2))
            setLineSpacing(0f, 1.55f)
        })

        // 地点标签（仿话题）：点一下按地点筛选动态
        if (placed.place.isNotEmpty()) {
            card.addView(
                placeChip(ctx, placed.place) { applyPlace(placed.place) },
                LinearLayout.LayoutParams(WC, WC).apply { topMargin = ctx.sdpI(9f) },
            )
        }

        // 关联的资料库资料
        if (linked.itemId.isNotEmpty()) {
            card.addView(
                linkedCard(linked.itemId, linked.itemTitle),
                LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(10f) },
            )
        }

        // 图片：显示首图（异步加载），多图显示张数角标
        if (post.images.isNotEmpty()) {
            val photoBox = FrameLayout(ctx).apply {
                background = Ui.rounded(ctx, Ui.color(ctx, circle.bg), 14f)
                isClickable = true
                setOnClickListener { onOpenDetail(latestPost(post)) }
            }
            val imgView = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            photoBox.addView(imgView, FrameLayout.LayoutParams(MP, MP))
            if (post.images.size > 1) {
                photoBox.addView(TextView(ctx).apply {
                    text = "1 / ${post.images.size}"
                    mono(11f)
                    setTextColor(Color.WHITE)
                    background = Ui.rounded(ctx, Color.argb(150, 0, 0, 0), 999f)
                    setPadding(ctx.sdpI(8f), ctx.sdpI(3f), ctx.sdpI(8f), ctx.sdpI(3f))
                }, FrameLayout.LayoutParams(WC, WC).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    setMargins(0, 0, ctx.sdpI(8f), ctx.sdpI(8f))
                })
            }
            card.addView(photoBox, LinearLayout.LayoutParams(MP, ctx.sdpI(150f)).apply { topMargin = ctx.sdpI(12f) })
            loadImage(post.images[0], imgView)
        }

        val foot = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.sdpI(12f), 0, 0)
        }
        card.addView(foot, LinearLayout.LayoutParams(MP, WC))
        foot.addView(TextView(ctx).apply {
            text = circle.name
            textSize = 11f
            setPadding(ctx.sdpI(9f), ctx.sdpI(5f), ctx.sdpI(9f), ctx.sdpI(5f))
            setTextColor(Ui.color(ctx, circle.tagFg))
            background = Ui.rounded(ctx, Ui.color(ctx, circle.tagBg), 999f)
        })
        foot.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))

        val liked = likedIds.contains(post.id)
        val like = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(10f), ctx.sdpI(4f), ctx.sdpI(10f), ctx.sdpI(4f))
            isClickable = true
            setOnClickListener { toggleLike(post, this) }
            pressFeedback(0.9f)
        }
        val likeIcon = ImageView(ctx).apply {
            setImageResource(if (liked) R.drawable.ic_like_on else R.drawable.ic_like_off)
        }
        like.addView(likeIcon, LinearLayout.LayoutParams(ctx.sdpI(18f), ctx.sdpI(18f)))
        val likeCount = TextView(ctx).apply {
            text = "${post.likeCount}"
            mono(11.5f)
            setTextColor(if (liked) Ui.color(ctx, R.color.accent) else Ui.color(ctx, R.color.ink_3))
            setPadding(ctx.sdpI(5f), 0, 0, 0)
        }
        like.addView(likeCount)
        like.tag = Pair(likeIcon, likeCount)
        foot.addView(like)
        return card
    }

    /** 动态里挂的资料库资料卡片：点击带 openId 跳资料库，直接打开资料详情 */
    private fun linkedCard(itemId: String, itemTitle: String): View {
        val ctx = context
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(10f), ctx.sdpI(9f), ctx.sdpI(10f), ctx.sdpI(9f))
            background = Ui.rounded(ctx, Ui.color(ctx, R.color.seg_track), 12f)
            isClickable = true
            setOnClickListener { openLibrary(itemId) }
            pressFeedback(0.97f)

            addView(TextView(ctx).apply {
                text = "资料"
                textSize = 10f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(ctx))
                background = Ui.rounded(ctx, Pal.ink(ctx), 9f)
            }, LinearLayout.LayoutParams(ctx.sdpI(34f), ctx.sdpI(34f)))

            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.sdpI(10f), 0, 0, 0)
            }
            col.addView(TextView(ctx).apply {
                text = "《$itemTitle》"
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(ctx))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(ctx).apply {
                text = "资料库 · 点击查看"
                textSize = 10.5f
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, ctx.sdpI(3f), 0, 0)
            })
            addView(col, LinearLayout.LayoutParams(0, WC, 1f))

            addView(TextView(ctx).apply {
                text = "→"
                textSize = 14f
                setTextColor(Ui.color(ctx, R.color.ink_3))
            }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = ctx.sdpI(6f) })
        }
    }

    private fun openLibrary(id: String) {
        val ctx = context
        val intent = Intent(ctx, LibraryActivity::class.java).apply {
            putExtra(LibraryActivity.EXTRA_OPEN_ID, id)
        }
        ctx.startActivity(intent)
        (ctx as? android.app.Activity)?.overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    private fun friendlyTime(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            val t = fmt.parse(iso.substringBefore('.').replace("Z", "")) ?: return ""
            val diff = System.currentTimeMillis() - t.time
            when {
                diff < 60_000 -> "刚刚"
                diff < 3_600_000 -> "${diff / 60_000} 分钟前"
                diff < 86_400_000 -> "${diff / 3_600_000} 小时前"
                else -> SimpleDateFormat("M月d日", Locale.CHINA).format(t)
            }
        } catch (e: Exception) {
            ""
        }
    }

    // ---------------- 图片加载 ----------------

    private fun loadImage(url: String, target: ImageView) {
        executor.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = true
                val bmp = BitmapFactory.decodeStream(conn.inputStream)
                conn.disconnect()
                if (bmp != null) {
                    target.post { target.setImageBitmap(bmp) }
                }
            } catch (e: Exception) {
                // 图片加载失败静默降级，保留占位底色
            }
        }
    }

    // ---------------- 交互 ----------------

    private fun toggleLike(post: CirclesApi.RemotePost, view: LinearLayout) {
        val ctx = context
        if (!AuthStore.isLoggedIn(ctx)) {
            toast("请先登录")
            return
        }
        val target = !likedIds.contains(post.id)
        val ownerId = AuthStore.email(ctx).ifBlank { "anonymous" }
        // 先乐观更新 UI
        val base = post.likeCount
        if (target) likedIds.add(post.id) else likedIds.remove(post.id)
        applyLikeUi(view, target, if (target) base + 1 else base.coerceAtLeast(1) - 1)
        executor.execute {
            try {
                val n = CirclesApi.like(post.id, ownerId, target)
                ctx.mainHandler().post {
                    val real = remotePosts.firstOrNull { it.id == post.id }
                    if (target) likedIds.add(post.id) else likedIds.remove(post.id)
                    applyLikeUi(view, target, n)
                    // 同步回 remotePosts，让点进详情时 likedByMe 是新的
                    val idx = remotePosts.indexOfFirst { it.id == post.id }
                    if (idx >= 0) {
                        remotePosts = remotePosts.toMutableList().apply {
                            this[idx] = this[idx].copy(likeCount = n, likedByMe = target)
                        }
                    }
                }
            } catch (e: Exception) {
                ctx.mainHandler().post {
                    // 回滚
                    if (target) likedIds.remove(post.id) else likedIds.add(post.id)
                    applyLikeUi(view, likedIds.contains(post.id), base)
                    toast("操作失败：${e.message}")
                }
            }
        }
    }

    private fun applyLikeUi(view: LinearLayout, liked: Boolean, count: Int) {
        val ctx = context
        val (icon, countView) = view.tag as Pair<ImageView, TextView>
        icon.setImageResource(if (liked) R.drawable.ic_like_on else R.drawable.ic_like_off)
        countView.text = "$count"
        countView.setTextColor(if (liked) Ui.color(ctx, R.color.accent) else Ui.color(ctx, R.color.ink_3))
    }

    /** 点进详情前取 remotePosts 里的最新状态（点赞/计数可能已本地更新） */
    private fun latestPost(post: CirclesApi.RemotePost): CirclesApi.RemotePost =
        remotePosts.firstOrNull { it.id == post.id } ?: post

    private fun setSort(hot: Boolean) {
        hotSort = hot
        sortLatest.setOn(!hot)
        sortHot.setOn(hot)
        reload()
    }

    private fun applyCircle(name: String?) {
        active = name
        placeFilter = ""
        cardViews.forEach { card ->
            val circle = card.tag as? Circle
            card.background = circleBg(circle?.name != null && circle.name == name)
        }
        feedAll.visibility = if (name == null) View.GONE else View.VISIBLE
        reload()
    }

    /** 点地点标签：按地点筛选当前圈子里的动态；再点一次同样的地点取消 */
    private fun applyPlace(place: String) {
        placeFilter = if (placeFilter == place) "" else place
        renderFeed()
        toast(if (placeFilter.isEmpty()) "已取消地点筛选" else "只看「$place」")
    }

    // ---------------- 数据加载 ----------------

    private fun reload() {
        if (loading) return
        loading = true
        val ctx = context
        val circle = active
        val hot = hotSort
        val ownerId = AuthStore.email(ctx).ifBlank { "anonymous" }
        executor.execute {
            try {
                val posts = CirclesApi.listPosts(circle, if (hot) "hot" else "latest", ownerId)
                ctx.mainHandler().post {
                    loading = false
                    remotePosts = posts
                    likedIds.clear()
                    posts.forEach { p -> if (p.likedByMe) likedIds.add(p.id) }
                    renderFeed()
                }
            } catch (e: Exception) {
                ctx.mainHandler().post {
                    loading = false
                    remotePosts = emptyList()
                    renderFeed()
                    toast("加载失败：${e.message}")
                }
            }
        }
    }

    private fun renderFeed() {
        val ctx = context
        feed.removeAllViews()
        val shown = if (placeFilter.isEmpty()) {
            remotePosts
        } else {
            remotePosts.filter { p -> PlaceStore.splitPlace(LibraryStore.splitLink(p.content).body).place == placeFilter }
        }
        if (shown.isEmpty()) {
            feed.addView(TextView(ctx).apply {
                text = if (placeFilter.isEmpty()) "还没有动态，来发第一条吧" else "「$placeFilter」还没有动态"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, ctx.sdpI(40f), 0, ctx.sdpI(40f))
            }, LinearLayout.LayoutParams(MP, WC))
        } else {
            shown.forEach { p ->
                feed.addView(postCard(p), LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = ctx.sdpI(10f) })
            }
        }
        feedTitle.text = when {
            placeFilter.isNotEmpty() -> "「$placeFilter」的动态"
            active != null && hotSort -> "「$active」热门动态"
            active != null -> "「$active」最新动态"
            hotSort -> "热门动态"
            else -> "最新动态"
        }
        feedAll.text = if (placeFilter.isNotEmpty()) "清除筛选" else "查看全部"
        feedAll.visibility = if (placeFilter.isNotEmpty() || active != null) View.VISIBLE else View.GONE
        feedAll.setOnClickListener {
            if (placeFilter.isNotEmpty()) {
                placeFilter = ""
                renderFeed()
            } else {
                applyCircle(null)
            }
        }
        finishRefresh()
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
