# 更新日志 · Changelog

UniHub 的每一次更新都有一个可读、可排序的编号，规则如下：

```
年数 w 周数 更新序

26   w  46  a
```

| 段 | 含义 | 说明 |
| --- | --- | --- |
| 年数 | 两位年份 | `26` = 2026 |
| `w` | week | 固定小写，分隔符 |
| 周数 | 两位 ISO 周数 | 01–53，按 ISO-8601 计周（周一开始） |
| 更新序 | 同周内的第几次更新 | `a` / `b` / `c`… 按发布先后递增 |

所以 `26w46a` 读作「2026 年第 46 周的第 1 次更新」，同一个应用里也直接作为 `versionName`、Git Tag 与 Release 标题使用。

---

## 26w52b · 2026-12-22

> 一句话：三维校园插件地图换成沧州交通学院图书馆模型；修掉圈子点赞 400，同邮箱登录自动同步昵称头像且「我」页只读本地缓存；删掉「最新 / 最热」排序切换；开发者测试流体云样例可编辑、移除免打扰。

### 新增

- **图书馆 3D 地图**（`tools/model/blender/export_library_glb.py` + `tools/model/blender/analyze_library.py`）：把 `沧州交通学院图书馆1.blend` 导出为 glTF 2.0 GLB（674 mesh / 74240 verts / 93 材质），导出前 `unexclude` 全部集合、4 个 `CURVE` 与 2 个 `FONT`（「沧州交通学院」「圖書舘」校名）转 MESH 并应用修改器，避免 WebView 丢字；主体包围盒 X `-45.8..46.1`、Y `0..33.7`、Z `-42.7..52.3`（米，Y-up）。
- **图书馆 App 模板**（`tools/model/app_template.html`）：`focusBox` 排除 250m 大地板、接触阴影 132×132、三视角重调；底部按钮「周边」→「复位」，轻点构件弹名称，深色模式把自带白地板压暗；移除宿舍版 `Floor_` 楼层高亮与 `Neighbor_` 周边半透明逻辑。`make_app_asset.py` 重新生成 `app/src/main/assets/map/campus.html`（约 3973 KB，单文件离线）。
- **开发者测试 · 流体云样例可编辑**（`ui/DevTestActivity.kt` + `data/FluidCloud.kt`）：卡片四个文字（时间 / 地点 / 课程 / 倒计时）改为居中 `EditText`，改字写入 `FluidCloud.saveCustom` 的 SharedPreferences，300ms 防抖同步已显示通知；「测试课程表流体云」按钮调 `clearCustom` 恢复课表计算值。

### 改进

- **同邮箱账号同步**（`ui/LoginActivity.kt` + `auth/AuthStore.kt`）：新增 `finishLogin()`，登录时从 `profiles` 拉 `display_name` / `avatar_url` 写回本地缓存（服务端无行则把本机资料推上去），最多等 2.5s 避免卡登录页；`signIn` 在 `name != null` 时才写 `KEY_NAME`，登录模式保留本机昵称。同步只发生在登录，「我」页平时只读 `AuthStore` 本地缓存、不每次查库。
- **插件库文案同步**（`plugin_repo/manifest.json` + `plugin_repo/p/devtest/index.html`）：开发者测试插件描述改为「样例文字可编辑」，去掉免打扰提示。

### 修复

- **圈子点赞 400**（`data/CirclesApi.kt` 的 `like()`）：更新 `like_count` 原用 `post()`（HTTP POST = INSERT），`?id=eq.` 对 INSERT 无效，插入缺 `owner_id` 的新行触发 `not-null constraint` 报错；改为 `PATCH /circles_posts?id=eq.$postId`。圈子页与详情页共用，一处修好两处。
- **移除免打扰整套**（`AndroidManifest.xml` / `data/FluidCloud.kt` / `ui/FluidCloudNotifier.kt` / `ui/FluidCloudReceiver.kt` / 通知布局 / `bg_fc_dnd.xml`）：删掉 `dndOn`、`setDnd`、`ACTION_DND`、`ACCESS_NOTIFICATION_POLICY` 权限与相关视图，通知布局精简。

### 移除 / 调整

- **圈子页删「最新 / 最热」排序切换**（`ui/page/CirclesPage.kt`）：删掉「最新动态」下方的分段控件及 `sortLatest` / `sortHot` / `hotSort` / `sortPill` / `setSort`，`reload()` 固定按 `"latest"` 拉取，`feedTitle` 去掉热门分支。

### 已知问题

- 图书馆 3D 地图取景盒按当前模型写死在 `app_template.html`；换其它 `.blend` 需重算 `focusBox` 与接触阴影尺寸。
- 账号资料同步依赖 Supabase `profiles` 表与 `avatars` bucket；首次部署需在 Supabase SQL Editor 运行 `supabase/migrations/20261221190000_profiles.sql`。

---

## 26w52a · 2026-12-21

> 一句话：圈子里能点开头像 / 昵称进发帖人主页，看用户名和 TA 的全部动态；头像支持自定义上传；美食探店发动态可像 #话题 一样挂地点；关联资料收进「学习互助」。顺带修掉两处闪退。

### 新增

- **发帖人主页**（`ui/UserProfileActivity.kt`）：圈子动态流与详情页点头像 / 昵称进入，展示头像、用户名、动态数与 TA 的全部帖子；`CirclesApi.listPostsByOwner(ownerId)` 按 `owner_id` 拉取，读取时经 `profiles`  enrich，昵称与头像取最新值。
- **自定义头像**（`data/ProfileApi.kt` + `ui/widget/AvatarView.kt` + `ui/widget/AvatarEditor.kt`）：「我」页点头像从相册选图，本地压缩到 512px 后上传 Supabase Storage public bucket `avatars`，元数据写 `public.profiles`；`AvatarView` 统一圆形头像，内存 `LruCache` + 网络加载，未设置时退回首字占位。
- **个人资料服务端存储**（`data/ProfileApi.kt`）：`get` / `getMap` / `save` / `uploadAvatar` 走 PostgREST 与 Storage；昵称修改同步写 `profiles`，登录后头像本地缓存到 `AuthStore`。
- **头像 / 个人资料建表脚本**（`supabase/migrations/20261221190000_profiles.sql`）：`public.profiles` 表（`owner_id` 主键）+ RLS 策略 + `avatars` public bucket 与 Storage 策略。
- **美食探店挂地点**（`data/PlaceStore.kt` + `ui/widget/PlaceChip.kt`）：发布页在「美食探店」圈展示 📍地点区，可选建议地点或自定义输入，像 #话题 一样以 chip 呈现；正文追加 `\n\n[unihub:place] 地点`（不改圈子表结构），动态流 / 详情 / 个人主页显示地点 chip 并可按地点筛选。

