<div align="center">

# UniHub · 校联

**一个 100% 原生 Kotlin、界面零 Layout XML 的校园生活 App**

课程表 · NFC 打卡 · 扫码直达 · 校园圈子 · 订阅会员 · 邮箱验证码登录 · 3D 实景校区

![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)
![minSdk](https://img.shields.io/badge/minSdk-24-3DDC84?logo=android&logoColor=white)
![targetSdk](https://img.shields.io/badge/targetSdk-37-3DDC84?logo=android&logoColor=white)
![No XML](https://img.shields.io/badge/Layout-XML%20Free-E8663A)
![version](https://img.shields.io/badge/version-26w52a-E8663A)
![License](https://img.shields.io/badge/License-未声明-lightgrey)

</div>

<p align="center">
  <a href="#功能清单">功能清单</a> ·
  <a href="#技术实现要点">技术实现要点</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#更新公告">更新公告</a> ·
  <a href="CHANGELOG.md">完整更新日志</a>
</p>

---

## 这是什么

UniHub 是一个校园生活类 App 的高保真实现。它先有一份纯 HTML/CSS 的交互原型（放在 [`design/`](design/)），再被逐屏、逐动效地翻译成**原生 Android 代码**。

与常见的「WebView 套壳」做法不同，除「实景地图」这一页要用 WebView 承载 three.js 的 3D 场景外，其余每一寸界面都是真实的 Android View：

- **界面没有 layout XML**——整棵 View 树在 Kotlin 里搭出来，尺寸、圆角、间距、阴影全部代码化（`res/layout` 里只留了一份通知栏「流体云」卡片 `notification_fluid_cloud.xml`）
- **自定义 View 绘制**——登录页的墨色晕染、扫码框的往复扫描线、课表网格线都是 `onDraw` 画出来的
- **原生动效**——`ValueAnimator` + 三次贝塞尔缓动复刻原型的时间轴，不是 CSS transition 的近似
- **跟随系统的亮暗主题**——`values/` 与 `values-night/` 双份色板，切换后立即生效并持久化
- **真实登录流程**——邮箱收 6 位验证码才能进主界面，登录态落盘，重启免登录

共 **23 297 行 Kotlin / 60 个主源文件**（`app/src/main` 下 `.kt` 合计），另有 4 个 JVM 测试源文件、**42 个单元测试**（课表 / 成绩 / 作业解析器，另含 1 个模板用例）；无第三方 UI 库（除 Material Components 与 AppCompat），网络层只有 `HttpURLConnection`。

---

## 效果预览

<table>
  <tr>
    <td align="center"><b>开屏</b><br/><img src="screenshots/00-splash.png" width="200"/></td>
    <td align="center"><b>登录引导</b><br/><img src="screenshots/01-login.png" width="200"/></td>
    <td align="center"><b>首页 · 总览</b><br/><img src="screenshots/02-home.png" width="200"/></td>
  </tr>
  <tr>
    <td align="center"><b>首页 · 工具启动</b><br/><img src="screenshots/12-home-body.png" width="200"/></td>
    <td align="center"><b>课表</b><br/><img src="screenshots/03-timetable.png" width="200"/></td>
    <td align="center"><b>圈子</b><br/><img src="screenshots/04-circles.png" width="200"/></td>
  </tr>
  <tr>
    <td align="center"><b>我</b><br/><img src="screenshots/05-me.png" width="200"/></td>
    <td align="center"><b>AI 助手</b><br/><img src="screenshots/13-ai.png" width="200"/></td>
    <td align="center"><b>3D 实景校区</b><br/><img src="screenshots/14-campus.png" width="200"/></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center"><b>资料库</b><br/><img src="screenshots/17-library.png" width="200"/></td>
    <td align="center"><b>内置 PDF 阅读器</b><br/><img src="screenshots/18-pdf.png" width="200"/></td>
    <td align="center"><b>成绩单</b><br/><img src="screenshots/15-grades.png" width="200"/></td>
  </tr>
  <tr>
    <td align="center"><b>学习通作业</b><br/><img src="screenshots/16-homework.png" width="200"/></td>
    <td align="center"><b>插件库</b><br/><img src="screenshots/10-plugins.png" width="200"/></td>
    <td align="center"><b>全局设置</b><br/><img src="screenshots/08-settings.png" width="200"/></td>
  </tr>
  <tr>
    <td align="center"><b>常见问题</b><br/><img src="screenshots/07-faq.png" width="200"/></td>
    <td align="center"><b>订阅服务</b><br/><img src="screenshots/11-subscription.png" width="200"/></td>
    <td align="center"><b>暗色 · 首页</b><br/><img src="screenshots/09-home-dark.png" width="200"/></td>
  </tr>
  <tr>
    <td align="center"><b>暗色 · 登录</b><br/><img src="screenshots/06-login-dark.png" width="200"/></td>
    <td></td>
    <td></td>
  </tr>
</table>

> 以上均为 1240 × 2772 模拟器实机截图（Android 14），不是设计稿。

---

## 功能清单

### 开屏与登录

开屏动画（`LaunchActivity`）每次启动都播：

- 纯白底中央 Logo 淡入，并做一次呼吸缩放（0.94 → 1.06 → 1.0）
- Logo 下方浮出 `UNIHUB` 字样
- 开屏固定白底 + 深色状态栏 / 导航栏图标，不读亮暗主题
- 约 1250 ms 后按登录态分流：已登录进主界面，未登录进登录页
- 点击屏幕任意处可跳过动画

登录（`LoginActivity`）只在未登录时出现，承接开屏的白底（进入后展开墨色晕染、顶部 `Hello`），所以转场是淡入而不是滑入：

- **两步式**：先填校园邮箱 → 再把收到的 6 位验证码填进去
- 验证码 `SecureRandom` 生成，5 分钟有效、60 秒重发冷却、最多输错 5 次
- 邮箱格式、验证码长度即时校验；出错时输入框横向抖动，底部给出剩余次数
- 验证码走 Brevo 事务邮件接口发送；debug 包在邮件发不出去时会把本次验证码直接显示在界面上，方便联调
- 登录成功写入本机（`AuthStore`），下次启动直接进主界面；「我」页可退出登录

### 首页

- 右上角**唯一一枚 AI 助手入口**固定在主界面顶层，不随 Tab 切换和总览层滑入而移动、不重复出现
- 「首页」Tab 有两态：切进来先落**总览层**（`HomeOverviewPage`），再点一次「首页」回到**首页本体**；从别的 Tab 点「首页」也直接进总览
- 总览层：最近一条作业 + 倒计时大字、最近要上的课（横向吸附卡片）、工具启动（常用 + 更多）；「更多」= 收起总览回首页本体
- 首页本体：顶部 `Today` 标题与日期**固定不动**，只有下方「纸面」随导航左右平移
  - 三个分段：工具启动 / NFC 前往 / 扫码前往，切换时内容淡入、下划线指示器跟随
  - 工具启动 = 「常用」格子（右上角「编辑」可增删分组）+ 「插件」列表（资料库、成绩、智能门锁、实景地图、多多取件码、淘宝取件码、开发者测试、学习通作业）+ 底部「获取插件」通栏
  - NFC 面板：大图标 + 三行状态信息
  - 扫码面板：深色取景框 + 四角 L 形角标 + 往复扫描线 + 两条扫码历史

### 实景地图（3D 校区）

入口是首页「工具启动」里的**校园地图**卡片（和智能门锁 / 虚拟位置 / 科学上网并列的一张工具卡）。整页是 WebView 里的 three.js 场景，模型 GLB 已内联进 `assets/map/campus.html`，**约 1.3 MB、完全离线**，不需要任何网络请求：

- 拖动旋转、双指缩放；点击楼层高亮该层
- 底部四个开关：**周边**（显示/隐藏周边建筑）、**黄昏**（暖色天空氛围）、**环绕**（自动旋转）、**鸟瞰**（切到俯视机位）
- 跟随 App 主题：亮色 / 暗色各一套天空与地面配色
- 原生顶栏重绘，字号、描边、返回按钮与其它页面同源；模型解析期间显示「正在加载校园模型」，WebView 渲染进程崩溃有降级提示，不会白屏

### 课表

- 横向 7 天 × 纵向 8 节次的周视图网格；导入的课表里有晚上课时自动顺延到 12 节
- 左侧节次时间轴（08:00 – 22:50，按需取前 8 / 12 行），今天所在列加粗
- 课程块跨行排布，按课程配色（6 组固定色板），显示课名、星标、地点
- 同一格有多门课（正方把不同周次的课塞进一个单元格）时竖向均分这块高度，不会叠在一起只看见最后一门
- 网格底线由自定义 `GridRow` 绘制
- 数据来自 `TimetableStore`：没导入过就用内置示例；右上角「导入课表」进内置浏览器抓真实课表，长按该按钮清空并恢复示例
- 顶部一行显示「第 N 周 · 几门课」与数据来源（内置示例 / 导入时间）

### 内置浏览器（Embedded browser，导入课表）

原生壳 + WebView，只保留地址栏、刷新、返回和一颗导入按钮：

- 地址栏支持 http / https（`usesCleartextTraffic` 已放开，很多教务系统还在 http），登录态靠 Cookie 正常保持
- 注入脚本 `EXTRACT_JS` 只做一件事：把页面里（含同源 iframe）每张表按 `rowspan` / `colspan` 展开成网格交回来。
  选表有三条硬门槛，都不靠字数打分：
  1. **同一行里要有 ≥5 个「星期X」** —— 周课表的星期一定横排；正方那份「纵排 / 打印视图」的星期在同一列，一刀切干净；
  2. **有字格子 ≥5、列 ≥7、行 ≥4** —— 12 列 × 3 行、0 个字的布局空壳表永远选不上；
  3. 一张周课表都不合格时**退回纵排版**（`星期 | 节次 | 课表信息`），Kotlin 侧有对应解析器
- 取格子文本走三条路并取「换行最多、其次最长」的一份：`innerText` → 自写 DOM 遍历（`<br>` / 块级元素 /
  computed `display` 都当换行）→ `textContent`；三者都空再读 `title` / `aria-label`。
  踩过的坑：`display:none` 子树里 Chromium 不做排版，`innerText` 退化成「去掉换行的 textContent」，
  照样返回非空串 —— 所以判据是 `getClientRects().length`（有没有被排版），不是「是不是空串」
- 还有两种「表结构完全正确、每个格子 `textContent` 都是空」的页面（抓取脚本 v5 处理）：
  1. **可编辑课表**：字在 `<input value>` / `<textarea>` / `<select>` 里，DOM 文本节点没有内容 → 读 `value`；
  2. **伪元素画的字**：`::before` / `::after` 的 `content` 不属于 DOM 文本 → 问 `getComputedStyle(el, '::before')`。
  另外 open shadow root 里的表也一起捞（`document.getElementsByTagName('table')` 穿不进自定义元素）
- 整格糊成一行（`textContent` 兜底时没有换行）也能解析：Kotlin 侧 `expandInline()` 按
  `(x-y节)` / `周数：` / `上课地点：` / `本部 ` / `姓名(主讲)` 重新断行
- 同源 `iframe` / `frame` 递归扫描（最多三层），VPN 门户套教务系统那种结构也能进到里层
- 抓取脚本 v6 两条兜底（都是为了「表结构对、逐格读不到字」这个现场）：
  1. `innerHTML` 去标签取字 —— 纯字符串路径，绕开被 shim 改写的 `textContent` / `innerText`；
  2. `geomGrid()` 坐标重建 —— 课程文字画在绝对定位覆盖层时，按表格行列边界 + 容器矩形
     **重叠最多**归位，高宽反推 `rowspan` / `colspan`，最多对 3 张像课表的表做。
  诊断里每张表会带 `tdN / withTd / innerHTML / 样本 / via`，读不到字时先看这几项。
- 导入失败不弹一句「失败」了事：`TimetableParser.inspect()` 给出「几张表、每张几列几行、几个格子有字、
  DOM 里几个字（`原文`）、同一行最多几个星期X」，外加整页字数与各文档字数，界面据此给不同提示，
  并弹出可复制的**诊断信息**；抓早了（表格还是空壳）按 700 ms 递增退避重抓，
  正常情况 5 次（约 10 秒），整页一个字都没有时给到 8 次（约 11 秒）
- 解析在 Kotlin 侧（`TimetableParser`），**不依赖 `org.json`**（Android 的 `org.json` 在 JVM 单测里是空壳，
  自带一个百来行的 `MiniJson` 才能把 `parse()` 端到端跑单测）：
  - 表头行 = 含 ≥5 个「星期X」的行；星期列由表头单元格的列号反查，不靠猜位置
  - 节次从「节次列」（星期列左边、内容是纯数字的那一列）读，读到 12 节；`start` 用节次值而不是行号
  - 正方的一格多课按 `(x-y节)周次` 行切块，一个单元格能吐多条课程；`【调】` 前缀与尾部 `★☆〇■◆` 会剥掉
  - 地点按「楼 / 室 / 馆 / 场 / 机房 / 实验 / 校区 / 数字-数字」认，并排除带「主讲 / 老师」的教师行
  - 纵排版（`星期 | 节次 | 课表信息`）单独一套解析：星期列按 `rowspan` 覆盖到自己那几门课，
    课程格里的 `周数：… 校区:… 上课地点：… 教师 ：…` 用正则拆；和横排版解析出的课程逐条一致（有单测对比）
- 起始页（`assets/browser_home.html`）给三步说明和两个样例入口：
  `timetable_sample.html`（7 列 × 8 节）、`timetable_zf_sample.html`（正方样式 9 列 × 12 节，含一格多课）
- 导入成功写 `TimetableStore` 并回到课表页，`MainActivity.onResume` 比对新旧时间戳决定要不要重画

改抓取规则或样例页后，不开 App 也能先验一遍网格：

```bash
# 离线样例页 / 真实教务系统页（默认把探针页放 build/，页面自带 JS 不会重排 DOM）
python tools/probe_extract.py app/src/main/assets/timetable_zf_sample.html --dump build/zf_sample_grid.json
python tools/probe_extract.py "C:/Users/DELL/Desktop/个人课表查询.html"

# 回归页：课表在 iframe 里 / 字在 input 与伪元素里（--local 让 iframe src 能按相对路径加载）
python tools/probe_extract.py app/src/test/resources/iframe_wrapper.html --local --dump app/src/test/resources/iframe_grid.json
python tools/probe_extract.py app/src/test/resources/pseudo_timetable.html --dump app/src/test/resources/pseudo_grid.json
python tools/probe_extract.py app/src/test/resources/geom_timetable.html --dump app/src/test/resources/geom_grid.json
```

Chrome 探针只能证明 JS 逻辑对；要验证「真实 WebView 里的差异」，debug 包已开远端调试：

```bash
adb shell am start -n com.example.applicationoneapp/.ui.BrowserActivity   -e extra_url file:///android_asset/timetable_zf_sample.html
PID=$(adb shell pidof com.example.applicationoneapp)
adb forward tcp:9222 localabstract:webview_devtools_remote_$PID
python tools/webview_eval.py --extract                          # 在真 WebView 里跑 EXTRACT_JS
python tools/webview_eval.py --shim textContent,innerText --extract   # 模拟被 shim 打空
```

它把 `BrowserActivity.EXTRACT_JS` 原样插进页面、用本机 Chrome 无头跑一遍，打印
`rows / cols / cells / diag` 和前几行内容。抓下来的 JSON 直接就是单测夹具
（`app/src/test/resources/zf_kb_grid.json` 来自真实教务系统页，`zf_sample_grid.json` 来自离线样例页，
有一条断言要求两者解析结果完全一致）。

不开模拟器看排布效果：单测会把解析结果落成 `app/build/timetable-parsed.json`，
再渲染成一张和课表页同构的效果图（数据是 Kotlin 真实解析结果，不是另写一套逻辑）：

```bash
python tools/preview_timetable.py     # → design/preview-timetable-import.png
```

### 插件库（应用到网页）

首页所有入口的最下面是一条通栏「获取插件」，点开进 `PluginsActivity`：

- `design/plugins.html` 是设计预览稿（保留满列表出截图），`design/plugins-dev.html` 是开发者文档；
  两者只用于出图 / 预览，不参与运行时
- `assets/plugins.html` 是**运行时离线兜底页**：插件已全部迁到线上仓库，这一页的 `PLUGINS` 数组为空，
  断网时只显示「当前处于离线状态」提示。它不再从 design 复制——两者职责已分离，别再互相覆盖
- 页面里没有外链 CDN，全离线；WebPluginActivity 打开的是从线上下载到 `filesDir` 的插件 H5，跟这里无关
- 不另起原生标题栏：页面自己的 sticky 顶栏（品牌 + 搜索 + 主题）就是唯一一条 bar，
  进 App 时（`?app=1`，或检测到宿主注入的 `window.UniHubPlugins`）由页面在顶栏左侧注入圆形返回键
- 主题跟随 App：`?dark=0|1` 优先，其次页面自己的 `uh-theme`；WebView 关掉 `forceDark`，避免反色反两次
- 验收截图：`design/preview-plugins-light.png`、`design/preview-plugins-dark.png`、`design/preview-plugins-dev.png`

### 远程插件仓库（插件放在网页上，更新不用重装客户端）

线上地址：**<https://wanschan.github.io/unihub/plugins/>**（仓库 `wanschan/unihub` 的 `/plugins/` 子目录）。
源目录 `plugin_repo/`：`manifest.json`（插件清单，每项带 `version`）、`index.html`（在线插件库，运行时拉 manifest）、
`p/<id>/index.html`（每个插件本体的自包含 HTML）。

仓库现有 7 个插件，全部是**网页启动器**（`lock` / `map` / `pickup` / `taobao_pickup` /
`grades` / `homework` / `devtest`）：入口与说明从网页拉取，
页面上一个「打开」按钮经 `UniHubPluginHost.openNative(id)` 调起 APK 里对应的原生模块。这些功能**不再内置可直接用**——
必须先联网从在线插件库获取、把入口 HTML 下载到 `filesDir/plugin_repo/<id>/index.html` 后，首页才会出现卡片；
未下载时任何入口都到不了原生页（`MainActivity.openItem` 已删本地直接路由，`WebPluginActivity.openNative` 只认白名单）。

**改插件 / 上新插件只改网页，不碰 Android 代码：**
1. 纯网页插件：编辑 `plugin_repo/p/<id>/index.html`，并把 `manifest.json` 里那项的 `version` 加 1。
2. 网页启动器：改 `manifest.json` 里那项的 `name`/`desc`/`tips`/`version`，然后 `python tools/make_plugin_pages.py`
   重新生成 `p/<id>/index.html`（带 `launch` 字段的插件才会生成，脚本不覆盖纯网页插件的手写页面）。
3. 上新插件：在 `manifest.json` 的 `plugins` 数组追加一项
   （`id`/`name`/`desc`/`icon`/`tone`/`version`/`entry`/`tags`；要调原生模块就再加 `launch`），并放好入口 HTML。
4. 发布：`python tools/plugin_repo_deploy.py`（幂等，读 Windows 凭据管理器里的 GitHub PAT，推完自动等 Pages 构建并验站）。

客户端检测到本地版本小于远端 `version` 时，插件库按钮变成「更新」，点一下即重新下载，无需重装 APK。
仓库地址可在 `local.properties` 用 `plugin.repoBase` 覆盖（默认 `https://wanschan.github.io/unihub/plugins`）。
断网时 `PluginsActivity` 回退到 assets 里的本地插件库——那一页只显示「当前处于离线状态」提示，装不了任何插件；
联网恢复后自动回到在线插件库。

### 校园服务（二级页面）

四个页面共用 `BasePageActivity`：原生返回圆钮 + 标题副标题 + 可滚动内容，视觉与弹层、开屏同源。

| 页面 | 内容 |
| --- | --- |
| 成绩单 `GradesActivity` | 深色统计卡（平均绩点 / 已修学分 / 专业排名）+ 学期分段 + 明细列表（学分、成绩、绩点，90+ 用强调色、不及格用红色），按 4.0 制按学分加权 |
| 学习通作业 `HomeworkActivity` | 深色统计卡（待交 / 已交 / 已截止未交 / 本周到期）+ 按截止时间排序的作业清单（课程、标题、状态徽标、倒计时）+ 「从学习通导入」/「导入全部学科作业」；全部学科导入从「我的课程」逐门识别课程 → 自动点侧栏「作业」→ 存作业条目或该课程的作业界面入口；点条目进内置浏览器的只读作业界面，作答仍回学习通，本机只存标题 / 截止时间 / 状态 / 链接 |
| 校历 `CalendarActivity` | 教学周进度卡（第 N 周 / 20、进度条、距考试周）+ 可翻月的月历（今天实心圆、假期小圆点）+ 学期节点 |
| 空闲教室 `EmptyRoomActivity` | 教学楼与节次两组选择器 + 空闲数量卡 + 教室列表（容量、空闲 / 上课中状态），数据按「楼栋+房号+节次」确定性散列生成，方便离线演示 |
| 学习资料 `MaterialsActivity` | 横向分类 chips + 资料卡（类型徽标、课程、大小、下载量）+ 底部「打开浏览器」入口 |
| 资料库 `LibraryActivity` | 十二大学科门类 + 示例资料 + 本机上传，分类筛选、详情弹层、本人可删；元数据与文件走 Supabase 服务端（`library_items` 表 + `library` bucket），非 PDF 文件经 FileProvider 外发 |
| PDF 查看器 `PdfViewerActivity` | 原生 `PdfRenderer` 纵向连续页，只渲染视口附近页面；底栏页码 / 50%–400% 缩放，远程 PDF 自动下载后再渲染 |

### 圈子

- 2 × 2 主题卡片：学习互助 / 二手书市 / 美食探店 / 电竞开黑
- 点击卡片筛选下方动态流，选中态显示描边，再点一次取消
- 动态卡：标签、相对时间、正文、点赞与评论计数；发帖时可关联资料库条目，动态流 / 详情里的资料卡片点开直达对应资料
- **动态走 Supabase 云端**：发帖 / 点赞 / 删除 / 多图上传实时同步，刷新后不丢；后端建表与权限脚本见 `supabase/migrations/`

### 我

- 头像方块显示昵称首字 + `Hello, <昵称>`，标题下方带一行登录邮箱
- **点击头像区可改用户名**：弹窗输入（16 字上限），留空即恢复「按邮箱前缀推导」的默认昵称，改完头像首字同步刷新
- 菜单：全局设置（右侧实时显示当前主题与语言）、常见问题、更多（可展开：关于 / 隐私 / 联系）、赞助
- **退出登录**：二次确认后清空本机登录态并回到登录页，课表与主题设置不受影响
- **单片订阅卡**：近黑底 + 金色等高线的整片图（`vip_contour.webp`，由 `tools/make_vip_contour.py` 生成），圆角 22 dp；上面压 49 RMB、欢迎订阅、详细信息入口

### 弹层（共用一层底部抽屉）

| 弹层 | 内容 |
| --- | --- |
| 全局设置 | 语言 / 主题（亮 / 暗 / 跟随系统）/ **启动页面**（课表 / 工具 / 自定义）分段控件、版本更新检测（读 `BuildConfig.VERSION_NAME`） |
| 编辑组 | 增删首页「组」分区（「常用」固定在最前） |
| 常见问题 | 5 条手风琴，+/− 图标切换 |
| 关于 | 品牌 Logo、版本号与备案信息 |
| 隐私 | 个人信息收集清单 |
| 联系 | 客服邮箱，一键复制到剪贴板 |
| 订阅服务 | 说明弹层（「仅作工具使用，暂不收取费用」），来自「我」页订阅卡 |

### 系统行为

- **悬浮导航**：底部导航是一枚浮在内容之上的半透明玻璃药丸（距底 14 dp、左右各 14 dp、高 56 dp、圆角 22 dp），选中项是一枚会滑动的半透明药丸；页面底部会自动多留 82 dp 内边距，滚到底不会被挡住
- **主题**：亮 / 暗 / 跟随系统，写入 `SharedPreferences`，切换后 `recreate()` 立即生效
- **登录态**：开场页播完按 `AuthStore` 分流——已登录进主界面，未登录进登录页；`MainActivity` 启动时再兜底校验一次，未登录直接跳登录
- **转场**：开场页 → 登录页 / 主界面是 320 ms 淡入（`anim/route_in`），不用滑动，因为登录页视觉上就是开场页的延续
- **启动页面**：`StartPrefs` 存「课表 / 工具 / 自定义」，`MainActivity` 在首帧布局完成后按 `resolve()` 的落点跳转；自定义可选首页、课表、圈子、我，或成绩单、校历、空闲教室、学习资料、浏览器
- **返回键**：先关弹层 → 再回首页 → 最后才退出，三级递进
- **状态栏**：真实系统栏 + `WindowInsets` 内边距，图标明暗随主题切换
- **Android 12+ 开屏**：`values-v31` 把 `windowSplashScreenBackground` 设为纯白，`windowSplashScreenAnimatedIcon` 换成白色占位 `ic_splash_blank`；原生 Android 上系统开屏只剩纯白，部分 ROM / 模拟器（如 ColorOS、雷电）会忽略该属性仍按应用图标显示大 Logo，App 层无法关闭系统开屏

---

## 设计系统

配色、圆角、字号全部从原型 1:1 迁移。

### 色彩

| 语义 | 亮色 | 暗色 |
| --- | --- | --- |
| 背景 `bg` | `#FFFFFF` | `#0D0F13` |
| 主文字 `ink` | `#111214` | `#F4F5F7` |
| 次级文字 `ink_2` | `#4A4D52` | `#A8ADB5` |
| 辅助文字 `ink_3` | `#9A9EA5` | `#6E747D` |
| 分隔线 `line` | `#E6E7EA` | `#262A31` |
| 卡片 `card` | `#F2F2F4` | `#171A1F` |
| 强调 `accent` | `#E8663A` | `#FF7A4D` |

另有 6 组固定色板用于课表与圈子标签：`blue / purple / sand / clay / sage / rose`，各自成对定义底色与文字色。

### 尺寸

| 项目 | 值 |
| --- | --- |
| 设计基准宽 | **392 dp**（所有值按屏宽等比缩放） |
| 页面左右留白 | 20 dp |
| 卡片圆角 | 14 / 15 / 16 / 18 / 22 dp |
| 底部抽屉圆角 | 26 dp（仅上圆角） |
| 卡片阴影 | elevation 2.5 dp |
| 悬浮导航条 | 高 56 dp / 圆角 22 dp / 距底 14 dp / 左右各 14 dp / 投影 10 dp |
| 导航条玻璃底 | 亮色 `#CCF5F7FA`（≈80%，略带冷调）+ `#4DFFFFFF→#00FFFFFF` 高光 + 1.2 dp 亮环；暗色 `#CC0D0F13` + `#1FFFFFFF` 高光 |
| 导航指示器 | 宽 = 单格宽 − 12 dp，高 = 条高 − 12 dp，圆角 16 dp；半透明 ink（alpha 0xB0 ≈ 69%）+ 1 dp `#33FFFFFF` 内描边，玻璃底能透上来 |

### 动效曲线

统一使用 `PathInterpolator(0.22, 0.9, 0.28, 1.0)`；页面切换用 `(0.34, 0.72, 0.24, 1.0)`，时长 420 ms。

开屏时间轴（白底版）：

```
0 ms      白底纯白，Logo 就位（alpha 0，scale 0.94）
140 ms    呼吸开始：淡入并放大到 1.06（300 ms，先快后慢）
440 ms    呼回 1.0（340 ms）
300 ms    UNIHUB 字样淡入（420 ms）
1250 ms   按登录态分流：未登录 → 登录页，已登录 → 主界面
```

### 3D 校区配色

地图页不读 Android 资源，而是由 `campus.html` 里一份 CSS 变量驱动，主题通过 `?dark=0|1` 传入：

| 语义 | 亮色 | 暗色 | 黄昏（按钮切换） |
| --- | --- | --- | --- |
| 近天 `sky1` | `#FFFFFF` | `#1B1F26` | `#FFD7A6` |
| 中天 `sky2` | `#EEF2F6` | `#14171C` | `#E0A075` |
| 远天 `sky3` | `#DFE6EC` | `#0D0F13` | `#9D6F86` |
| 地面 `ground` | `#C9CFC4` | `#22262A` | 继承当前主题 |

楼体材质（`M_Wall_White` / `M_Brick` / `M_Glass` / `M_Roof` …）是三段式固定色，不随主题变化，只有天空与地面跟着走——这样夜景里楼还是那栋楼。

---

## 技术实现要点

**1. 全代码构建 UI**
没有 `setContentView(R.layout.xxx)`，`MainActivity` 里直接 new 出 `FrameLayout` / `LinearLayout` / `ScrollView`，再逐层 `addView`。好处是布局逻辑与状态强绑定、复用函数即复用样式；代价是没法用布局预览器。

**2. 等比缩放**
`Widgets.kt` 提供 `Context.sdp(v)`：以 392 dp 为基准，按 `widthPixels / (392 × density)` 换算。设计稿上的数字可以直接写进去，换到任何屏幕宽度都保持比例。

**3. 自定义 View**

| View | 职责 |
| --- | --- |
| `InkBlobs` | 四个 `RadialGradient` 色斑，按尺寸缓存 Shader，绘制时用 `Matrix` 做缓慢漂移 |
| `ScanBracket` | 四角 L 形取景标 + 往复扫描线 |
| `GridRow` | 课表横向网格底线 |

> 继承自 `LinearLayout` 一类的 ViewGroup 必须显式 `setWillNotDraw(false)`，否则 `onDraw` 不会被调用——这是本项目中踩过的一个坑。

**4. 主题切换**
`ThemePrefs` 封装 `SharedPreferences`（键 `cl-theme` / `cl-lang`），启动时 `AppCompatDelegate.setDefaultNightMode` 生效；用户在设置里改动后 `recreate()`，状态栏图标明暗通过 `WindowCompat.getInsetsController` 同步。

**5. 页面切换**
四个页面同时存在于一个 `FrameLayout` 中，切换时旧页面向左/右平移淡出、新页面自反方向进入，**标题层不动**，只有内容层（`PageShell.sheet`）参与位移——这是原型里最关键的一处手感。

**6. 底部抽屉**
`BottomSheetDialog` + 自定义 `SheetDialog` 样式（26 dp 上圆角、去掉最大宽度限制），内容由 `Sheets` 统一构建，7 套内容共用同一个容器与关闭逻辑。

**7. 邮箱验证码登录**

| 环节 | 做法 |
| --- | --- |
| 生成 | `SecureRandom` 取 6 位数字，`String.format(Locale.US, "%06d", …)` 补零 |
| 时效 | 5 分钟 TTL、60 秒重发冷却、5 次输错上限，超限必须重新获取 |
| 发送 | `BrevoMailer` 用 `HttpURLConnection` + `org.json` 直接打 Brevo 的 `POST /v3/smtp/email`，带 HTML 与纯文本两份正文 |
| 线程 | UI 线程只改状态，网络请求放在 `Executors.newSingleThreadExecutor()` |
| 保活 | 验证码只存内存；旋转屏幕时把 step / 邮箱 / 验证码 / 过期时间 / 已试次数写进 `onSaveInstanceState` 再取回 |
| 落盘 | 登录成功后 `AuthStore` 写 `SharedPreferences`（邮箱、昵称、方式、时间），`MainActivity` 启动时兜底校验 |

**8. WebView 里的 3D 校区**

`CampusMapActivity` 把 `file:///android_asset/map/campus.html?dark=0|1` 交给 WebView，页面内 three.js 用 `GLTFLoader` 解析内联的 GLB，`WebGLRenderer` 出图，`OrbitControls` 负责手势。主题通过 query 参数传入，页面读 `dark` 切换 CSS 变量与天空色，所以不需要重启 Activity 就能跟随主题。

几个必须处理的坑：`WebSettings` 要显式开 `domStorageEnabled`；`setAllowFileAccessFromFileURLs` 在 API 30+ 默认关闭，内联资源必须全部塞进同一个 HTML 才不会因跨域被拦；`onRenderProcessGone` 要返回 `true` 并给出降级提示，否则整个 App 会被拖崩。

**9. 密钥不进仓库**
Brevo 的 API Key 写在 `local.properties`（已被 `.gitignore` 排除），Gradle 侧读进来后用 `buildConfigField` 注入，Kotlin 只读 `BuildConfig.BREVO_API_KEY`。仓库里搜不到真实 Key，别人 clone 下来该值为空，App 会提示「未配置 Brevo API Key」而不是崩溃。

> 但这只是「不把 Key 公开」，不是「Key 安全」——它仍然会被打进 APK。上线前必须把发信搬到服务端。

**10. 悬浮玻璃导航**
`TabBar` 是一个 `FrameLayout`：底下垫一枚 `GlassBarDrawable`（半透明底色 + 顶部高光渐变 + 由亮到暗的 1.2 dp 细环），中间是一枚随选中项滑动的半透明药丸（ink 加 alpha 0xB0），最上层四个等宽 `TextView`。圆角投影靠 `ViewOutlineProvider.setRoundRect` + `elevation` + `clipToOutline` 拿到，子 View 也被裁进药丸里。

> Android 没有 CSS 的 `backdrop-filter`：`RenderEffect` 只能模糊视图自己的内容，模糊不了它背后画的东西。所以这里的「磨砂」是**近似**——半透明底 + 顶部高光 + 一圈等色细环，底下的内容能看出轮廓和色彩，但不会被模糊。
>
> 刻意不使用 `View.elevation` 出投影：系统投影按 outline 模糊，在模拟器和部分 ROM 上会被画成一块与药丸等宽、
> 贴在下边缘的硬边矩形，看起来就像「导航条下面多了一条透明度不同的长条」。
>
> 也正因为不模糊，**底色不透明度就是这个效果的「厚薄」旋钮**：给到 ≈80%（`#CCF5F7FA` / `#CC0D0F13`）时，底下白卡片与灰底的边界会隐隐透出来，看起来像玻璃后面的东西在动；再低就会透成一条条清晰的亮度带，反而像画错了。真要做低透明度又不露底，只能把内容快照成 Bitmap 逐帧重绘做真模糊，滚动时会掉帧，不值当。

---

## 项目结构

```
UniHub_Android/
├── app/
│   ├── src/main/
│   │   ├── java/com/example/applicationoneapp/
│   │   │   ├── MainActivity.kt            # 主容器：四页叠加 + TabBar + 全局 AI 入口 + 弹层 + 返回栈
│   │   │   ├── auth/                      # AuthConfig / AuthStore / BrevoMailer
│   │   │   ├── common/                    # Pal / ThemePrefs / StartPrefs / Ui / Fonts
│   │   │   ├── data/
│   │   │   │   ├── TimetableParser.kt     # 课表网格解析（自带 MiniJson，可 JVM 单测）
│   │   │   │   ├── GradeParser.kt         # 成绩单解析
│   │   │   │   ├── HomeworkParser.kt      # 学习通作业解析
│   │   │   │   ├── TimetableStore / GradeStore / HomeworkStore
│   │   │   │   ├── CirclesApi.kt          # 圈子直连 Supabase
│   │   │   │   ├── LibraryStore / LibraryRemote.kt  # 资料库本机缓存 + Supabase 存储
│   │   │   │   ├── AiAssistant.kt         # DeepSeek 流式对话 + 本机规则兜底
│   │   │   │   └── PluginRepo / Plugins / HomeGroups / FluidCloud
│   │   │   └── ui/
│   │   │       ├── LaunchActivity.kt      # 白底 Logo 呼吸一次 + 按登录态分流
│   │   │       ├── LoginActivity.kt       # 邮箱 + 6 位验证码
│   │   │       ├── AiAssistantActivity.kt # AI 助手半透明浮层 + 彩色跑马灯边框
│   │   │       ├── CampusMapActivity.kt   # WebView 承载 3D 校区
│   │   │       ├── PluginsActivity.kt     # WebView 承载在线插件库
│   │   │       ├── BrowserActivity.kt     # 内置浏览器（导入课表 / 成绩 / 学习通作业）
│   │   │       ├── LibraryActivity.kt     # 资料库（内置插件）
│   │   │       ├── PdfViewerActivity.kt   # 内置 PDF 查看器（PdfRenderer）
│   │   │       ├── GradesActivity / HomeworkActivity / CalendarActivity / EmptyRoomActivity / MaterialsActivity
│   │   │       ├── BasePageActivity.kt    # 二级页公共骨架
│   │   │       ├── page/                  # HomePage / HomeOverviewPage / TimetablePage / CirclesPage / MePage
│   │   │       ├── sheet/Sheets.kt        # 底部弹层
│   │   │       └── widget/                # Widgets / PageBackdrop / InkBlobs / AuroraEdgeView / CameraPreview / ToolVisuals
│   │   ├── assets/                        # campus.html（内联 GLB 的 three.js 校区）、插件库离线兜底、课表样例
│   │   └── res/                           # values / values-night / values-v31 / anim / drawable / mipmap
│   └── src/test/                          # 4 个 JVM 测试源文件（42 个用例）+ 抓取夹具 JSON / HTML
├── design/                                # 原始 HTML 交互原型 + intro.html 介绍页 + 预览图
├── screenshots/                           # 实机截图
├── tools/                                 # 图标 / 预览图 / 插件发布 / Pages 发布 / 抓取探针 + model/ 3D 流水线
├── plugin_repo/                           # 线上插件仓库源（manifest.json + p/<id>/index.html）
├── supabase/migrations/                   # 圈子、资料库建表与 RLS 脚本
├── CHANGELOG.md                           # 更新日志（26wNNx 编号规则）
├── gradle/libs.versions.toml              # 版本目录
└── settings.gradle.kts
```

---

## 快速开始

### 环境要求

| 项目 | 版本 |
| --- | --- |
| JDK | **25**（AGP 9.4 的 toolchain 要求，低版本会构建失败） |
| Gradle | 9.7.0（随 wrapper 提供，无需单独安装） |
| AGP | 9.4.0 |
| compileSdk / targetSdk | 37 |
| minSdk | 24（Android 7.0） |
| Android Studio | Ladybug 及以上（需支持 AGP 9.4） |

> ⚠️ 如果本机默认 JDK 是 11 或 17，请在 `Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK` 里显式指定 JDK 25，否则会报 `Unable to download toolchain matching {languageVersion=25}`。

### 命令行构建

```bash
# macOS / Linux
./gradlew assembleDebug

# Windows
gradlew.bat assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

安装到设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

首次启动进入开屏动画 → 登录页，填邮箱收验证码登录后进主界面。**没有配置邮件服务时登录不可用**，按下节配一下即可。

### 配置登录验证码（必做）

验证码通过 [Brevo](https://www.brevo.com/) 的事务邮件接口发送，凭据不写进源码。在项目根目录的 `local.properties`（该文件不入库）追加：

```properties
# Brevo 后台 → SMTP & API → API Keys 新建，权限只要 Transactional email
brevo.apiKey=xkeysib-xxxxxxxxxxxxxxxx
# 必须是 Brevo 里已验证的发件人，否则接口报 400 sender not valid
brevo.senderEmail=you@your-domain.com
brevo.senderName=UniHub
```

不配也能装能跑：`BuildConfig.BREVO_API_KEY` 为空时，点「获取验证码」会提示「未配置 Brevo API Key」；debug 包还会把本次生成的验证码直接印在错误提示里，方便只调界面时用。

> 工程里没有、也不该有真实 Key。用环境变量 `BREVO_API_KEY` 也能注入，适合 CI。

### 配置 AI 助手（DeepSeek）

首页右上角星芒进入的 AI 助手调 DeepSeek 官方 `/chat/completions`（流式输出）。Key 同样只放 `local.properties`（不入库），构建时注入 `BuildConfig`：

```properties
deepseek.apiKey=sk-xxxxxxxxxxxxxxxx
# 可选试用模型（当前仅这一个）；换 deepseek-v4-pro 需账号有对应权限
deepseek.model=deepseek-flash
deepseek.baseUrl=https://api.deepseek.com
```

- 进入节奏：整页从顶部下滑 → 屏幕四周彩色跑马灯渐入并绕圈流动（`ui/widget/AuroraEdgeView`）→ 输入条从底部浮出 → 发出第一条消息后聊天框才淡入出现。
- 请求带 `thinking: {"type": "disabled"}`，首字更快；界面在等首字时显示「正在思考...」。
- 系统提示会附带本机最近的课、未交作业和当前时间，问「今天有什么课 / 最近要交什么作业」直接按本机数据答。
- 没配 Key 或联网失败时自动退回本机规则（读课表 / 作业 / 时间），回复开头注明「联网失败，先用本机数据回答」，不会把错误码甩给用户。
- 输入条只有输入框（placeholder「发消息…」用华文中宋）和发送钮，不再显示模型胶囊；页头只保留「AI 助手」标题。呼出时伴随一段由重到轻的震动（`VIBRATE` 权限，波形总长约 820ms）。

### 调试直通（免验证码登录）

改 UI 时不想每次等邮件：debug 包在登录页邮箱框输入 **`unihub`**（不区分大小写），点「获取验证码」会直接以 `dev@unihub.local` / `测试同学` 的身份进主界面——不生成验证码、不发邮件、不走格式校验。

这段逻辑被 `debuggable` 挡在入口，release 包里第一行就返回，等于不存在。登录后「我」页昵称下方会显示 `dev@unihub.local`，一眼能看出是后门进来的；点「退出登录」即可回到登录页重试。

### 品牌图标

启动器图标 / 自绘开屏上的 Logo 全部由同一张源图生成，换图标只需重跑：

```bash
python tools/make_icons.py      # 生成 mipmap-* 与 drawable-* 下各密度 PNG
python tools/preview_icons.py   # 生成遮罩/闪屏效果预览（build/icon-preview/）
```

源图路径写在 `make_icons.py` 的 `SRC`；脚本会抠掉白底、按各场景的安全区比例居中（自适应图标 60%、传统图标 86%、闪屏白盘 50%、开屏圆盘 62%）。

### 订阅卡背景

近黑底 + 金色等高线的那张图是**算出来的**，不是手绘也不是素材站的图：

```bash
python tools/make_vip_contour.py --preview   # → res/drawable-xxhdpi/vip_contour.webp + build/vip-contour-preview.png
```

做法：先造一个光滑标量场（径向距离 + 低频噪声扭曲 + 两处「洼地」），再沿等值线按**像素等宽**描线（`|t−round(t)|·Δ/|∇f|`，所以疏密变化时线粗不会跟着变），每根线的亮度随机取值（多数暗铜、少数亮金），最后叠一层模糊做辉光。想换风格就调文件顶部的 `DELTA`（疏密）、`TILT`（走向）、`HALFW`（粗细）、`BG/GOLD/COPPER`（配色）。

### 3D 校区模型

`assets/map/campus.html` 不是手改的，由 `tools/model/` 下的流水线产出：同一份 Python 几何先导出 `.glb`，再由 `make_app_asset.py` 把 GLB、three.js、交互脚本内联成单个离线 HTML。

```bash
cd tools/model
python gen_campus.py        # -> out/campus.glb
python make_app_asset.py    # -> ../../app/src/main/assets/map/campus.html
```

要在 Blender 里改模型（开间数、层数、层高、窗洞、周边体块）见 [`tools/model/README.md`](tools/model/README.md)。

### 关于 Gradle 下载源

`gradle/wrapper/gradle-wrapper.properties` 里的 `distributionUrl` 指向阿里云镜像，国内网络更稳。若在海外，改成官方地址即可：

```properties
distributionUrl=https\://services.gradle.org/distributions/gradle-9.7.0-bin.zip
```

---

## HTML 原型

[`design/`](design/) 下是最初的交互原型，纯 HTML + CSS + 原生 JS，单文件、零依赖：

| 页面 | 文件 |
| --- | --- |
| 登录引导 | [`design/login.html`](design/login.html) |
| 主界面 | [`design/index.html`](design/index.html) |
| 项目介绍页 | [`design/intro.html`](design/intro.html) |

双击即可在浏览器打开。桌面端以 392 × 844 的手机外框居中展示，窗口宽度小于 470 px 时自动全屏；支持锚点直达 `#home` / `#timetable` / `#circles` / `#me`。

介绍页是独立的一份「App 壳」式落地页（最大 520 px、深浅双主题、液态玻璃底部导航），
内容取自本 README，截图读 `screenshots/2*-26w49a.png`。支持 `?theme=light|dark` 与
`?view=overview|features|contact` 直达，方便截特定状态。

**在线地址：<https://wanschan.github.io/unihub/>**（仓库 [`wanschan/unihub`](https://github.com/wanschan/unihub)，只放页面和压缩后的截图，不含 Android 代码）

改完 `design/intro.html` 重新发布就两条命令：

```bash
python tools/make_pages_bundle.py   # design/intro.html → build/pages/：重写相对路径、截图转 620px webp
python tools/pages_deploy.py        # 建仓/更新 → 开 Pages → 等构建 → 验站，可反复跑
```

`pages_deploy.py` 从 Windows 凭据管理器的 `git:https://github.com` 取 token（需 `repo` scope），
不走 `git push` —— 本机 `github.com:443` 被代理拦着，只有 `api.github.com` 通。

原生实现与原型的差异，主要在「iOS 风格的模拟状态栏」被替换成了真实系统状态栏 + `WindowInsets`。

---

## 已知限制

- **课程 / 扫码历史仍以本地 Mock 为主**：只有圈子动态接了 Supabase 云端数据库；登录验证码走 Brevo 邮件
- **登录是纯客户端实现**：验证码在本机生成、本机校验，登录态只存在本机 `SharedPreferences`，换设备 / 清数据需要重新验证；没有服务端签发的 token
- **Brevo Key 仍在 APK 里**：虽然源码与仓库不含真实 Key，但运行时它必然被打进包里，能被反编译提取。上线前应把「生成 + 发送验证码」搬到服务端
- **包名仍为占位符** `com.example.applicationoneapp`，正式发布前需重命名
- **仅中文单语种**：`lint` 中已关闭 `HardcodedText` / `SetTextI18n` / `MissingTranslation`
- **未适配横屏与平板**：布局按 392 dp 竖屏等比缩放，横屏会出现大量留白（3D 地图已按屏幕比例自动取景）
- **只有 JVM 单元测试，没有 UI 测试**：`src/test` 下 4 个测试源文件、42 个用例（`TimetableParserTest` 25 + `GradeParserTest` 5 + `HomeworkParserTest` 11 + 1 个示例用例），`androidTest` 目录仅有模板文件
- **3D 地图首次加载有 1–2 秒解析耗时**，且使 APK 体积增加约 1.1 MB

## Roadmap

- [ ] 服务端签发 token，验证码改由后端生成与校验
- [ ] 接入真实课表数据（教务系统 / JSON 导入）
- [ ] 「饮水」做成可记账的消费流水页
- [ ] NFC 与扫码接入真实能力（`NfcAdapter` / CameraX）
- [x] 圈子接入后端（Supabase）：发帖 / 点赞 / 图片上传已上线
- [ ] 圈子评论区（当前只有评论计数）
- [ ] 3D 校区接入室内导航：点房间跳楼层并给出路线
- [ ] 抽取 `strings.xml` 支持多语言
- [ ] 平板 / 折叠屏布局

---

## 更新公告

### 26w52a · 2026-12-21

圈子里能点开头像 / 昵称进发帖人主页，看用户名和 TA 的全部动态；头像支持自定义上传；美食探店发动态可像 #话题 一样挂地点；关联资料收进「学习互助」。顺带修掉两处闪退。

**新增**

- **发帖人主页**：圈子动态流与详情页点头像 / 昵称进入，展示头像、用户名、动态数和 TA 的全部帖子，按 `owner_id` 拉取。
- **自定义头像**：「我」页点头像从相册选图，压缩后上传 Supabase Storage `avatars` bucket，元数据写 `public.profiles`；统一圆形头像组件，内存缓存 + 网络加载，未设置时退回首字占位。
- **美食探店挂地点**：发布页在「美食探店」圈可像 #话题 一样挂 📍地点，动态流 / 详情 / 个人主页显示地点 chip 并可按地点筛选。

**改进 / 修复**

- 关联资料只在「学习互助」圈显示，地点只在「美食探店」圈显示，切换圈子自动清空。
- 修复发帖人主页与发布页两处闪退；改昵称 / 头像后旧动态同步更新。
- 需先在 Supabase SQL Editor 运行 `supabase/migrations/20261221190000_profiles.sql`。

完整变更见 [`CHANGELOG.md`](CHANGELOG.md)。版本号规则：`年数 + w + ISO 周数 + 更新序`，例如 `26w52a` 表示 2026 年第 52 周的第 1 次更新。

---

### 26w51f · 2026-12-20

跟上鸿蒙版新增「资料库」插件与内置 PDF 查看器，圈子发动态可关联资料库条目；资料上传改走 Supabase 服务端，跨设备点资料卡片也能打开。

**新增**

- **资料库插件**：十二大学科门类 + 示例资料，分类筛选、上传、查看详情、本人删除；作为常驻内置插件出现在首页 / 总览 / 插件列表。
- **服务端存储**：文件上传到 Supabase Storage bucket `library`，元数据写入 `public.library_items`；本机只缓存，别的设备按 `file_url` 下载后打开。
- **内置 PDF 查看器**：原生 `PdfRenderer`，懒渲染 + 页码 + 50%–400% 缩放；远程 PDF 自动下载后渲染。
- **圈子关联资料**：发布动态时可从资料库挑一份资料挂上，动态流 / 详情显示资料卡片，点击直达资料库打开该资料。
- **服务端脚本**：`supabase/migrations/20261220140000_library_items.sql` 建表 + RLS + bucket；`tools/check_supabase_library.py` 自检后端。

**改进**

- 圈子分类「考研互助」更名「学习互助」，查询同时兼容历史「考研互助」数据。
- 其余插件仍从在线插件库获取、不默认预装；资料库是唯一常驻内置插件。

完整变更见 [`CHANGELOG.md`](CHANGELOG.md)。版本号规则：`年数 + w + ISO 周数 + 更新序`，例如 `26w51f` 表示 2026 年第 51 周的第 6 次更新。

---

## 许可证

本项目暂未声明开源许可证。如需商用或二次分发，请先联系作者。

<div align="center">
<sub>Designed & built by <a href="https://github.com/wanschan">wanschan</a></sub>
</div>
