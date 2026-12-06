# 智能门锁逆向分析报告

日期：2026-12-06
样本：
- `天猫校园.apk` — com.tmall.campus.and v5.8.6（121MB，阿里 SecurityGuardSDK 加固，`libsgmain.so` 6.8.260602）
- `base.apk(1).1` — com.kb.door v1.0「开门」（54KB 分片，R8 + AndResGuard 混淆，含 `assets/kb_integrity.sha` 自校验）

## 一、结论（先说人话）

1. **门锁是 BLE（低功耗蓝牙）锁**。开门 = 手机蓝牙直连锁体，写一条 `55AA` 开头的自定义帧指令。不是纯服务端指令，也不是 NFC。
2. **天猫校园 App 里没有独立的门锁模块**。它的"开门"是一个 H5/WebView 页，真正开锁时本地起了一个 `fktm` 服务（飞天锁），把钥匙/凭证发给锁。
3. **`com.kb.door`「开门」工具 = 独立 BLE 客户端 + 从天猫校园本地服务拉钥匙**。它自己没有伪造任何服务端凭证，核心手段是：
   - 用 `activationKey`（32+ 位 hex）激活
   - 连 `127.0.0.1` 天猫校园的本地 HTTP 服务，发 `fktm-cookie-pull-v1\n` 报文把「cookie / 钥匙」拉出来（方法 `com.kb.a.b.j()`，提示语含「天猫校园未启动」「已连接，但还需要…钥匙」）
   - 拉到的钥匙用 AES/GCM 加密（`key_cipher` / `key_iv`）存本地，密钥存 AndroidKeyStore（`kb_door_key_v1`）
   - 下次开锁：解密钥匙 → 拼 `55AAFF0B...` 帧 → `BluetoothGatt.writeCharacteristic` 写进锁

## 二、关键协议还原（从 dex 字符串池）

### BLE 帧指令（发给锁的 payload）

| 帧 | 推测含义 |
| --- | --- |
| `55AA0010` | 握手 / 查询锁状态 |
| `55AAFF0B0000` | 开门指令（基础） |
| `55AAFF0B0001000A` | 开门指令（带参数变体） |
| `55AAFF0D` / `55AAFF0D00000B` | 状态/校验类指令 |
| `55AAFF13000011` | 另一类写操作 |
| `FF0B0000` | 开门帧的载荷段 |

`55AA` = 帧头（魔数），`FF0B` 是开门命令字，后面跟参数。

### BLE UUID

| UUID | 用途 |
| --- | --- |
| `00002760-08c2-11e1-9073-0e8ac72e1001` | 锁的特征值（读写开锁指令） |
| `00002902-0000-1000-8000-00805f9b34fb` | 标准 CCCD（使能 notify） |

### 密钥/凭证机制

| 键 | 说明 |
| --- | --- |
| `activationKey` | 激活钥匙，32+ 位 hex，存 `door_prefs`（SharedPreferences） |
| `key_cipher` / `key_iv` | 从 fktm 服务拉到的钥匙密文 / IV |
| `kb_door_key_v1` | AndroidKeyStore 里的 AES 密钥别名 |
| `kb_door_secure` | 另一个存储键（`com.kb.a.b.i()`） |
| `doorlocks` | 锁列表存储键 |
| `{"configured":false,"mac":"","tail":""}` | 锁配置结构 |

### 网络动作

| 动作 | 说明 |
| --- | --- |
| `key-pull` / `key-pull-silent` | 从服务端拉钥匙（正常/静默） |
| `fktm-cookie-pull-v1\n` | 连本地 `127.0.0.1` 天猫校园 fktm 服务拉 cookie 的报文 |
| `apk-download` / `update-check` / `update-check-manual` | 自更新 |
| `https://sharechain.qq.com/2fc65830b044f6eed490ca3e638aff72` | 腾讯共享链分享页（版本/激活入口） |
| `ec1d5e716c91128668c18fd4e5ac7007b754bdf186bb7e8a18d228ff14ea8cf0` | 硬编码 64 位 hex（激活 key 校验 seed 或固定密钥，需方法体确认用途） |