### 改进

- **关联资料按圈子收口**：`关联资料` 区只在「学习互助」圈显示，切到其他圈时清空已选资料，避免误挂；`地点` 区只在「美食探店」圈显示，同理切换时清空。
- **动态内容标记顺序固定**：正文 → 地点标记 → 关联资料标记，`PlaceStore.splitPlace` / `LibraryStore.splitLink` 按标记切分，两种标记可共存；地点内的换行会清洗为空格，避免污染标记解析。

### 修复

- **发帖人主页闪退**：`UserProfileActivity` 的 `ownerId` 在 `BasePageActivity` 构造顶栏时还没初始化，`lateinit` 抛 `UninitializedPropertyAccessException`；改为在 `super.onCreate()` 前从 intent 读取 `ownerId` / 昵称 / 头像。
- **发布页闪退**：进入发布页时 `buildBody()` 会 `callOnClick()` 预选第一个圈子，提前触发 `updatePlaceSection()` 访问尚未初始化的 `placeSection`；`updatePlaceSection` / `updateLinkSection` 增加 `::xxx.isInitialized` 守卫。
- **头像昵称不同步**：动态流读取时用 `profiles` 反向 enrich 作者名与头像，改昵称 / 头像后旧动态也跟着更新。

### 已知问题

- 个人资料依赖 Supabase 表与 bucket；首次部署需在 Supabase SQL Editor 运行 `supabase/migrations/20261221190000_profiles.sql`。
- 地点与关联资料以正文标记存储，历史动态不含这两类标记，不受影响。

---

## 26w51f · 2026-12-20

> 一句话：跟上鸿蒙版新增「资料库」插件与内置 PDF 查看器，圈子发动态可关联资料库条目；资料上传改走 Supabase 服务端，跨设备点资料卡片也能打开。

### 新增

- **资料库插件**（`data/LibraryStore.kt` + `ui/LibraryActivity.kt`）：十二大学科门类 + 24 份示例资料，分类筛选、上传弹层（`OpenDocument` 选取文件）、详情弹层、本人可删；作为常驻内置插件注册（`Plugins.ID_LIBRARY`），首页 / 总览 / 插件列表直达。
- **资料库服务端存储**（`data/LibraryRemote.kt`）：文件本体流式上传到 Supabase Storage public bucket `library`，元数据写入 `public.library_items`；本机 `SharedPreferences` + `filesDir/library` 仅作缓存。其他设备打开资料时按 `file_url` 下载（`.part` 临时文件 → 改名），本人删除同时删表行与 Storage 对象。
- **内置 PDF 查看器**（`ui/PdfViewerActivity.kt`）：Android 原生 `PdfRenderer`，纵向连续页、只渲染视口附近页面并回收远处 `Bitmap`，底栏页码 / 50%–400% 缩放；远程资料本地无缓存时自动下载后再渲染。
- **圈子关联资料**（`ComposePostActivity` / `CirclesPage` / `PostDetailActivity`）：发布动态时可从资料库挑一份资料挂上，正文追加 `\n\n[unihub:library] 标题 | unihub://library/<id>`（不改圈子表结构）；动态流与详情显示资料卡片，点击带 `id` 跳资料库并直接打开详情。
- **服务端建表脚本**（`supabase/migrations/20261220140000_library_items.sql`）：`public.library_items` 表、RLS 策略、`library` bucket 与 Storage 策略；配套检查脚本 `tools/check_supabase_library.py`（校验表存在 + bucket 可写可删）。

### 改进

- **圈子分类更名**：`考研互助` → `学习互助`；查询时同时兼容历史 `考研互助` 数据（`CirclesApi.normalizeCircle` / `circleAliases`），旧动态不丢。
- **插件体系**：`Plugins.BUILTIN` 常驻内置资料库（始终已安装、不可卸载），其余插件仍从在线插件库获取、不默认预装。
- **BasePageActivity** 顶栏支持右侧操作按钮（资料库「上传」）；新增 `FileProvider`（`${applicationId}.fileprovider`）供非 PDF 资料下载后外部打开。

### 已知问题

- 资料库依赖 Supabase 表与 bucket；首次部署需在 Supabase SQL Editor 运行 `supabase/migrations/20261220140000_library_items.sql`。
- 旧版本机上传的资料 `fileUrl` 为空，仅本机可见，需重新上传后才会进入服务端。

---

## 26w51e · 2026-12-17

> 一句话：首页右上角新增 AI 助手入口，接入 DeepSeek 流式对话；入场是四周浮现的彩色跑马灯 + 由重到轻的震动，发消息前面板半透明、发出后才落聊天框。

### 新增

- **AI 助手**（`AiAssistantActivity.kt` + `data/AiAssistant.kt`）：首页 / 总览右上角星芒入口进入，DeepSeek `/chat/completions` 流式输出，带本机课表 / 作业 / 时间上下文与多轮对话；无 Key 或联网失败自动退回本机规则作答。助手自称 **CJIntelligence**。
- **彩色跑马灯边框**（`ui/widget/AuroraEdgeView.kt`）：8 色首尾相接的 `SweepGradient` 绕屏幕四边流动，多层描边模拟光晕；入场从四周向屏幕内收缩浮现（不再整页从上往下刷），退出对称淡出。
- **呼出震动**：`VibrationEffect` 波形由重到轻（振幅 220→30，约 820ms），配合跑马灯渐入；Manifest 新增 `VIBRATE` 权限。
- **AI 半透明浮层**：主题 `Theme.UniHub.AiOverlay`（translucent 窗口）；未发消息前底纹半透明透出首页，发出第一条消息后底纹补实、聊天框淡入上移。

