package com.example.applicationoneapp.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.data.HomeGroups
import com.example.applicationoneapp.data.Plugins
import com.example.applicationoneapp.ui.widget.CameraPreview
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.buildTodayHead
import com.example.applicationoneapp.ui.widget.todayText
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdp
import com.example.applicationoneapp.ui.widget.sdpI
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.common.Ui.dp
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.R

/** 首页：工具启动（常用分组）+ NFC 前往 + 扫码前往 */
@SuppressLint("ViewConstructor")
class HomePage(
    context: Context,
    private val toast: (String) -> Unit,
    private val onOpenMap: () -> Unit,
    private val onGetPlugins: () -> Unit,
    private val onMenu: () -> Unit,
    private val onOpenItem: (String) -> Unit,
    private val onRequestCamera: () -> Unit = {},
) : PageShell(context) {

    private val segItems = mutableListOf<TextView>()
    private val panels = mutableListOf<View>()
    /** 工具启动面板里的「分组区」容器，增删常用后重绘 */
    private lateinit var toolsGroupsBox: LinearLayout
    /** 面板切换容器：分组增删后要强制它重新测量，否则 ScrollView 会用旧高度裁掉下面的组 */
    private lateinit var panelsBox: FrameLayout

    private var panelIndex = 0
    private lateinit var scanPreview: CameraPreview
    private lateinit var scanHint: TextView

    init {
        addHead(buildTodayHead(context, "Today", todayText()))
        setBodyPadding(20f, bottom = 28f, top = 8f)
        buildBody()
        enablePullRefresh {
            // 重新读插件 / 常用 / 组配置并重绘
            renderGroups()
            finishRefresh()
        }
    }

    private val dark get() = ThemePrefs.isDark(context)

    private fun buildBody() {
        val ctx = context
        val root = bodyContent

        // ---- 分段标题：三横线菜单 + 三个分栏
        val seg = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.sdpI(16f), 0, 0)
        }
        root.addView(seg, LinearLayout.LayoutParams(MP, WC))

        val menu = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, ctx.sdpI(8f), ctx.sdpI(24f), ctx.sdpI(8f))
            addView(View(ctx).apply { setBackgroundColor(Pal.ink(ctx)) }, LinearLayout.LayoutParams(Ui.dp(ctx, 19f), Ui.dp(ctx, 2f)))
            addView(View(ctx).apply { setBackgroundColor(Pal.ink(ctx)) }, LinearLayout.LayoutParams(Ui.dp(ctx, 13f), Ui.dp(ctx, 2f)).apply { topMargin = Ui.dp(ctx, 4f) })
            setOnClickListener { onMenu() }
            pressFeedback(0.92f)
        }
        seg.addView(menu, LinearLayout.LayoutParams(WC, WC))

        listOf("工具启动", "NFC前往", "扫码前往").forEachIndexed { index, label ->
            val tv = TextView(ctx).apply {
                text = label
                textSize = 16f
                maxLines = 1
                isClickable = true
                setPadding(0, 0, ctx.sdpI(22f), ctx.sdpI(8f))
                setOnClickListener { switchPanel(index) }
            }
            seg.addView(tv, LinearLayout.LayoutParams(WC, WC))
            segItems.add(tv)
        }

        // ---- 面板：CAMPUS / NFC / 扫码（「获取插件」入口已移到 footer，见下方）
        panelsBox = FrameLayout(ctx)
        root.addView(panelsBox, LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(18f) })
        panels.add(buildToolsPanel())
        panels.add(buildNfcPanel())
        panels.add(buildScanPanel())
        panels.forEachIndexed { i, v ->
            panelsBox.addView(v, FrameLayout.LayoutParams(MP, WC))
            v.visibility = if (i == 0) View.VISIBLE else View.GONE
        }
        switchPanel(0)

        // 「获取插件」放进 PageShell 固定底栏（sheet 滚动区之外）：
        // 分组重绘（toolsGroupsBox.removeAllViews）和面板切换动画都碰不到它，
        // 编辑常用 / 下拉刷新 / 切 NFC 扫码面板后它都还在。
        footer.setPadding(ctx.sdpI(20f), 0, ctx.sdpI(20f), footer.paddingBottom)
        setFooter(buildPluginsEntry())
    }

    /** 底部通栏入口：左图标 + 标题副标题 + 右箭头 */
    private fun buildPluginsEntry(): View {
        val ctx = context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(13f), ctx.sdpI(13f), ctx.sdpI(14f), ctx.sdpI(13f))
            background = if (dark) {
                Ui.rounded(ctx, Ui.color(ctx, R.color.card), 16f, 1f, Ui.color(ctx, R.color.hairline_2))
            } else {
                Ui.rounded(ctx, Color.WHITE, 16f)
            }
            elevation = if (dark) 0f else Ui.dpF(ctx, 2.5f)
            isClickable = true
            setOnClickListener { onGetPlugins() }
            pressFeedback(0.985f)
        }

        row.addView(TextView(ctx).apply {
            text = "＋"
            textSize = 19f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Ui.color(ctx, R.color.tint_clay_fg))
            background = Ui.rounded(ctx, Ui.color(ctx, R.color.tint_clay_bg), 10f)
        }, LinearLayout.LayoutParams(ctx.sdpI(36f), ctx.sdpI(36f)))

        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(10f), 0, 0, 0)
            addView(TextView(ctx).apply {
                text = "获取插件"
                textSize = 15f
                setTextColor(Pal.ink(ctx))
            })
            addView(TextView(ctx).apply {
                text = "插件库 · 社区扩展"
                mono(10f)
                setTextColor(Ui.color(ctx, R.color.ink_4))
                setPadding(0, ctx.sdpI(3f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))

        row.addView(TextView(ctx).apply {
            text = "→"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Ui.color(ctx, R.color.ink_4))
        })
        return row
    }

    // ------------------------------------------------------------- 工具启动：常用分组

    private fun buildToolsPanel(): View {
        val ctx = context
        val panel = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        toolsGroupsBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(toolsGroupsBox, LinearLayout.LayoutParams(MP, WC))

        renderGroups()
        return panel
    }

    /** 外部通知刷新：编辑组弹层增删后，由 MainActivity 调用来重绘分组区 */
    fun refreshGroups() {
        if (::toolsGroupsBox.isInitialized) renderGroups()
    }

    /**
     * 按 HomeGroups 配置重绘「常用」与其余组。
     *
     * 关键：先在 [pending] 里把整页分组全部构造好，最后才一次性 removeAllViews + 添加。
     * 这样任何一处构造抛异常都不会把已经画好的分组擦掉（旧实现边删边加，中途抛异常
     * 就会出现「只剩常用、其余组和按钮全没了」的半截页面）。每组各自 runCatching，
     * 坏数据只影响那一组，不连累其它组。
     */
    private fun renderGroups() {
        val ctx = context
        data class Row(val view: View, val lp: LinearLayout.LayoutParams? = null)
        val pending = mutableListOf<Row>()

        // 常用组：常驻显示；空时给一行提示，长按任意功能可加入
        runCatching {
            pending += Row(groupHeader("常用", true))
            val favs = HomeGroups.favorites(ctx)
            if (favs.isEmpty()) {
                pending += Row(TextView(ctx).apply {
                    text = "常用为空 · 长按下方功能或插件可设为常用"
                    textSize = 13f
                    setTextColor(Ui.color(ctx, R.color.ink_4))
                    setPadding(0, ctx.sdpI(2f), 0, ctx.sdpI(6f))
                })
            } else {
                pending += Row(itemsGrid(favs))
            }
        }

        // 其余组（用户自定义 / 内置「校园服务」）
        runCatching {
            HomeGroups.groups(ctx).forEach { group ->
                if (group.items.isEmpty()) return@forEach
                runCatching {
                    pending += Row(
                        groupHeader(group.title, false),
                        LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(24f) },
                    )
                    pending += Row(itemsGrid(group.items))
                }
            }
        }

        // 已安装插件：从插件库「获取」后出现在这里
        runCatching {
            val installed = Plugins.installed(ctx)
            if (installed.isNotEmpty()) {
                pending += Row(
                    groupHeader("插件", false),
                    LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(24f) },
                )
                pending += Row(itemsGrid(installed))
            }
        }

        // 一次性提交：先清空再按顺序添加，然后强制父级重新测量，
        // 避免 ScrollView 沿用旧高度把新增的组裁掉。
        toolsGroupsBox.removeAllViews()
        pending.forEach { (v, lp) ->
            if (lp == null) toolsGroupsBox.addView(v) else toolsGroupsBox.addView(v, lp)
        }
        toolsGroupsBox.forceLayout()
        if (::panelsBox.isInitialized) panelsBox.forceLayout()
        // 防御：footer 是 PageShell 固定底栏，正常不会被任何重绘碰到；
        // 万一历史状态把它置 GONE，每次重绘分组时都强制拉回可见。
        if (footer.visibility != View.VISIBLE) footer.visibility = View.VISIBLE
    }

    /** 组标题行：左标题 + 可选右侧「编辑」小按钮 */
    private fun groupHeader(title: String, editable: Boolean): View {
        val ctx = context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ctx.sdpI(10f))
        }
        row.addView(TextView(ctx).apply {
            text = title
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(ctx))
        }, LinearLayout.LayoutParams(0, WC, 1f))
        if (editable) {
            row.addView(TextView(ctx).apply {
                text = "编辑"
                textSize = 12f
                setTextColor(Ui.color(ctx, R.color.ink_4))
                setPadding(ctx.sdpI(10f), ctx.sdpI(4f), 0, ctx.sdpI(4f))
                isClickable = true
                setOnClickListener { editFavorites() }
                pressFeedback(0.94f)
            })
        }
        return row
    }

    /** 功能网格：2 列，成对各占半宽；最后落单的一个补等宽占位，保持同样宽度并独占一行 */
    private fun itemsGrid(items: List<String>): View {
        val ctx = context
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        items.chunked(2).forEachIndexed { rowIndex, pair ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            box.addView(row, LinearLayout.LayoutParams(MP, WC).apply {
                if (rowIndex > 0) topMargin = ctx.sdpI(10f)
            })
            pair.forEachIndexed { i, id ->
                row.addView(
                    itemCard(id),
                    LinearLayout.LayoutParams(0, WC, 1f).apply {
                        if (i == 0) rightMargin = ctx.sdpI(6f) else leftMargin = ctx.sdpI(6f)
                    },
                )
            }
            // 落单时补一个等宽隐形占位：让最后一张卡片保持半宽（和上面一样长），
            // 独占一行、右边留空，而不是被 weight 拉满整行显得长短不一。
            if (pair.size == 1) {
                row.addView(
                    View(ctx),
                    LinearLayout.LayoutParams(0, WC, 1f).apply { leftMargin = ctx.sdpI(6f) },
                )
            }
        }
        return box
    }

    /** 单个功能卡片：图标 + 标题 */
    private fun itemCard(id: String): View {
        val ctx = context
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(12f), ctx.sdpI(12f), ctx.sdpI(12f), ctx.sdpI(12f))
            background = if (dark) {
                Ui.rounded(ctx, Ui.color(ctx, R.color.card), 16f, 1f, Ui.color(ctx, R.color.hairline_2))
            } else {
                Ui.rounded(ctx, Color.WHITE, 16f)
            }
            elevation = if (dark) 0f else Ui.dpF(ctx, 2.5f)
            isClickable = true
            setOnClickListener { onOpenItem(id) }
            setOnLongClickListener { longPressItem(id); true }
            pressFeedback(0.965f)
        }
        val tint = tintOf(id)
        val iconBox = FrameLayout(ctx).apply {
            background = Ui.rounded(ctx, Ui.color(ctx, tint.first), 9f)
        }
        iconBox.addView(ImageView(ctx).apply {
            setImageResource(iconOf(id))
            setColorFilter(Ui.color(ctx, tint.second), android.graphics.PorterDuff.Mode.SRC_IN)
        }, FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })
        card.addView(iconBox, LinearLayout.LayoutParams(ctx.sdpI(38f), ctx.sdpI(38f)))
        card.addView(TextView(ctx).apply {
            text = itemTitle(id)
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Pal.ink(ctx))
            setPadding(ctx.sdpI(10f), 0, 0, 0)
        }, LinearLayout.LayoutParams(WC, WC))
        return card
    }

    /** 长按功能卡片：设为常用 / 从常用移除 */
    private fun longPressItem(id: String) {
        val ctx = context
        val name = itemTitle(id)
        val inFav = id in HomeGroups.favorites(ctx)
        val options = if (inFav) arrayOf("从常用移除") else arrayOf("设为常用")
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle(name)
            .setItems(options) { _, which ->
                val cur = HomeGroups.favorites(ctx).toMutableList()
                if (inFav) {
                    cur.remove(id)
                    HomeGroups.saveFavorites(ctx, cur)
                    renderGroups()
                    toast("已从常用移除「$name」")
                } else {
                    if (id !in cur) cur.add(id)
                    HomeGroups.saveFavorites(ctx, cur)
                    renderGroups()
                    toast("已设为常用")
                }
            }
            .show()
    }

    /** 卡片标题：功能 id 走 HomeGroups，插件 id 走 Plugins */
    private fun itemTitle(id: String): String =
        Plugins.CATALOG[id]?.name ?: HomeGroups.title(id)

    private fun iconOf(id: String): Int = when (id) {
        HomeGroups.ITEM_VPN -> R.drawable.ic_tool_shield
        HomeGroups.ITEM_MATERIALS -> R.drawable.ic_service_material
        HomeGroups.ITEM_PACKAGE -> R.drawable.ic_tool_package
        HomeGroups.ITEM_MAP -> R.drawable.ic_tool_map
        HomeGroups.ITEM_GEO -> R.drawable.ic_tool_geo
        HomeGroups.ITEM_GRADES -> R.drawable.ic_service_grades
        HomeGroups.ITEM_CALENDAR -> R.drawable.ic_service_calendar
        HomeGroups.ITEM_ROOMS -> R.drawable.ic_service_room
        HomeGroups.ITEM_BROWSER -> R.drawable.ic_course
        Plugins.ID_LOCK -> R.drawable.ic_tool_lock
        Plugins.ID_MAP -> R.drawable.ic_tool_map
        Plugins.ID_PICKUP -> R.drawable.ic_tool_package
        Plugins.ID_TIMETABLE -> R.drawable.ic_course
        Plugins.ID_DEVTEST -> R.drawable.ic_course
        else -> R.drawable.ic_tool_map
    }

    /** 图标配色（背景色资源, 前景色资源） */
    private fun tintOf(id: String): Pair<Int, Int> = when (id) {
        HomeGroups.ITEM_VPN -> R.color.tint_clay_bg to R.color.tint_clay_fg
        HomeGroups.ITEM_MATERIALS -> R.color.tint_purple_bg to R.color.tint_purple_fg
        HomeGroups.ITEM_PACKAGE -> R.color.tint_sand_bg to R.color.tint_sand_fg
        HomeGroups.ITEM_MAP -> R.color.tint_blue_bg to R.color.tint_blue_fg
        HomeGroups.ITEM_GEO -> R.color.tint_sage_bg to R.color.tint_sage_fg
        HomeGroups.ITEM_GRADES -> R.color.tint_blue_bg to R.color.tint_blue_fg
        HomeGroups.ITEM_CALENDAR -> R.color.tint_sage_bg to R.color.tint_sage_fg
        HomeGroups.ITEM_ROOMS -> R.color.tint_sand_bg to R.color.tint_sand_fg
        HomeGroups.ITEM_BROWSER -> R.color.tint_blue_bg to R.color.tint_blue_fg
        Plugins.ID_LOCK -> R.color.tint_purple_bg to R.color.tint_purple_fg
        Plugins.ID_MAP -> R.color.tint_blue_bg to R.color.tint_blue_fg
        Plugins.ID_PICKUP -> R.color.tint_sand_bg to R.color.tint_sand_fg
        Plugins.ID_TIMETABLE -> R.color.tint_clay_bg to R.color.tint_clay_fg
        Plugins.ID_DEVTEST -> R.color.tint_sage_bg to R.color.tint_sage_fg
        else -> R.color.tint_blue_bg to R.color.tint_blue_fg
    }

    /** 编辑常用：多选对话框，勾选要显示在常用里的功能 */
    private fun editFavorites() {
        val ctx = context
        val catalog = HomeGroups.selectableCatalog(ctx)
        val current = HomeGroups.favorites(ctx)
        val checked = BooleanArray(catalog.size) { catalog[it] in current }
        val labels = catalog.map { HomeGroups.title(it) }.toTypedArray()

        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("编辑常用")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNegativeButton("取消", null)
            .setPositiveButton("完成") { _, _ ->
                val picked = catalog.filterIndexed { i, _ -> checked[i] }
                // 自洽修复：勾选了插件却不在已安装列表（历史脏数据 / SP 被清）时，
                // 自动补装，否则会出现「常用里有插件卡、插件组整个消失」的分裂状态。
                picked.filter { it in Plugins.CATALOG && !Plugins.isInstalled(ctx, it) }
                    .forEach { Plugins.install(ctx, it) }
                HomeGroups.saveFavorites(ctx, picked)
                renderGroups()
                toast(if (picked.isEmpty()) "常用已清空" else "已更新常用")
            }
            .show()
    }

    private fun switchPanel(index: Int) {
        panelIndex = index
        segItems.forEachIndexed { i, tv ->
            val on = i == index
            tv.setTextColor(if (on) Pal.ink(context) else Ui.color(context, R.color.ink_4))
            tv.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
            tv.background = if (on) underline() else null
        }
        panels.forEachIndexed { i, v ->
            v.visibility = if (i == index) View.VISIBLE else View.GONE
            if (i == index) {
                v.animate().cancel()
                v.alpha = 0f
                v.translationY = context.sdp(8f).toInt().toFloat()
                v.animate().alpha(1f).translationY(0f).setDuration(320)
                    .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.9f, 0.28f, 1f)).start()
            }
        }
        if (index == 2) {
            scanPreview.activate()
        } else {
            scanPreview.deactivate()
        }
    }

    /** 选中项底部 2dp 描边（下划线） */
    private fun underline(): GradientDrawable {
        val ctx = context
        return object : GradientDrawable() {
            init {
                setColor(Color.TRANSPARENT)
                cornerRadius = 0f
                shape = RECTANGLE
            }

            override fun draw(canvas: Canvas) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Pal.ink(ctx)
                    strokeWidth = Ui.dpF(ctx, 2f)
                }
                val y = bounds.bottom - paint.strokeWidth / 2f
                canvas.drawLine(bounds.left.toFloat(), y, bounds.right.toFloat(), y, paint)
            }

            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        }
    }

    // ------------------------------------------------------------- NFC

    private fun buildNfcPanel(): View {
        val ctx = context
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(20f), ctx.sdpI(20f), ctx.sdpI(20f), ctx.sdpI(20f))
            background = Ui.rounded(ctx, Pal.card(ctx), 18f)
        }

        val pulseBox = FrameLayout(ctx).apply {
            background = Ui.oval(if (dark) Ui.color(ctx, R.color.card_2) else Color.WHITE)
        }
        pulseBox.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_nfc) },
            FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })
        card.addView(pulseBox, LinearLayout.LayoutParams(ctx.sdpI(64f), ctx.sdpI(64f)))

        card.addView(TextView(ctx).apply {
            text = "靠近读卡器即可通行"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(ctx))
            setPadding(0, ctx.sdpI(16f), 0, 0)
        })
        card.addView(TextView(ctx).apply {
            text = "保持屏幕点亮，将手机背面贴近校园终端"
            mono(13f)
            letterSpacing = 0.02f
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(0, ctx.sdpI(6f), 0, 0)
            setLineSpacing(0f, 1.6f)
        })

        card.addView(TextView(ctx).apply {
            text = "功能逐步开放"
            textSize = 13f
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(0, ctx.sdpI(16f), 0, 0)
        })
        return card
    }

    // ------------------------------------------------------------- 扫码

    private fun buildScanPanel(): View {
        val ctx = context
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        // 取景区域放大到接近方形，整块是摄像头实时画面
        val scan = FrameLayout(ctx).apply {
            background = Ui.rounded(ctx, Ui.color(ctx, R.color.card_2), 20f)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, ctx.sdp(20f))
                }
            }
        }
        box.addView(scan, LinearLayout.LayoutParams(MP, ctx.sdpI(300f)))

        scanPreview = CameraPreview(ctx)
        scan.addView(scanPreview, FrameLayout.LayoutParams(MP, MP))
        scanPreview.onNeedPermission = { onRequestCamera() }
        scanPreview.onPreviewReady = { scanHint.visibility = View.GONE }

        val size = ctx.sdpI(206f)
        scan.addView(ScanBracket(ctx), FrameLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER })

        scanHint = TextView(ctx).apply {
            text = "点此开启相机"
            textSize = 13f
            setTextColor(Color.WHITE)
            background = Ui.rounded(ctx, 0x99000000.toInt(), 999f)
            setPadding(ctx.sdpI(14f), ctx.sdpI(8f), ctx.sdpI(14f), ctx.sdpI(8f))
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { onRequestCamera() }
            pressFeedback(0.94f)
        }
        scan.addView(scanHint, FrameLayout.LayoutParams(WC, WC).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = ctx.sdpI(18f)
        })

        box.addView(TextView(ctx).apply {
            text = "对准场景二维码，自动打开对应服务"
            mono(13f)
            setTextColor(Ui.color(ctx, R.color.ink_3))
            gravity = Gravity.CENTER
            setPadding(0, ctx.sdpI(14f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))
        return box
    }

    /** 相机权限结果由 MainActivity 转发过来 */
    fun onCameraPermissionResult(granted: Boolean) {
        if (!granted) {
            scanHint.text = "相机权限未开启 · 点此重试"
            scanHint.visibility = View.VISIBLE
            toast("需要相机权限才能取景")
            return
        }
        scanHint.visibility = View.GONE
        scanPreview.onPermissionResult(true)
    }

    /** Activity 回到前台：若正停在扫码面板就恢复取景 */
    fun onHostResume() {
        if (panelIndex == 2) scanPreview.activate()
    }

    /** Activity 退到后台：立刻释放相机 */
    fun onHostPause() {
        scanPreview.deactivate()
    }

    fun onHostDestroy() {
        scanPreview.release()
    }

    private fun divider(): View = View(context).apply {
        setBackgroundColor(Ui.color(context, R.color.hairline_2))
        layoutParams = LinearLayout.LayoutParams(MP, Ui.dp(context, 1f))
    }

    private fun infoRow(name: String, value: String): View {
        val ctx = context
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.sdpI(13f), 0, ctx.sdpI(13f))
            addView(TextView(ctx).apply {
                text = name
                textSize = 15f
                setTextColor(Pal.ink(ctx))
            }, LinearLayout.LayoutParams(0, WC, 1f))
            addView(TextView(ctx).apply {
                text = value
                mono(13f)
                setTextColor(Ui.color(ctx, R.color.ink_3))
            })
        }
    }

    /** 扫码取景框：四角 L 形 + 上下往复的扫描线（画在摄像头画面之上） */
    private class ScanBracket(context: Context) : View(context) {

        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = Ui.dpF(context, 3f)
            color = Color.WHITE
            setShadowLayer(Ui.dpF(context, 3f), 0f, 0f, 0x66000000.toInt())
        }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeWidth = Ui.dpF(context, 2f)
            color = Ui.color(context, R.color.accent)
        }
        private var phase = 0f

        private val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2200
            repeatCount = android.animation.ValueAnimator.INFINITE
            repeatMode = android.animation.ValueAnimator.REVERSE
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        }

        init {
            setWillNotDraw(false)
            setLayerType(LAYER_TYPE_SOFTWARE, null)
            animator.start()
        }

        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val len = width * 0.17f
            val p = stroke.strokeWidth / 2f
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawLine(p, p, p, p + len, stroke)
            canvas.drawLine(p, p, p + len, p, stroke)
            canvas.drawLine(w - p, p, w - p, p + len, stroke)
            canvas.drawLine(w - p, p, w - p - len, p, stroke)
            canvas.drawLine(p, h - p, p, h - p - len, stroke)
            canvas.drawLine(p, h - p, p + len, h - p, stroke)
            canvas.drawLine(w - p, h - p, w - p, h - p - len, stroke)
            canvas.drawLine(w - p, h - p, w - p - len, h - p, stroke)

            val y = h * (0.14f + 0.70f * phase)
            line.alpha = 230
            canvas.drawLine(w * 0.10f, y, w * 0.90f, y, line)
            line.alpha = 80
            val gap = Ui.dpF(context, 4f)
            canvas.drawLine(w * 0.10f, y - gap, w * 0.90f, y - gap, line)
            line.alpha = 255
        }
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
