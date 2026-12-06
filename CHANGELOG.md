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