### 改进

- **输入条细节**：placeholder「发消息…」用华文中宋自绘（`SerifHintEditText`），正文仍是无衬线；删掉左侧模型胶囊，发送圆钮不再被挤出裁切。
- **模型配置**：`local.properties` 的 `deepseek.model=deepseek-flash` 经 `BuildConfig` 注入，请求带 `thinking.type=disabled`，避免思考 token 吃掉正文。

### 已知问题

- 需网络才能用 DeepSeek 流式回答；无网络 / 无 Key 时走本机规则，答案较简略。

---

## 26w51d · 2026-12-16

> 一句话：新增「虚拟定位」插件；学习通作业导入改为从「我的课程」逐门进各科作业界面，课程卡片 / 状态文案不再被当成作业存下来。

### 新增

- **虚拟定位插件**（`VirtualLocationActivity.kt`）：基于 Android `LocationManager` 的 `addTestProvider` / `setTestProviderLocation` 伪造 GPS，填经纬度一键定位，内置黄骅校区 / 沧州 / 北京 / 上海常用位置，坐标本地持久化。网页启动器（`p/virtuallocation/index.html`）+ 原生页，从插件库获取后直达。
- **首页「虚拟位置」入口落地**：`ItemRouter` 里原「即将开放」占位改为直达 `VirtualLocationActivity`。
- **模拟位置权限**：`AndroidManifest` 新增 `ACCESS_MOCK_LOCATION`，首次使用需在「开发者选项 → 选择模拟位置信息应用」选 UniHub。

### 改进

- **学习通作业按课程导入**（`HOMEWORK_EXTRACT_JS` v3 / `COURSE_LIST_EXTRACT_JS` v2）：从「我的课程」页只认同时带 `courseid` + `clazzid` 的课程学习页链接，排除课程门户 / 作业 / 考试 / 登录链接；作业抽取只认带作业链接或作业状态词（未交 / 已完成 / 待批阅…）的行，课程卡片、侧栏导航、「课程已结束」「已截止」这类文案不再被当成作业。
- **点课程进作业界面**：批量导入在课程外壳页自动点侧栏「作业」进入该课程作业列表；没解析出具体作业条目时，存一条指向该课程作业界面的入口，点击直接进学习通作业列表。
- **作业页改为只读浏览**（`MODE_BROWSE`）：从作业清单点进来不再显示底部导入条，只留顶栏返回 / 地址栏 / 刷新。
- **清掉旧脏数据**（`HomeworkStore.load`）：读库时过滤「课程已结束」这类被误存的状态文案，首页「最近的作业」不会再显示它们。
- **课程名取值不再串卡**（`COURSE_LIST_EXTRACT_JS` v2）：向上找卡片标题时一旦越过卡片边界（父容器里 ≥2 个课程链接）就停，避免拿到隔壁课程的标题；`课程已结束` 等状态文案不进课程名。

---

## 26w51c · 2026-12-16

> 一句话：圈子后端从 CloudBase 迁到 Supabase，发帖、点赞、图片上传全部走云端；顺带修好了智能门锁和取件码，首页总览与扫码取景也做了打磨。

### 新增

- **圈子后端接入 Supabase**（`data/CirclesApi.kt` 重写）：PostgREST 直连 `circles_posts` / `circles_likes` / `circles_comments` 三张表，图片上传到 public bucket `circles`；无需云函数中间层，也不再受 CloudBase 体验版资源点停服影响。
- **建表与权限脚本**（`supabase/migrations/20261215140000_init_circles.sql`）：三张表 + 索引 + RLS 策略 + anon 授权 + 图片桶策略，一条脚本在 Supabase SQL Editor 跑完即可；重复执行幂等。
- **常用设备保存开门码**（`SmartLockActivity.kt`）：固定设备时把当前 hex 开门码和目标 UUID 一起存进本机，下次一键开门直接用保存的码；已连接设备可点「存码」更新。

### 改进

- **智能门锁 BLE 四个真 bug 修复**（`SmartLockActivity.kt`）：写帧加串行队列（等回调再发下一帧，3 秒超时兜底）、扫描回调同步置位防重入、重连前清 `connectedDevice`、CCCD 订阅完成后再发开门帧。换码后不动、二次开门失效的问题一并解决。
- **淘宝取件码入口换回可用地址**（`TaobaoPickupCodeActivity.kt`）：`h5.cainiao.com` 无 DNS 记录，改用淘宝官方身份码页，首次打开需登录淘宝账号。
- **首页总览课程卡片居中吸附**（`HomeOverviewPage.kt`）：首张与末张都能滚到正中，停手 140 ms 后按卡片中心吸附；「更多」改为收起总览回首页本体。
- **课表表头日期与作息可配**（`TimetableStore.kt`）：表头按开学日期算真实月日，不再写死；12 节上课时间在课表页可逐条改，通知栏与课表共用同一份。
- **首页 Tab 与启动页**：冷启动落在总览层，点「首页」回本体、再点回总览；从其它 Tab 点回首页也直接进总览。
- **扫码取景框放大**（`HomePage.kt` / `CameraPreview.kt`）：卡片高度 300→320 dp、取景角标边长 206→264 dp，相机预览放大 1.20 倍，暗边被裁到框外。
- **下架「课程表 Pro」插件**：与内置课表重复，从插件库 manifest、仓库文件、图标映射和原生白名单里一并移除，已装过的会自动清理。

### 安全

- Supabase 使用新版 **Publishable key**（`sb_publishable_...`）：只放 `apikey` 请求头，不再塞进 `Authorization: Bearer`（新 key 不是 JWT）。
- 项目 URL / key 走 `local.properties` → `BuildConfig` 注入，源码、README、Git 仓库里都不出现真实值。

### 已知问题

