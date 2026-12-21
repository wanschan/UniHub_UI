package com.example.applicationoneapp

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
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
import com.example.applicationoneapp.ui.AiAssistantActivity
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
import com.example.applicationoneapp.ui.UserProfileActivity
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.ui.page.CirclesPage
import com.example.applicationoneapp.ui.page.HomeOverviewPage
import com.example.applicationoneapp.ui.page.HomePage
import com.example.applicationoneapp.ui.page.MePage
import com.example.applicationoneapp.ui.page.TimetablePage
import com.example.applicationoneapp.ui.sheet.Sheets
import com.example.applicationoneapp.ui.widget.PageBackdrop
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.AvatarEditor
import com.example.applicationoneapp.ui.widget.SheetController
import com.example.applicationoneapp.ui.widget.TabBar
import com.example.applicationoneapp.ui.widget.ToastView
import com.example.applicationoneapp.ui.widget.aiEntryButton
import com.example.applicationoneapp.ui.widget.sdpI

class MainActivity : AppCompatActivity() {

    private lateinit var pagesBox: FrameLayout
    private lateinit var tabBar: TabBar
    private lateinit var toast: ToastView
    private lateinit var aiButton: View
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

    // 「我」页点头像：选图 → 压缩 → 上传 → 写 profiles → 刷新本页头像
    private val avatarPicker = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        toast.show("正在上传头像…")
        try {
            val b64 = AvatarEditor.encode(this, uri)
            AvatarEditor.uploadAndSave(
                context = this,
                base64 = b64,
                ownerId = AuthStore.email(this).ifBlank { "anonymous" },
                displayName = AuthStore.displayName(this),
                onDone = { mePage.refreshAvatar(); toast.show("头像已更新") },
                onError = { toast.show("上传失败：$it") },
            )
        } catch (e: Exception) {
            toast.show("读取失败：${e.message}")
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

        // 首帧布局完成后：二级页面落点需要窗口就绪才 startActivity；
        // 直接落在「我」时补一次设置刷新（正常切页是由 go() 做的）
        if (savedInstanceState == null) {
            pagesBox.post {
                if (current == 3 && ::mePage.isInitialized) mePage.refreshSettings()
                applyStartTarget()
            }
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
        // 「首页」Tab 的两态：点进去先看总览层（最近的作业 / 最近要上的课 / 常用工具），
        // 再点一次回到首页本体（Today + 工具启动 / 常用 / 插件列表）。
        // 从别的 Tab 点「首页」也算「点进去」→ 直接落到总览层。
        tabBar.onSelect = { index ->
            when {
                index != 0 -> go(index)
                current != 0 -> {
                    // 从别的 Tab 点回「首页」：总览层用与换页相同的水平平移进入，
                    // 不再是淡入（淡入会把底下的平移动画盖掉，看着像「不是平移」）
                    val dir = if (0 > current) 1 else -1
                    go(0)
                    showOverview(fromDir = dir)
                }
                else -> toggleOverview()
            }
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

        // 全局唯一的右上角 AI 助手入口：不放在任何可滑动 / 可被总览层覆盖的页面里，
        // 避免从别的 Tab 回首页时「首页本体先露一枚，总览层又滑来一枚把它盖住」。
        // 位置与原来首页标题区 / 总览层的入口保持一致（top 56 - 12 = 44dp，右 20dp）。
        aiButton = aiEntryButton(this) { openAi() }
        rootView.addView(aiButton, FrameLayout.LayoutParams(sdpI(44f), sdpI(44f)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = sdpI(44f)
            rightMargin = sdpI(20f)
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
            onOpenAuthor = { post -> openAuthor(post) },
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
            // 「更多 → GitHub 直连」走系统浏览器，不经过内置 WebView
            onGithub = { openExternal(GITHUB_HOME) },
            onEditAvatar = { editAvatar() },
        )
        pages = listOf(homePage, timetablePage, circlesPage, mePage)

        // 首页总览：叠在四个 Tab 之上的一层（不新开 Activity，底部导航条原地不动）。
        // 默认隐藏，在「首页」Tab 上再点一次「首页」时滑出。
        overviewPage = HomeOverviewPage(
            this,
            onOpenItem = { id -> openItem(id) },
            // 「更多」= 收起总览层，回到首页本体（工具启动 / 常用 / 插件那个列表），
            // 不走插件库页面
            onOpenMore = { hideOverview() },
        )
        overviewPage.visibility = View.GONE

        // 导航条浮在内容上（56 + 底边距 14 + 呼吸 12），页面底部让出这段高度
        pages.forEach { it.setFloatingBarInset(sdpI(82f)) }

        // 启动落点先算出来，第一帧就让目标页在位——否则会先画一帧首页本体再切，
        // 视觉上就是「闪一下」。
        val startTarget = StartPrefs.resolve(this)
        val startTab = when (startTarget) {
            StartPrefs.TAB_TIMETABLE -> 1
            StartPrefs.TAB_CIRCLES -> 2
            StartPrefs.TAB_ME -> 3
            else -> 0
        }
        current = startTab

        pages.forEachIndexed { i, page ->
            pagesBox.addView(page, FrameLayout.LayoutParams(MP, MP))
            val on = i == startTab
            page.alpha = if (on) 1f else 0f
            page.visibility = if (on) View.VISIBLE else View.INVISIBLE
            page.z = if (on) 3f else 1f
            // 固定底栏（如「获取插件」）必须与 sheet 同步平移，否则切页时
            // sheet 划走了它却停在原地，等动画结束才随整页 INVISIBLE——即短暂暂留。
            page.sheet.translationX = if (on) 0f else resources.displayMetrics.widthPixels.toFloat()
            page.footer.translationX = if (on) 0f else resources.displayMetrics.widthPixels.toFloat()
        }

        // 总览层最后加：压在所有 Tab 之上、TabBar 之下（TabBar 是 root 的子 View，后加的更靠上）
        pagesBox.addView(overviewPage, FrameLayout.LayoutParams(MP, MP))
        overviewPage.z = 5f

        // 启动页 = 首页：总览层在 setContentView 之前就位，首帧直接是总览，
        // 不会出现「先闪一帧 Today 再淡入」。
        if (startTarget == StartPrefs.TAB_HOME) showOverview(animated = false)

        setContentView(rootView)
        setupSystemBars(rootView)
        tabBar.select(startTab)
        aiButton.visibility = if (startTab == 0) View.VISIBLE else View.GONE
    }

    /**
     * 启动页里「二级页面」这类落点：需要窗口就绪后 startActivity，所以在首帧后执行。
     * Tab 类落点（首页 / 课表 / 圈子 / 我）已在 [buildUi] 里直接摆好，这里不用再切。
     */
    private fun applyStartTarget() {
        when (StartPrefs.resolve(this)) {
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

    /** 打开 AI 助手：整页原地淡入，彩色边框自身从四周向屏幕内显现 */
    private fun openAi() {
        startActivity(Intent(this, AiAssistantActivity::class.java))
        overridePendingTransition(R.anim.ai_fade_in, 0)
    }

    /**
     * 用系统浏览器打开外链（ACTION_VIEW + http/https，交给默认浏览器 / Chrome 自定义标签），
     * 不走内置 [BrowserActivity]。没有能处理该链接的应用时给一条提示。
     */
    private fun openExternal(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val handled = runCatching { startActivity(intent) }.isSuccess
        if (!handled) toast.show("没找到可用的浏览器")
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

    /** 打开发帖人主页（头像 / 昵称点进来） */
    private fun openAuthor(post: CirclesApi.RemotePost) {
        startActivity(Intent(this, UserProfileActivity::class.java).apply {
            putExtra(UserProfileActivity.EXTRA_OWNER_ID, post.ownerId)
            putExtra(UserProfileActivity.EXTRA_AUTHOR_NAME, post.authorName)
            putExtra(UserProfileActivity.EXTRA_AVATAR_URL, post.authorAvatar)
        })
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    /** 「我」页换头像：相册选图或恢复默认 */
    private fun editAvatar() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("设置头像")
            .setItems(arrayOf("从相册选择", "恢复默认头像")) { _, which ->
                when (which) {
                    0 -> avatarPicker.launch("image/*")
                    1 -> AvatarEditor.clear(
                        context = this,
                        ownerId = AuthStore.email(this).ifBlank { "anonymous" },
                        displayName = AuthStore.displayName(this),
                        onDone = { mePage.refreshAvatar(); toast.show("已恢复默认头像") },
                        onError = { toast.show("恢复失败：$it") },
                    )
                }
            }
            .show()
    }

    /**
     * 首页 Tab 再点一次：显示 / 收起首页总览层。
     *
     * 这一层在 pagesBox 里、TabBar 之外——导航条不受影响，依旧是原来那条悬浮玻璃药丸。
     */
    private fun toggleOverview() {
        if (overviewShown) hideOverview() else showOverview()
    }

    /**
     * 显示总览层。
     *
     * @param animated false = 直接落位（启动页用，避免先闪一帧首页本体）
     * @param fromDir  +1 / -1 时不用淡入，改为整层沿水平方向平移进来，位移、时长、曲线
     *                 与 [go] 的 Tab 切换一致，观感就是一次正常的「平移换页」；
     *                 0 = 淡入 + 轻微上抬（首页本体再点一次时用）
     */
    private fun showOverview(animated: Boolean = true, fromDir: Int = 0) {
        if (overviewShown) return
        overviewShown = true
        overviewPage.onShow()
        overviewPage.animate().cancel()
        overviewPage.visibility = View.VISIBLE
        if (!animated) {
            // 启动页直接落位：不做淡入，避免先闪一帧首页本体
            overviewPage.alpha = 1f
            overviewPage.translationY = 0f
            overviewPage.translationX = 0f
            return
        }
        if (fromDir != 0) {
            // 与 go() 里 sheet 的换页动画同参数：同一屏幕宽度、420ms、同一条 PathInterpolator
            overviewPage.alpha = 1f
            overviewPage.translationY = 0f
            overviewPage.translationX = fromDir * resources.displayMetrics.widthPixels.toFloat()
            overviewPage.animate().translationX(0f).setDuration(420)
                .setInterpolator(android.view.animation.PathInterpolator(0.34f, 0.72f, 0.24f, 1f))
                .start()
            return
        }
        overviewPage.translationX = 0f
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
                .withEndAction {
                    if (!overviewShown) {
                        // 复位平移量：否则下次以平移方式打开会从错误位置起步
                        overviewPage.visibility = View.GONE
                        overviewPage.translationX = 0f
                        overviewPage.translationY = 0f
                    }
                }
                .start()
        } else {
            overviewPage.visibility = View.GONE
            overviewPage.translationX = 0f
            overviewPage.translationY = 0f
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
        aiButton.visibility = if (target == 0) View.VISIBLE else View.GONE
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
        aiButton.visibility = if (target == 0) View.VISIBLE else View.GONE
        if (target == 3) mePage.playHeadEntrance()
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2

/** 「我 → 更多 → GitHub 直连」用系统浏览器打开的目标地址 */
private const val GITHUB_HOME = "https://github.com"
