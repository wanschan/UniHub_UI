package com.example.applicationoneapp

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.StartPrefs
import com.example.applicationoneapp.data.CirclesApi
import com.example.applicationoneapp.ui.BrowserActivity
import com.example.applicationoneapp.ui.CalendarActivity
import com.example.applicationoneapp.ui.CampusMapActivity
import com.example.applicationoneapp.ui.ComposePostActivity
import com.example.applicationoneapp.ui.EmptyRoomActivity
import com.example.applicationoneapp.ui.GradesActivity
import com.example.applicationoneapp.ui.ItemRouter
import com.example.applicationoneapp.ui.LoginActivity
import com.example.applicationoneapp.ui.MaterialsActivity
import com.example.applicationoneapp.ui.PluginsActivity
import com.example.applicationoneapp.ui.PostDetailActivity
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.ui.page.CirclesPage
import com.example.applicationoneapp.ui.page.HomeOverviewPage
import com.example.applicationoneapp.ui.page.HomePage
import com.example.applicationoneapp.ui.page.MePage
import com.example.applicationoneapp.ui.page.TimetablePage
import com.example.applicationoneapp.ui.sheet.Sheets
import com.example.applicationoneapp.ui.widget.PageBackdrop
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.SheetController
import com.example.applicationoneapp.ui.widget.TabBar
import com.example.applicationoneapp.ui.widget.ToastView
import com.example.applicationoneapp.ui.widget.sdpI

class MainActivity : AppCompatActivity() {

    private lateinit var pagesBox: FrameLayout
    private lateinit var tabBar: TabBar
    private lateinit var toast: ToastView
    private lateinit var pages: List<PageShell>
    private lateinit var mePage: MePage
    private lateinit var timetablePage: TimetablePage
    private lateinit var circlesPage: CirclesPage

    private var current = 0
    private var animating = false
    private val sheetController by lazy { SheetController(this) }

    private lateinit var homePage: HomePage

    /** 首页总览层：盖在首页之上，底部导航条仍由 TabBar 独立负责，保持原样不动 */
    private lateinit var overviewPage: HomeOverviewPage
    private var overviewShown = false