- 圈子 RLS 当前对 anon 全读写，身份靠客户端传 `owner_id`，没有服务端鉴权；评论只有计数，完整评论区尚未实现。
- 登录仍是纯客户端实现，验证码本机生成 / 本机校验；Brevo Key 仍会被打进 APK，可反编译提取。
- 课程、扫码历史仍是本机 Mock 数据；包名仍为占位符 `com.example.applicationoneapp`。

---

## 26w51b · 2026-12-15

> 一句话：作业抓取能钻进「课程外壳页」了，并且可以一键导入全部学科的作业。

### 新增

- **全部学科批量导入**（`BrowserActivity.MODE_HOMEWORK_ALL` + `COURSE_LIST_EXTRACT_JS`）
  从「我的课程」页枚举课程卡片（`courseid` + `clazzid` 链接，含 onclick / data-url 里的地址，
  也递归 iframe / shadow root），再逐门打开课程页 → 找「作业」入口或内嵌 frame → 抓作业列表；
  进度在底栏实时显示，可随时「停止并保存已导入的」。
- **作业清单合并写入**（`HomeworkStore.merge`）
  批量导入按「链接 / 课程+标题」覆盖同一条，这次没打开成功的课程不清掉旧条目。
- **作业页新增「导入全部学科作业 →」按钮**（`HomeworkActivity`）

### 改进

- **作业抽取脚本升级到 v2**（`BrowserActivity.HOMEWORK_EXTRACT_JS`）
  在原有选择器扫描之外：扫 open shadow root、收集跨域 iframe 的 src、收集导航里的
  「作业」入口（含 onclick / data-url 里藏的地址）；诊断新增 `frames` / `navWork` /
  `classes` / `links`，抓不到时能直接看出是外壳页还是识别失败。
- **课程外壳页自动钻进内嵌作业页**
  当前页只有顶部导航、正文在内嵌 iframe 时，自动打开「作业」入口或内容 frame 再抓，
  最多 3 次（批量导入里每门最多 4 次），不会在 frame 之间来回打转。

---

## 26w51a · 2026-12-14

> 一句话：新增「学习通作业」插件 —— 作业清单抓到本机只做截止提醒，点一条跳回学习通原页面作答。

### 新增

- **学习通作业插件**（`plugin_repo/p/homework/` · `manifest.json` 第 8 项）
  网页启动器：入口与说明从在线仓库下载，按钮经 `UniHubPluginHost.openNative("homework")` 调起 `HomeworkActivity`。
  不默认预装，需在插件库点「获取」。
- **作业清单页**（`ui/HomeworkActivity.kt`）
  深色统计卡（待交 / 已交 / 已截止未交 / 本周到期）+ 按截止时间排序的清单：课程名、标题、
  状态徽标（待交 / 已交 / 待批阅）、截止时间与倒计时（30 秒刷新）。点一条用内置浏览器打开学习通
  那条作业的原页面作答；长按可复制链接 / 拿系统浏览器打开 / 删除单条。
- **作业抓取**（`ui/BrowserActivity.kt` 新增 `MODE_HOMEWORK` + `HOMEWORK_EXTRACT_JS`）
  内置浏览器的第三种导入模式：不认单一 class，按一批候选选择器扫（`work-item` / `workList li` / `tr`…），
  递归进同源 iframe，从每个块反推标题 / 截止时间 / 状态 / 作业链接；列表异步填充时按 800~1600 ms
  退避重抓 5 次，失败弹「作业诊断」可一键复制。
- **作业解析器**（`data/HomeworkParser.kt`）
  时间格式归一（`2026-12-20 23:59` / `2026年12月20日` / `12-20 23:59` / `剩余2天3小时` / `明天 09:00`）、
  状态归一（未交 / 已完成 / 待批阅）、标题清洗与同链接去重；自带 MiniJson，JVM 可直测
  （`HomeworkParserTest`，8 个断言全绿）。
- **作业仓库扩展**（`data/HomeworkStore.kt`）
  `Homework` 增加 `status` / `url`，旧 JSON 缺字段按空处理；新增 `save(source)` / `updatedAt` /
  `summary` / `statusLabel` / `normalizeStatus`；`nearest()` 只看没交的，全交完才回落到最晚一条。

### 改进

- 首页总览「最近的作业」大字与副标题可点击，直接进作业清单页。
- 内置浏览器顶栏文案改成按模式取，新增 `EXTRA_TITLE` / `EXTRA_SUBTITLE` 供调用方覆盖；
  诊断弹层抽成成绩 / 作业共用的一份。
- 工具入口图标补 `ic_service_homework`，`ToolVisuals` 增加 `homework` 映射（首页卡片与插件库一致）。

### 修复

- **学习通登录页整屏发白（报「打不开」）**：`BrowserActivity` 的 WebView 原来用
  `FORCE_DARK_AUTO`，系统深色模式下它会把学习通登录页反成「白底白字」——DOM 里有字、
  `innerText` 也有 66 个字符，但人眼看就是纯白屏。改成 `FORCE_DARK_OFF`：第三方站点
  （学习通 / 教务系统）保持自己的配色；本地 `*_home.html` 本来就走 `?dark=` 参数，不受影响。
  第三方 URL 的 WebView 底色同时固定白色，深色模式下不再先闪一块黑。
- **白屏判定误报**：作业模式 `onPageFinished` 原来按 `innerText.length < 80` 判「页面几乎是空的」，
  而学习通登录页正文只有 66 字，任何时候都误报。改成数 `input` / `input[type=password]` + 文字量：
  有输入框就提示「已到学习通登录页：登录后进『我的课程』→ 课程 → 作业列表」。
- **加载中分不清白屏**：加了一层「正在打开页面…」提示，`onPageStarted` 显示、`onPageFinished` 收起。
- **学习通证书链**：新增 `onReceivedSslError`，仅对 `chaoxing.com` / `chaoxing.cn` 放行
  （国产 ROM 的 WebView 常缺中间证书，表现为空白页）；其它域名照常拦下并提示。
- **入口更近一步**：作业导入页默认开「我的课程」（`mooc1.chaoxing.com/visit/interaction`），
  底栏加三颗快捷入口「学习通登录页 / 我的课程 / 门户首页」，不用再手敲地址栏。