### 核心类 `com.kb.a.b`（12 个静态方法）

| 方法 | 职责 |
| --- | --- |
| `a` | 工具（空串常量，疑似 hex/字节转换） |
| `b` | 抓 `sharechain.qq.com` 分享页，正则剥 HTML 提 `html_content`，解析版本/更新/激活信息 |
| `c` | AES/GCM 解密（`key_cipher`/`key_iv`） |
| `d` | 取/存 `mac` |
| `e` | AndroidKeyStore 生成 `kb_door_key_v1` 密钥 |
| `f` | 清洗非 hex 字符（`[^0-9a-fA-F]` 替换） |
| `g` | 读写 `doorlocks` 里的 `activationKey` |
| `h` | 版本号比较 |
| `i` | 读写 `kb_door_secure` |
| `j` | **核心**：连 `127.0.0.1` 发 `fktm-cookie-pull-v1\n`，从天猫校园本地服务拉钥匙 |
| `k` | AES/GCM 加密 + 拼 `{mac, tail}` 存配置 |
| `l` | 配置序列化 `{"configured":false,"mac":"","tail":""}` |

## 三、对"UniHub 不依赖天猫校园"的影响

**事实修正**：`com.kb.door` 也没有真正脱离天猫校园。它的 `j()` 方法明确要连 `127.0.0.1` 从天猫校园进程拉 cookie，提示语「天猫校园未启动」证明它**依赖天猫校园 App 在后台运行并起了 fktm 本地服务**。

所以真正的"脱离天猫校园"只有一条路，且分两个阶段：

### 阶段 A：拿到这把锁的钥匙（必须从天猫校园/服务端获取一次）
钥匙（cookie/token）是服务端按「账号 + 锁 + 设备」签发的，短期有效。要长期独立开锁，必须：
1. 逆向天猫校园的 fktm 服务协议（`libsgmain` 加固，重），或
2. 动态 hook 天猫校园进程，在它 pull 到钥匙后把明文钥匙 dump 出来（Frida + 脱壳）

### 阶段 B：钥匙到手后，独立开锁
- BLE 扫描找到锁（`BluetoothGatt` + 锁 MAC）
- 连特征值 `00002760-...`
- 用钥匙构造 `55AAFF0B...` 帧写入

**风险**：钥匙有 TTL 和服务端风控，抓一次"长期复用"大概率会被服务端拒绝（时间戳/心跳/设备绑定校验）。这是绕不过去的硬约束，不是代码能解决的。

## 四、UniHub 侧落地建议（可执行）

第一步不写"伪造开锁"，先做**可验证的最小闭环**：

1. **BLE 锁交互层**（原生 Kotlin，替代 WebView）：扫描 + 连接 + 写 `55AA` 帧，先做「扫描到锁 + 写握手帧看锁是否响应」，这一步不依赖任何凭证，纯蓝牙层，能立刻验证协议对不对。
2. **凭证存储层**：`activationKey` + AES/GCM 加密的钥匙，复用 AndroidKeyStore，照 `com.kb.door` 的 `kb_door_key_v1` 思路。
3. **动态获取钥匙**（真正的难点）：Frida hook 天猫校园，dump 出 fktm pull 到的明文钥匙，确认钥匙格式和 TTL。

## 五、下一步（需要你定）

- 锁的**具体型号 / 厂家**（锁体上有没有品牌丝印，比如"飞天""KF""叮咚"等）？这决定 `55AA` 帧的精确格式和钥匙是否通用。
- 是否要我先写 **BLE 交互层的最小工程**（能扫描、连接、发握手帧），用你的锁实测协议？
- 是否需要走 **Frida 动态 dump 钥匙**这条路？（需要 root 或模拟器 + 天猫校园脱壳）