    private val requestCamera = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> homePage.onCameraPermissionResult(granted) }

    // 发布页 / 详情页返回后，若有变更则刷新圈子流
    private val composeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == ComposePostActivity.RESULT_PUBLISHED) {
            circlesPage.refreshFromHost()
        }
    }

    private val detailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        when (result.resultCode) {
            PostDetailActivity.RESULT_DELETED,
            PostDetailActivity.RESULT_CHANGED,
            -> circlesPage.refreshFromHost()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        // 未登录不进主界面（正常流程由开场页分流，这里只兜底）
        if (!AuthStore.isLoggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        buildUi()
        registerBackCallback()

        // 首帧布局完成后再按「启动页面」偏好跳转，否则切换动画拿到的宽度是 0
        if (savedInstanceState == null) {
            pagesBox.post { applyStartTarget() }
        }
    }

    /** 返回逻辑：先关弹层 → 回首页 → 退出（走 OnBackPressedDispatcher，兼容手势返回） */
    private fun registerBackCallback() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    // 总览层在最上面：先收起它，不退出、不切 Tab
                    overviewShown -> hideOverview()
                    sheetController.isShowing() -> sheetController.dismiss()
                    current != 0 -> go(0)
                    else -> {
                        // 关掉自己再重新派发，让系统正常结束 Activity（含 predictive back 动画）
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun buildUi() {
        val rootView = FrameLayout(this)
        rootView.background = PageBackdrop(this)

        // 页面铺满全屏（含导航条后方），导航条做成悬浮层压在内容上
        pagesBox = FrameLayout(this)
        rootView.addView(pagesBox, FrameLayout.LayoutParams(MP, MP))

        // 悬浮玻璃导航：距底 14dp、左右各 14dp，高 56dp
        tabBar = TabBar(this)
        // 「首页」Tab 二次点击 = 显示 / 收起首页总览层（不跳页，底部导航条保持原样）。
        tabBar.onSelect = { index ->
            if (index == 0 && current == 0) toggleOverview() else go(index)
        }
        rootView.addView(tabBar, FrameLayout.LayoutParams(MP, sdpI(56f)).apply {
            gravity = Gravity.BOTTOM
            leftMargin = sdpI(14f)
            rightMargin = sdpI(14f)
            bottomMargin = sdpI(14f)
        })

        toast = ToastView(this)
        rootView.addView(toast, FrameLayout.LayoutParams(WC, WC).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = sdpI(120f)
        })

        homePage = HomePage(
            this,
            toast = { msg -> toast.show(msg) },
            onOpenMap = { openMap() },
            onGetPlugins = { openPage(PluginsActivity::class.java) },
            onMenu = { toast.show("更多入口即将开放（Demo）") },
            onOpenItem = { id -> openItem(id) },
            onRequestCamera = { requestCamera.launch(Manifest.permission.CAMERA) },
        )
        timetablePage = TimetablePage(this) { msg -> toast.show(msg) }
        circlesPage = CirclesPage(
            this,
            toast = { msg -> toast.show(msg) },
            onCompose = { openCompose() },
            onOpenDetail = { post -> openDetail(post) },
        )
        mePage = MePage(
            context = this,
            onSettings = { showSheet { it.settings() } },
            onEditGroups = { showSheet { it.editGroups() } },
            onFaq = { showSheet { it.faq() } },
            onAbout = { showSheet { it.about() } },
            onPrivacy = { showSheet { it.privacy() } },
            onContact = { showSheet { it.contact() } },
            onVip = { showSheet { it.vip() } },
        )
        pages = listOf(homePage, timetablePage, circlesPage, mePage)

        // 首页总览：叠在四个 Tab 之上的一层（不新开 Activity，底部导航条原地不动）。
        // 默认隐藏，在「首页」Tab 上再点一次「首页」时滑出。
        overviewPage = HomeOverviewPage(
            this,
            onOpenItem = { id -> openItem(id) },
            onOpenMore = { openPage(PluginsActivity::class.java) },
        )
        overviewPage.visibility = View.GONE

        // 导航条浮在内容上（56 + 底边距 14 + 呼吸 12），页面底部让出这段高度
        pages.forEach { it.setFloatingBarInset(sdpI(82f)) }

        pages.forEach { page ->
            pagesBox.addView(page, FrameLayout.LayoutParams(MP, MP))
            page.alpha = 0f
            page.visibility = View.INVISIBLE
            page.sheet.translationX = resources.displayMetrics.widthPixels.toFloat()
            // 固定底栏（如「获取插件」）必须与 sheet 同步平移，否则切页时
            // sheet 划走了它却停在原地，等动画结束才随整页 INVISIBLE——即短暂暂留。
            page.footer.translationX = resources.displayMetrics.widthPixels.toFloat()
        }
        pages[0].alpha = 1f
        pages[0].visibility = View.VISIBLE
        pages[0].sheet.translationX = 0f
        pages[0].footer.translationX = 0f

        // 总览层最后加：压在所有 Tab 之上、TabBar 之下（TabBar 是 root 的子 View，后加的更靠上）
        pagesBox.addView(overviewPage, FrameLayout.LayoutParams(MP, MP))
        overviewPage.z = 5f

        setContentView(rootView)
        setupSystemBars(rootView)
        tabBar.select(0)
    }

    /** 按设置里的「启动页面」落到指定 Tab 或二级页面 */
    private fun applyStartTarget() {
        when (StartPrefs.resolve(this)) {
            StartPrefs.TAB_TIMETABLE -> go(1)
            StartPrefs.TAB_CIRCLES -> go(2)
            StartPrefs.TAB_ME -> go(3)
            StartPrefs.PAGE_GRADES -> openPage(GradesActivity::class.java)
            StartPrefs.PAGE_CALENDAR -> openPage(CalendarActivity::class.java)
            StartPrefs.PAGE_ROOMS -> openPage(EmptyRoomActivity::class.java)
            StartPrefs.PAGE_MATERIALS -> openPage(MaterialsActivity::class.java)
            StartPrefs.PAGE_BROWSER -> openPage(BrowserActivity::class.java)
            else -> Unit
        }
    }

    override fun onResume() {
        super.onResume()
        // 从内置浏览器导入完回来，课表数据变了才重画
        if (::timetablePage.isInitialized) timetablePage.reloadIfChanged()
        if (::homePage.isInitialized) {
            homePage.onHostResume()
            // 从插件库「获取/移除」后回来，首页插件区同步刷新
            homePage.refreshGroups()
        }
        // 总览层还开着（如从「更多」进插件库又返回）：重读作业 / 课表 / 常用
        if (::overviewPage.isInitialized && overviewShown) overviewPage.onShow()
    }

    override fun onPause() {
        if (::homePage.isInitialized) homePage.onHostPause()
        super.onPause()
    }

    override fun onDestroy() {
        if (::homePage.isInitialized) homePage.onHostDestroy()
        super.onDestroy()
    }

    private fun setupSystemBars(root: View) {
        // 状态栏 / 导航栏底色由主题（android:statusBarColor 等）声明为透明，
        // API 35+ 已废弃 Window.setStatusBarColor，不再在代码里设置。
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        val light = !ThemePrefs.isDark(this)
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }
    }

    /** 打开二级页面（校园服务 / 浏览器等）；url 非空时作为浏览器起始页传入 */
    private fun openPage(cls: Class<*>, url: String? = null) {
        val i = Intent(this, cls)
        if (!url.isNullOrBlank()) i.putExtra(BrowserActivity.EXTRA_URL, url)
        startActivity(i)
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    /** 打开实景地图（首页「校园地图」工具与插件库入口共用） */
    private fun openMap() {
        openPage(CampusMapActivity::class.java)
    }

    /** 打开发布动态页（从底部抽出） */
    private fun openCompose() {
        composeLauncher.launch(Intent(this, ComposePostActivity::class.java))
        overridePendingTransition(R.anim.slide_in_bottom, 0)
    }

    /** 打开动态详情页 */
    private fun openDetail(post: CirclesApi.RemotePost) {
        val json = org.json.JSONObject().apply {
            put("id", post.id)
            put("circle", post.circle)
            put("authorName", post.authorName)
            put("ownerId", post.ownerId)
            put("content", post.content)
            put("images", org.json.JSONArray(post.images))
            put("likeCount", post.likeCount)
            put("commentCount", post.commentCount)
            put("likedByMe", post.likedByMe)
            put("createdAt", post.createdAt)
        }
        val i = Intent(this, PostDetailActivity::class.java)
        i.putExtra(PostDetailActivity.EXTRA_POST, json.toString())
        detailLauncher.launch(i)
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    /**
     * 首页 Tab 再点一次：显示 / 收起首页总览层。
     *
     * 这一层在 pagesBox 里、TabBar 之外——导航条不受影响，依旧是原来那条悬浮玻璃药丸。
     */
    private fun toggleOverview() {
        if (overviewShown) hideOverview() else showOverview()
    }

    private fun showOverview() {
        overviewShown = true
        overviewPage.onShow()
        overviewPage.animate().cancel()
        overviewPage.visibility = View.VISIBLE
        overviewPage.alpha = 0f
        overviewPage.translationY = sdpI(20f).toFloat()
        overviewPage.animate().alpha(1f).translationY(0f).setDuration(300)
            .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.9f, 0.28f, 1f))
            .start()
    }

    private fun hideOverview(animated: Boolean = true) {
        if (!overviewShown) return
        overviewShown = false
        overviewPage.onHide()
        overviewPage.animate().cancel()
        if (animated) {
            overviewPage.animate().alpha(0f).translationY(sdpI(14f).toFloat()).setDuration(180)
                .withEndAction { if (!overviewShown) overviewPage.visibility = View.GONE }
                .start()
        } else {
            overviewPage.visibility = View.GONE
        }
    }

    /** 首页「组」里某个功能被点击：路由统一在 [ItemRouter]，与首页总览页共用同一份 */
    private fun openItem(id: String) {
        ItemRouter.open(this, id) { msg -> toast.show(msg) }
    }

    /** 打开底部弹层；每次新建 Sheets，往弹层容器里追加内容 */
    private fun showSheet(block: (Sheets) -> Unit) {
        sheetController.show { container ->
            val sheets = Sheets(
                this,
                { msg -> toast.show(msg) },
                { sheetController.dismiss() },
                onOpenMap = {
                    sheetController.dismiss()
                    openMap()
                },
                onGroupsChanged = { homePage.refreshGroups() },
            )
            sheets.reset(container)
            block(sheets)
        }
    }

    /** 切换 Tab：标题区固定不动，只有下方纸面按方向平移 */
    private fun go(target: Int) {
        if (target !in pages.indices) return
        // 切 Tab 时先收掉总览层，否则它会盖住目标页
        if (overviewShown) hideOverview(animated = false)
        tabBar.select(target)
        if (target == current) return
        if (animating) {
            snapTo(target)
            return
        }

        val from = pages[current]
        val to = pages[target]
        val dir = if (target > current) 1 else -1
        val widthPx = resources.displayMetrics.widthPixels.toFloat()
        val path = android.view.animation.PathInterpolator(0.34f, 0.72f, 0.24f, 1f)

        to.body.scrollTo(0, 0)
        to.visibility = View.VISIBLE
        to.alpha = 1f
        to.sheet.translationX = dir * widthPx
        to.footer.translationX = dir * widthPx
        to.z = 3f
        from.z = 2f

        // 旧标题让位，避免两页标题叠在一起
        from.head.animate().alpha(0f).setDuration(130).start()
        to.head.alpha = 1f

        animating = true
        to.sheet.animate().translationX(0f).setDuration(420).setInterpolator(path)
            .withEndAction {
                from.visibility = View.INVISIBLE
                from.alpha = 0f
                from.head.alpha = 1f
                from.sheet.translationX = widthPx
                from.footer.translationX = widthPx
                from.z = 1f
                animating = false
            }.start()
        to.footer.animate().translationX(0f).setDuration(420).setInterpolator(path).start()
        from.sheet.animate().translationX(-dir * widthPx).setDuration(420).setInterpolator(path).start()
        from.footer.animate().translationX(-dir * widthPx).setDuration(420).setInterpolator(path).start()

        current = target
        if (target == 3) {
            mePage.refreshSettings()
            mePage.playHeadEntrance()
        }
    }

    private fun snapTo(target: Int) {
        val widthPx = resources.displayMetrics.widthPixels.toFloat()
        pages.forEachIndexed { i, page ->
            page.sheet.animate().cancel()
            page.footer.animate().cancel()
            page.visibility = if (i == target) View.VISIBLE else View.INVISIBLE
            page.alpha = if (i == target) 1f else 0f
            page.head.alpha = 1f
            page.sheet.translationX = if (i == target) 0f else widthPx
            page.footer.translationX = if (i == target) 0f else widthPx
        }
        animating = false
        current = target
        if (target == 3) mePage.playHeadEntrance()
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