### 安全

- 作业只存课程名、标题、截止时间、状态、作业链接；不抓题目、不缓存答案，作答始终在学习通原页面完成。

---

## 26w50b · 2026-12-12

> 一句话：插件库整体搬到线上、成绩单可以导入，首页再点一次「首页」滑出今日总览。

### 新增

- **首页总览层**（`ui/page/HomeOverviewPage.kt`）
  在「首页」Tab 上**再点一次「首页」**即滑出（再点一次收起，返回键也可以收起）。整页不新开 Activity，
  盖在首页之上、悬浮导航条之下：导航条位置、高度、四个 Tab 全部保持原样。
  - 顶部：两行 **华文中宋**大字「最近的作业」「还有 X 天 Y 小时截止」，水平居中；下面一行小字写「课程名 的作业 · 截止时间」。
  - 中部：最近要上的课——横向滚动卡片，紫色「今日课程 / 明日课程 / 周X课程」标签 + 课程名 + 「第 N 节起 · 地点」。
  - 底部：「工具启动」里设为常用的入口排成 4 列网格，末尾固定一格「更多」直达插件库。
  - 内容在「状态栏到导航条之间」的可视区里垂直居中，不顶在屏幕上方；倒计时每 30 秒刷新。
- **作业数据仓库**（`data/HomeworkStore.kt`）
  SharedPreferences 存 JSON；`nearest()` 优先取「还没截止里最早的一条」，全部过期取最近一条并显示「已截止」；
  `countdownText()` 按天 / 小时 / 分钟三级降级。目前没有教务作业接口，空数据走 `demo()` 兜底
  （概率论与数理统计A，截止「明天 14:29」动态算），后续接抓取只改写入侧。
- **「最近要上的课」计算**（`data/TimetableStore.upcoming()`）
  今天只看「还没下课」的课，往后最多看 7 天，按当前周走 `weekMatches` 过滤单双周 / 起止周，按时间先后排序。
- **在线插件仓库**（`data/PluginRepo.kt` / `ui/WebPluginActivity.kt` / `ui/PluginsActivity.kt`）
  插件内容放在 GitHub Pages：插件库页面 fetch `manifest.json` 展示插件，点「获取」通过 JS Bridge 把
  `entry` 指向的 HTML 下载进 `filesDir`，首页出现卡片后由 `WebPluginActivity` 打开本地页面。
  manifest 里的 `version` 变大时按钮变「更新」，覆盖下载即可——**上架 / 更新插件不再需要发新版 APK**。
- **六个旧原生插件改为「网页启动器」**（`data/Plugins.kt`）
  门锁 / 地图 / 取件码 / 淘宝取件码 / 课程表 / 开发者测试 / 成绩单的原生能力仍在 APK 里，
  但入口与说明必须从在线仓库获取；`Plugins.BUILTIN` 固定为空，`defaultInstalled()` 返回空列表，
  未下载前任何入口都到不了这些页面。`WebPluginActivity.openNative(id)` 是唯一白名单。
- **成绩单导入**（`data/GradeParser.kt` / `data/GradeStore.kt` / `ui/BrowserActivity.kt` / `ui/GradesActivity.kt`）
  内置浏览器新增「成绩」模式：打开 `grade_home.html`，在教务系统成绩查询页点「导入当前页成绩」，
  `GRADE_EXTRACT_JS` 只把表格每行的字段名和值搬回来，字段归一与容错全在 `GradeParser`（不依赖 `org.json`，可 JVM 单测）。
  成绩单页改为：绩点总览（GPA / 已修学分 / 课程数）+ 按学年学期筛选的明细，教务没给绩点时按 4.0 制兜底换算。
- **淘宝取件码插件**（`ui/TaobaoPickupCodeActivity.kt`）：打开直达菜鸟取件页，非 http(s) scheme 交系统拉起 App。
- **华文中宋全局缓存**（`common/Fonts.kt`）：`stzhongs.ttf` 约 12MB，改为全进程单例，课表页与总览页共用。
- **工具入口单一来源**（`ui/widget/ToolVisuals.kt` / `ui/ItemRouter.kt`）：标题 / 图标 / 配色与 id → 页面路由
  从 `HomePage` 与 `MainActivity` 收敛出来，首页与总览页点同一个卡片去同一个地方。

### 改进

- **流体云通知卡片压成两行**（`res/layout/notification_fluid_cloud.xml`）：行 1 时间 + 地点，行 2 课程名 + 倒计时，
  四段信息一个不少，内边距从 18/20dp 收到 12/18dp，卡片更紧凑。
- **智能门锁「一键开门」**（`ui/SmartLockActivity.kt`）：常用设备区与附近设备列表里已固定的设备，
  按钮由「连接」改为「开门」，点击自动扫到该 MAC → 连接 → 写开门帧，15 秒扫描超时兜底。
- **节次作息时间表统一**：原先散在 `TimetablePage` 的 `periodStartMin / periodEndMin` 迁到 `TimetableStore`，
  课表页改为委托，总览页的「第 N 节起」与课表时间轴不会再是两套时间。
- 总览层与首页数据同步：从「更多」进插件库获取 / 移除后返回，作业、课表、常用三块自动重读重画。
- `MainActivity.openItem` 改为委托 `ItemRouter`，提示文案仍走首页的自定义 Toast。

### 说明

- 插件库与插件内容依赖 `PLUGIN_REPO_BASE`（`local.properties` 注入的 GitHub Pages 地址），离线时用 `assets/plugins.html` 兜底（内置列表为空）。
- 本次无云函数与接口变更，后端无需重新部署。
- 总览页的「最近的作业」在接入教务作业抓取前显示兜底示例，接入后自动切真实数据。

---


## 26w50a · 2026-12-10

> 一句话：课表按周数显示、点赞状态跨页一致；新增流体云通知栏与两个插件，圈子大图查看与切页底栏一并打磨。

### 新增

