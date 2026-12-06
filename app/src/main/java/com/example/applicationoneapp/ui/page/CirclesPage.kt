package com.example.applicationoneapp.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.R

/** 圈子：四个圈子卡片 + 可按圈子筛选、按热度排序的动态流 */
@SuppressLint("ViewConstructor")
class CirclesPage(
    context: Context,
    private val toast: (String) -> Unit,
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

    private data class Post(
        val circle: String,
        val author: String,
        val initial: String,
        val avatarBg: Int,
        val avatarFg: Int,
        val time: String,
        val text: String,
        val likes: Int,
        val comments: Int,
        val badge: String? = null,
        val tag: String? = null,
        val photo: String? = null,
        val pinned: Boolean = false,
    )

    private val circles = listOf(
        Circle("考研互助", "128 人 · 今日 12 条", R.drawable.ic_book, R.color.tint_blue_bg, "#26374F", R.color.tint_blue_bg, R.color.tint_blue_fg),
        Circle("二手书市", "96 人 · 在售 342 本", R.drawable.ic_books, R.color.tint_sand_bg, "#6A530D", R.color.tint_sand_bg, R.color.tint_sand_fg),
        Circle("美食探店", "213 人 · 今日 8 条", R.drawable.ic_food, R.color.tint_clay_bg, "#7A3823", R.color.tint_clay_bg, R.color.tint_clay_fg),
        Circle("电竞开黑", "64 人 · 今晚 3 局", R.drawable.ic_gamepad, R.color.tint_sage_bg, "#255034", R.color.tint_sage_bg, R.color.tint_sage_fg),
    )

    private val posts = listOf(
        Post(
            "考研互助", "学习委员·阿哲", "哲", R.color.tint_blue_bg, R.color.tint_blue_fg,
            "置顶", "【25 考研互助·置顶】图书馆四楼靠窗那排从下周起开放到 22:30。想一起固定座位的同学在这条下面接龙，按回复顺序排，别再私聊占座了。",
            86, 31, badge = "圈主", tag = "公告", pinned = true,
        ),
        Post(
            "考研互助", "小满", "满", R.color.tint_rose_bg, R.color.tint_rose_fg,
            "12 分钟前", "求 408 数据结构真题（19–24 年）PDF，最好带答案。我可以拿自己整理的王道笔记换，笔记按章节标了高频考点，背面还有手写的时间线。",
            24, 6, tag = "资料互换",
        ),
        Post(
            "考研互助", "橘子汽水", "橘", R.color.tint_clay_bg, R.color.tint_clay_fg,
            "29 分钟前", "政治强化今天开始刷 1000 题。发现一个笨办法挺好用：每做完 20 题就把错选项抄在便签上贴错题本，一周下来哪一章薄弱一眼就看得出来。",
            17, 4, tag = "打卡", photo = "今日刷题 · 3 张",
        ),
        Post(
            "二手书市", "旧书摊主", "书", R.color.tint_sand_bg, R.color.tint_sand_fg,
            "38 分钟前", "出《计算机网络》第八版 + 配套习题册，九成新无笔记，25 元自提，本部宿舍楼下。另外送一张自己画的 TCP 状态机图，复习直接用。",
            11, 3, tag = "教材",
        ),
        Post(
            "二手书市", "不打烊", "不打", R.color.tint_purple_bg, R.color.tint_purple_fg,
            "1 小时前", "收一本《线性代数》同济七版，要求无明显水渍，价格好说。今晚能在本部交易，或者放快递柜我自取。",
            6, 8, tag = "求购",
        ),
        Post(
            "二手书市", "阿禾", "禾", R.color.tint_sage_bg, R.color.tint_sage_fg,
            "2 小时前", "毕业清仓，台灯、小桌板、收纳箱、考研凳一套全出，打包 60 带走。东西都在 6 栋 302，先看图再决定，不包送。",
            19, 12, tag = "生活用品", photo = "宿舍实拍 · 5 张",
        ),
        Post(
            "美食探店", "干饭第一名", "饭", R.color.tint_clay_bg, R.color.tint_clay_fg,
            "1 小时前", "三食堂二楼新开的砂锅窗口，砂锅鸡 15 元管饱，加面不要钱，汤能喝光。避开 12:10–12:30 的高峰，不然要排到门口。",
            46, 12, tag = "食堂", photo = "砂锅鸡 · 2 张",
        ),
        Post(
            "美食探店", "甜粽子", "甜", R.color.tint_rose_bg, R.color.tint_rose_fg,
            "3 小时前", "西门外那条街新开了家手作酸奶，无糖口味不齁，10 元一杯能续一次。老板说凭学生证第二杯半价，我试过了确实行。",
            28, 9, tag = "校外",
        ),
        Post(
            "美食探店", "早八人", "早", R.color.tint_sand_bg, R.color.tint_sand_fg,
            "昨天 21:40", "东区早餐铺的酱香饼涨价到 4 元了，但还是比外卖便宜。六点半去不用排队，七点后基本卖完，别跑空。",
            15, 5, tag = "避坑",
        ),
        Post(
            "电竞开黑", "打野位", "野", R.color.tint_sage_bg, R.color.tint_sage_fg,
            "2 小时前", "今晚 8 点 5v5，缺一个打野，段位钻石以上，能开麦。宿舍 302 集合，输了的人明天请大家喝奶茶，别鸽。",
            8, 9, tag = "组队",
        ),
        Post(
            "电竞开黑", "电竞社", "社", R.color.tint_blue_bg, R.color.tint_blue_fg,
            "昨天 19:15", "校联赛小组赛名单出了，我们下周一对阵信息院。想来现场帮忙的周六晚七点训练室集合，负责记数据和拍照的也缺人。",
            33, 14, badge = "社团", tag = "赛事", photo = "赛程表 · 1 张",
        ),
        Post(
            "电竞开黑", "峡谷路人王", "峡", R.color.tint_purple_bg, R.color.tint_purple_fg,
            "昨天 16:02", "发现一个五排默契小技巧：开局先把各自常玩的位置发群里，别到选英雄才抢。我们已经连赢四把了，阵容一乱就输。",
            12, 7, tag = "心得",
        ),
    )

    private val cardViews = mutableListOf<LinearLayout>()
    private val postViews = mutableListOf<View>()
    private val likeViews = mutableListOf<TextView>()
    private val liked = mutableSetOf<Int>()
    private lateinit var feedTitle: TextView
    private lateinit var feedAll: TextView
    private lateinit var feed: LinearLayout
    private lateinit var sortLatest: TextView
    private lateinit var sortHot: TextView
    private var active: String? = null
    private var hotSort = false

    init {
        buildHead()
        setBodyPadding(20f, bottom = 30f, top = 4f)
        buildBody()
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
        posts.indices.forEach { i ->
            val v = postCard(i)
            postViews.add(v)
            likeViews.add((v as ViewGroup).findViewWithTag("like") as TextView)
        }
        renderFeed()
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
            setOnClickListener { toast("发布动态 · 输入面板即将开放") }
            addView(TextView(ctx).apply {
                text = "我"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Ui.color(ctx, R.color.tint_blue_fg))
                background = Ui.oval(Ui.color(ctx, R.color.tint_blue_bg))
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
                toast(if (active == circle.name) "「${circle.name}」里的新消息" else "已显示全部圈子")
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

    private fun postCard(index: Int): View {
        val ctx = context
        val post = posts[index]
        val circle = circles.first { it.name == post.circle }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(15f), ctx.sdpI(14f), ctx.sdpI(15f), ctx.sdpI(13f))
            background = Ui.rounded(ctx, Pal.card(ctx), 18f)
            tag = "post$index"
        }

        // 作者行
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        card.addView(top, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = ctx.sdpI(10f) })
        top.addView(TextView(ctx).apply {
            text = post.initial
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(ctx, post.avatarFg))
            background = Ui.oval(Ui.color(ctx, post.avatarBg))
        }, LinearLayout.LayoutParams(ctx.sdpI(34f), ctx.sdpI(34f)))
        top.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(10f), 0, 0, 0)
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    text = post.author
                    textSize = 14.5f
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    setTextColor(Pal.ink(ctx))
                })
                if (post.badge != null) {
                    addView(TextView(ctx).apply {
                        text = post.badge
                        textSize = 10f
                        setPadding(ctx.sdpI(5f), ctx.sdpI(2f), ctx.sdpI(5f), ctx.sdpI(2f))
                        setTextColor(Ui.color(ctx, R.color.tint_clay_fg))
                        background = Ui.rounded(ctx, Ui.color(ctx, R.color.tint_clay_bg), 999f)
                    }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = ctx.sdpI(6f) })
                }
            })
            addView(TextView(ctx).apply {
                text = if (post.pinned) "置顶 · ${post.time}" else post.time
                mono(10.5f)
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, ctx.sdpI(3f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))
        top.addView(TextView(ctx).apply {
            text = "···"
            textSize = 15f
            setTextColor(Ui.color(ctx, R.color.ink_4))
            setPadding(ctx.sdpI(8f), 0, 0, 0)
            isClickable = true
            setOnClickListener { toast("举报 / 不感兴趣") }
        })

        card.addView(TextView(ctx).apply {
            text = post.text
            textSize = 14.5f
            setTextColor(Ui.color(ctx, R.color.ink_2))
            setLineSpacing(0f, 1.55f)
        })

        if (post.photo != null) {
            card.addView(FrameLayout(ctx).apply {
                setPadding(0, 0, 0, 0)
                background = Ui.rounded(ctx, Ui.color(ctx, circle.bg), 14f)
                addView(TextView(ctx).apply {
                    text = "▧   ${post.photo}"
                    mono(12f)
                    letterSpacing = 0.03f
                    setTextColor(circle.fgNameColor())
                    gravity = Gravity.CENTER
                }, FrameLayout.LayoutParams(MP, MP).apply { gravity = Gravity.CENTER })
            }, LinearLayout.LayoutParams(MP, ctx.sdpI(96f)).apply { topMargin = ctx.sdpI(12f) })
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
        if (post.tag != null) {
            foot.addView(TextView(ctx).apply {
                text = "# ${post.tag}"
                mono(10.5f)
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(ctx.sdpI(10f), 0, 0, 0)
            })
        }
        foot.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))

        val like = TextView(ctx).apply {
            tag = "like"
            text = "♡ ${post.likes}"
            mono(11.5f)
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(ctx.sdpI(10f), ctx.sdpI(4f), ctx.sdpI(10f), ctx.sdpI(4f))
            isClickable = true
            setOnClickListener { toggleLike(index) }
            pressFeedback(0.9f)
        }
        foot.addView(like)
        foot.addView(TextView(ctx).apply {
            text = "💬 ${post.comments}"
            mono(11.5f)
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(ctx.sdpI(8f), ctx.sdpI(4f), 0, ctx.sdpI(4f))
            isClickable = true
            setOnClickListener { toast("共 ${post.comments} 条评论") }
            pressFeedback(0.9f)
        })
        return card
    }

    /** circle.fgName 存的是十六进制字符串，直接解析成 ARGB，不能再经 Ui.color 走资源查找 */
    private fun Circle.fgNameColor(): Int = Color.parseColor(fgName)

    private fun toggleLike(index: Int) {
        val post = posts[index]
        val on = !liked.contains(index)
        if (on) liked.add(index) else liked.remove(index)
        likeViews[index].text = if (on) "♥ ${post.likes + 1}" else "♡ ${post.likes}"
        likeViews[index].setTextColor(
            if (on) Ui.color(context, R.color.accent) else Ui.color(context, R.color.ink_3),
        )
        toast(if (on) "已点赞" else "已取消点赞")
    }

    private fun setSort(hot: Boolean) {
        hotSort = hot
        sortLatest.setOn(!hot)
        sortHot.setOn(hot)
        renderFeed()
    }

    private fun renderFeed() {
        val order = posts.indices.filter { i -> active == null || posts[i].circle == active }
            .let { list ->
                if (hotSort) list.sortedByDescending { posts[it].likes } else list
            }
        feed.removeAllViews()
        order.forEach { i ->
            val v = postViews[i]
            feed.addView(v, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = context.sdpI(10f) })
        }
        feedTitle.text = when {
            active != null && hotSort -> "「$active」热门动态"
            active != null -> "「$active」最新动态"
            hotSort -> "热门动态"
            else -> "最新动态"
        }
    }

    /** 点卡片筛选动态 */
    private fun applyCircle(name: String?) {
        active = name
        cardViews.forEach { card ->
            val circle = card.tag as? Circle
            card.background = circleBg(circle?.name != null && circle.name == name)
        }
        feedAll.visibility = if (name == null) View.GONE else View.VISIBLE
        renderFeed()
    }
}
// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