- **课表按周数过滤**（`data/TimetableStore.kt` / `ui/page/TimetablePage.kt`）
  顶部新增周数切换条 `◀ 第 X 周 · N 门课 ▶`，左右箭头切周，点中间弹出设置面板，可自定义当前周 / 总周数（1~30）/ 开学日期（按日期自动推算当前周）。
  网格只画当前周有课的课程，支持 `1-16周`、`1-8周(单)`、`1,3,5周`、`单周` 等各种周次写法。
- **圈子动态点赞状态跨页一致**：云函数 `/posts` 返回 `likedByMe`，列表与详情页共用同一份点赞状态；点过赞的爱心在列表和详情里都是红的，返回列表自动同步。
- **课程表流体云通知栏**（`data/FluidCloud.kt` / `ui/FluidCloudNotifier.kt` / `ui/FluidCloudReceiver.kt`）
  把「下一节课」的时间、地点、课程、倒计时以常驻通知推到系统下拉栏，AlarmManager 每分钟刷新倒计时，点通知回到开发者测试页；
  支持一键推送 / 移除与免打扰开关，页面卡片与通知共用同一份快照。API 33+ 走 POST_NOTIFICATIONS 运行时申请。
- **两个新插件**（均不预装，需到插件库「获取」）：
  - **多多取件码**（`ui/PickupCodeActivity.kt`）：点卡片直达拼多多取件码页，非 http(s) scheme 交系统拉起 App；首次打开需登录拼多多。
  - **开发者测试**（`ui/DevTestActivity.kt`）：流体云预览测试台，展示下一节课倒计时胶囊卡与通知推送 / 移除入口。

### 改进

- 删除内置示例课表，未导入时显示「未导入课表」空态；长按「导入课表」按钮清空课表（不是长按课表本身）。
- 换上一整套新图标：爱心（未点赞灰描边 / 已点赞红实心）、全局设置、编辑组、更多、智能门锁、退出登录（红色）、常见问题。
- 点赞从文字 `♥/♡` 改为爱心图标 + 数字；删除评论数（原本的 💬 emoji 与数字一并移除）。
- 「退出登录」加图标并与上方菜单行对齐。
- **插件库精简**：去掉评分 / 人次统计，排序只留「推荐 / 最新上架」。
- **首页功能卡片对齐**：奇数行最后一张补等宽占位，保持半宽独占一行，右侧不再长短不一。
- **「获取插件」入口常驻**：移到 `PageShell` 固定底栏，编辑常用 / 下拉刷新 / 切面板都不会把它挤掉；切页时随工具页一起平移。
- 所有插件取消默认预装，`defaultInstalled()` 固定返回空列表。

### 修复

- 详情页点赞初始化改为服务端返回的 `likedByMe`，不再每次进来都变回未点赞。
- 列表页点赞成功后同步内存中的 `remotePosts`，点进详情时状态不回退。
- **编辑常用后插件组消失**：勾了插件却不在已安装列表时自动补装，避免「常用里有插件卡、插件组没了」的分裂状态。
- **切页时「获取插件」底栏短暂暂留**（`MainActivity.kt`）：固定底栏原先没跟 `sheet` 一起平移，切走后要等 420ms 动画结束才消失；现在 footer 与 sheet 同步 `translationX`，跟着工具页一起滑出。
- **圈子大图查看器**（`ui/PostDetailActivity.kt`）：点图片或空白处可关闭（原来点图关不掉），返回键只关看图遮罩不退出详情页；
  背景由纯黑改为半透明压黑，底下详情页透出来；图片按原始宽高比等比显示（小图保持原像素、大图缩到屏幕内），不裁切不拉伸。

### 后端依赖（部署提醒）

- `cloudbase/functions/circles-api/index.js` 的 `/posts` 接口新增 `ownerId` 参数与 `likedByMe` 返回，**需重新部署该函数**后点赞状态才会一致；未部署时前端一律按未点赞显示。

---

## 26w49d · 2026-12-07

> 一句话：课表实时状态板块 + 首页组体系收敛为纯插件驱动，并整体打磨。

### 新增

- **课表「正在上课 / 即将上课」状态板块**（`ui/page/TimetablePage.kt`）
  读取当天 + 当前周课程，按节次作息实时计算四档状态：正在上课（大字课程名 + 小字「距下课还有 N 分钟」）、
  30 分钟内上课（「还有 N 分钟上 课程名」）、其余有课（「今天上午/下午/晚上 上 课程名」）、今天没课（「今日无课程」）。
  文字强制使用**华文中宋**（`assets/fonts/stzhongs.ttf`），水平垂直居中；长按板块可在课表最下面 ↔ 最上面之间切换。
- **首页功能卡片长按「设为常用 / 从常用移除」**，配合「常用」分区常驻显示（空时给提示行，不再整体消失）。

### 改进

- **首页「组」体系收敛为纯插件驱动**：`HomeGroups.CATALOG` 清空，内置测试项
  （科学上网 / 资料 / 取件码 / 虚拟位置 / 成绩单 / 校历 / 空闲教室 / 课表浏览器）全部移除，
  功能一律从插件库「获取」后出现；未获取的插件不出现在「新建组 / 编辑常用」可选项里。
- 新建组 / 编辑常用可选目录 = 内置功能 + 已获取插件（`selectableCatalog` / `isKnown`）。
- 内置「校园地图」与插件「实景地图」共用 id，统一改名为「实景地图」。
- 课表周数条固定在网格下方，不随状态板块置顶移动。
- 全局设置删除「偏好保存在本机…」副标题，语言切换（中文 / English / 跟随系统）真正落到 App Locale 并 recreate 生效。
- NFC 面板删除「宿舍门禁 / 图书馆闸机 / 食堂刷卡机」三行说明，改「功能逐步开放」。
- 内置浏览器首页删除「先试一次？」卡片与「回到本页」按钮。

### 修复

- 扫码预览画面横躺 90°：`CameraPreview.configureTransform` 检测缓冲方向与控件方向不一致时补转 90° 并交换宽高。

---

## 26w49c · 2026-12-06

> 一句话：底部导航选中药丸从「贴着格子左缘」改回「格内居中」。

### 修复

- **黑色选中方块偏右 / 不居中**（`ui/widget/Widgets.kt`）
  上一版为了修「药丸不显示」，在 `onSizeChanged` 里手动 `indicator.layout(gapH, …)` 立即摆放；
  但随后 `FrameLayout.onLayout` 仍会按 `LayoutParams` 再摆一次子 View，`leftMargin = 0` 把手动
  摆放覆盖回 x=0，药丸实际落在 `tabW × selected`，少了每格 `gapH`（6 dp）的左内缩，视觉上贴左、不居中。
  改为 `leftMargin = gapH`，手动摆放与系统布局两条路径结果一致，药丸回到格内左右各缩 6 dp、正对文字。

### 改进

- 上一版登录/注册分段、已登录极简启动页、首页「组」体系与编辑组同步、URP tbody 课表导入一并纳入本次发布。

---

## 26w49b · 2026-12-06

> 一句话：插件库上线 + 智能门锁从「即将开放」变成能连能测的 BLE 工具。

### 新增

- **插件库**（`design/plugins.html` → App 内 `ui/PluginsActivity`）
  - 首页「获取插件」进入，Edge Add-ons 风格：黑白极简 + 橙色点缀，半透明顶栏。
  - 分类导航 + 搜索 + 排序 + 安装状态本地存储，推广位 4 组自动轮播。
  - 配套开发者文档（`design/plugins-dev.html`）：manifest / 生命周期 / `ctx` API / 发布流程。
- **智能门锁 BLE 测试台**（`ui/SmartLockActivity`）
  - 扫描附近 BLE → 连接 GATT → 枚举全部服务/特征值 → 自由发帧。
  - 常用设备置顶固定（长按固定/移出，本地持久化）、「只看门锁」过滤无关设备。
  - 握手 `55AA0010`、开门 `55AAFF0B0000` / `55AAFF0B0001000A` 三帧一键发送，hex 自定义输入。
- 首页「组」体系：常用分组 + 编辑组，`智能门锁/科学上网/资料/取件码` 默认入口。

### 改进

- 空闲教室 / 成绩单 / 校历 / 学习资料四个二级页面统一继承 `BasePageActivity`。
- 启动页面偏好：可设为课表 / 圈子 / 我 / 指定二级页。
- BLE 扫描节流 + 连接重试，避免密集广播时主线程卡死。

### 安全

- 密钥一律走 `local.properties` 注入 `BuildConfig`，源码不落真实 Key。

---

## 26w49a · 2026-12-02

> 一句话：课表导入在「表格结构对、每个格子却读不到字」这种情况下，终于有了能打赢的兜底。

### 修复

- **表格有骨架、DOM 字数 1099 / 1306，但逐格「有字 0」**（`EXTRACT_JS` → v6）
  这一轮把 v5 的现场诊断（`原文` 有值、`有字` 全 0）当作分岔点，加了两条互相独立的兜底：
  1. **`innerHTML` 去标签取字**：完全不碰 DOM 文本节点，只做字符串处理。页面脚本重写了
     `innerText` / `textContent`（老 IE 兼容 shim 常见）、或 WebView 对隐藏子树处理与 Chrome 不同，
     都能靠这一条把字捞回来；顺带解码 `&nbsp;` / `&#160;` 等实体。
  2. **坐标重建 `geomGrid()`**：正方那种「表格只画线、课程文字画在绝对定位 div 覆盖层」的排版，
     `<td>` 里一个字都没有，`table.textContent` 也可能只有脚本文本。改成只认坐标：
     拿表格行列边界，把落在表格区域内的文本节点按**容器矩形重叠最多**的行列归位，
     再用容器高宽反推 `rowspan` / `colspan`，晚间 9-12 节和一格多课都保住。
- **诊断从「有字 0」细到能定位病因**：每张表新增「td 几个 / 其中几个 td 自己也没字 /
  `innerHTML` 多长 / 从 HTML 捞到的样本 / 走的是 dom 还是坐标重建（via）」。
  下次再读不到字，一眼分清是「字不在 td 里」还是「取文本的路子不对」。

### 改进

- debug 包开启 WebView 远端调试（`WebView.setWebContentsDebuggingEnabled`），
  `tools/webview_eval.py` 可以直接用 CDP 在**真实 WebView** 里跑 `EXTRACT_JS`，
  既能复现「Chrome 能跑、App 里不行」，也能 `--shim textContent,innerText` 模拟属性被打空。
  debug manifest 把内置浏览器临时导出来，方便 `adb shell am start` 直达某个页面。
- 新增两个回归页与夹具：`geom_timetable.html`（字全在覆盖层，坐标重建 7 门课）、
  `iframe_wrapper.html`（iframe 套壳）、`pseudo_timetable.html`（表单值 + 伪元素）。
  单测 24 个全绿。

## 26w46b · 2026-11-13

> 一句话：课表导入从「只认一种页面」改成「页面长成什么样都能读出课」，并把失败原因摊开给你看。

### 修复

- **课表导入读不到字**（`BrowserActivity.EXTRACT_JS` → v5）
  现场表现是「表格 12 张、0 列 × 0 行、每张表有字 0」，但页面明明看得见课表。根因不在选表，而在取文本：
  1. **可编辑课表**：格子里的字在 `<input value>` / `<textarea>` / `<select>` 里，`textContent` 是空的 → 兜底读 `value`；
  2. **伪元素画的字**：`::before` / `::after` 的 `content` 不进 DOM 文本 → 问 `getComputedStyle(el, '::before')`；
  3. **页面套壳**：课表在同源 iframe / frame 里（VPN 门户 → 教务系统 → 查询页）→ 递归进子文档，最多三层；
  4. **组件化页面**：表在 open shadow root 里，`document.getElementsByTagName('table')` 穿不进去 → 单独捞。
  每张表的诊断信息新增「原文」（DOM 里真实字数）与「整页文字 / 各文档字数」，一眼分得清「页面没内容」还是「我们没取到」。
- **整格糊成一行时课程名吃掉地点前缀**（`TimetableParser`）
  `移动互联网技术 第一实验楼机房C104` 被切成课程名「移动互联网技术 第一」+ 地点「实验楼机房C104」。
  现在先按空格切「课程名 / 地点」，再按特征词切，并把「第一 / 第二 / 教三 / 三号」这类建筑名前缀一起划进地点。
- **重试次数文案对不上**：整页空时重抓上限是 8 次，按钮却一直显示 `x/5`。现在显示当前这一轮的真实上限。

### 改进

- 新增回归页与单测：`iframe_wrapper.html`（课表在 iframe 里）、`pseudo_timetable.html`（字在表单值与伪元素里），
  单测 23 个全绿；`tools/probe_extract.py` 支持 `--local`，能把探针页放在页面同目录以加载 `<iframe src>` 相对路径。
- 抓取夹具统一到 v5 格式（`zf_kb_grid.json` / `zf_sample_grid.json` / `hidden_grid.json` /
  `vertical_small_grid.json` / `iframe_grid.json` / `pseudo_grid.json`）。

## 26w46a · 2026-11-12

> 一句话：从「点一下就能进的 Demo」变成「真的要收验证码才能进」，顺带把校园搬进了 3D。

### 新增

- **邮箱验证码登录**（`LoginActivity`）
  两步式流程：填邮箱 → 收 6 位验证码。验证码 `SecureRandom` 生成、5 分钟有效、60 秒重发冷却、最多输错 5 次；邮箱格式与验证码长度即时校验，出错时输入框横向抖动提示。
  发送走 Brevo 事务邮件接口，只用 `HttpURLConnection` 与 `org.json`，没有引入 Retrofit / OkHttp。debug 包在邮件发不出去时会把本次验证码直接显示在界面上，方便联调。
- **本地登录态**（`AuthStore`）
  邮箱、昵称、登录方式、注册时间写入 `SharedPreferences`；重启 App 免登录，`MainActivity` 增加未登录兜底跳转。昵称缺省时从邮箱前缀推导（`ruining.liu@x.edu` → `Ruining Liu`）。
- **实景地图**（`CampusMapActivity`）
  WebView 里跑 three.js 渲染的校区模型，GLB 已经内联进 `assets/map/campus.html`，**整页约 1.3 MB、完全离线**，不联网也能转。支持拖动旋转、双指缩放、点楼层高亮，底部四个视角开关：周边建筑显隐 / 黄昏氛围 / 自动环绕 / 鸟瞰。原生顶栏重绘，字号与描边和 App 其它页面同源；WebView 渲染进程崩溃有降级提示，不会白屏。
- **插件管理新增「实景地图」入口**
  作为「已内置插件」固定排在插件列表顶部，点开直达 3D 校区，和课程、饮水这类可开关插件区分开。
- **「我」页接入真实身份**
  头像取昵称首字母，标题下方同时显示昵称与登录邮箱；新增「退出登录」，二次确认后清空登录态并回到登录页（本机课表与设置保留）。

### 改进

- **品牌统一为 UniHub**
  上一版残留的 `CampusLink` 全部替换：主题名 `Theme.UniHub` / `ThemeOverlay.UniHub.*`、关于弹层的 `CampusLink` 字样、客服邮箱改为 `hi@unihub.app`、应用名与启动器标签统一为 `UniHub`。
- **启动流程拆成两段**
  开场页（`LaunchActivity`）只负责墨色晕染那套动画，播完按登录态分流；登录独立成页。两屏都用淡入转场（`anim/route_in`、`route_out`），因为视觉上登录页正好承接开场页结尾的白底、墨色与 `Hello`，滑动切换会打断这层衔接。
- **关于弹层换真实 Logo**
  原先那个用文字「CL」拼的方形占位块，换成了 `ic_logo_mark` 位图，并加了一圈描边呼应卡片风格。
- **图标改为脚本统一产出**
  启动器图标、系统闪屏、开屏圆盘上的 Logo 来自同一张源图，`tools/make_icons.py` 抠白底后按各场景安全区比例出图（自适应图标 60%、传统图标 86%、闪屏白盘 50%、开屏圆盘 62%）；`tools/preview_icons.py` 生成圆形／方形遮罩与闪屏预览。密度资源由 `webp` 换成 `png`，各密度独立出图而不是缩放同一张。
- **设置里的版本号改为读取构建信息**
  不再写死 `1.4.0`，直接显示 `BuildConfig.VERSION_NAME`，跟版本号规则绑定。

### 安全

- **Brevo API Key 移出源码**
  原先硬编码在 `AuthConfig.kt` 里，推公开仓库等于把发信额度送人。现在写在 `local.properties` 的 `brevo.apiKey`（不入库），由 Gradle 注入 `BuildConfig` 后运行时读取；别人 clone 下来该值为空，App 只提示「未配置 Brevo API Key」，不会崩。**同时这也是提醒：客户端持有 Key 终究不安全，上线前应把「生成验证码 + 调邮件」搬到服务端。**

### 已知问题

- 登录是**纯客户端**实现：验证码在本机生成、本机校验，登录态也只存在本机 `SharedPreferences`，换设备或清数据就要重新验证。真正的账号体系需要服务端签发 token。
- 3D 地图首次进入有 1–2 秒模型解析时间，期间显示「正在加载校园模型」。
- 地图资源使 APK 体积从约 5.7 MB 增至约 6.8 MB。

---

## 1.0 · 2026-10-19

首个可运行版本，对应提交 `087d47c`。当时还没启用 `26wNNx` 编号，所以这一版直接记作 1.0。

- 四页主界面：首页（快捷启动 / NFC / 扫码）、课表、圈子、我
- 开屏动画：圆盘呼吸 → 白盘放大铺满 → 墨色晕染 → `Hello` 上浮 → 按钮浮现
- 8 套底部弹层：设置、常见问题、关于、隐私、联系、赞助、插件、会员
- 亮 / 暗 / 跟随系统三档主题，`SharedPreferences` 持久化
- 全代码构建 UI，零 layout XML，392 dp 等比缩放
- HTML 交互原型（`design/`）作为设计源，原生实现逐屏对齐

---

## 更早

`087d47c` 之前只有原型阶段的探索（`design/` 下的 HTML 单页），没有形成可安装产物，不单独记版本。
