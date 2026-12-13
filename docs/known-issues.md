# 已知问题：构建环境的网络阻断（2026-12-04）

## 现象（已解决，保留记录）

> ✅ **2026-12-04 晚：本机网络恢复，`./gradlew build` 已 BUILD SUCCESSFUL；以下为当时记录。**
> 期间还修复了 `HhfpsAttributes` 的 Kotlin 重载歧义（`DeferredRegister.register` 的
> Supplier/Function 双 SAM，改为显式 `Supplier { ... }`）。
> 另：`runServer` 首次需要下载约 3791 个资产文件（慢），`./gradlew downloadAssets` 可预取。

`./gradlew build` 在 `:createMinecraftArtifacts` 阶段失败：

```
Could not GET 'https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.268/neoforge-21.1.268.pom'
  > Connect timed out / Connection reset
```

在该机器的直连网络下（无代理），`maven.neoforged.net`（CDN77）的 TLS 握手会被间歇性重置：
实测 `wget` 1/10、JVM HTTPS 5/10、普通 TCP 连接正常——属于链路/方污染级问题，不是工程错误。

## 影响

- P0 骨架**无法在本机完成编译验证**（`:createMinecraftArtifacts` 需要从 neoforged maven 拉取 userdev 制品）。
- `~/.gradle/caches/modules-2` 中没有 `net.neoforged:neoforge:21.1.x`，无法用离线方式顶替。
- 已写入的 `RankMath` / `MatchRules` / `MapPriorityResolver` 三个纯逻辑类同样待验证（铁律：不通过网络也能等）。

## 恢复方案（任选其一）

### 方案 1：开代理重跑（推荐）

恢复可用的代理/VPN 后：

```bash
cd /home/lee/项目/hhfps
# 让 Gradle 走系统代理（把端口换成你的 Clash/其他 mixed 端口，Clash Verge 默认 7897）
cat >> gradle.properties <<'EOF'
systemProp.http.proxyHost=127.0.0.1
systemProp.http.proxyPort=7897
systemProp.https.proxyHost=127.0.0.1
systemProp.https.proxyPort=7897
EOF
./gradlew build
```

成功后把这几行删掉（或换成 `--offline` 构建时保留缓存即可）。

### 方案 2：离线依赖包

在任意一台能联网的机器上执行同一工程的 `./gradlew build`，把 `~/.gradle/caches/modules-2` 与
`~/.gradle/caches/neoformruntime` 打包拷到本机同一路径，然后 `./gradlew build --offline`。

### 方案 3：自动重试循环（成功率低，不推荐）

网络偶发可用时，可用 `tools/retry-build.sh`（若已存在）循环重试；本例 15 次全部失败，不作为主路径。

## 建议的验证命令

```bash
cd /home/lee/项目/hhfps
./gradlew --console=plain build
# 期望输出 BUILD SUCCESSFUL，产物 build/libs/hhfps-0.1.0.jar
./gradlew runServer   # 期望日志出现 "HHFPS core bootstrapping" 与 "HHFPS ready"
```

## 遗留影响

- `docs/roadmap.md` 的 P1 起工作不阻塞（可以继续写代码/设计），但**每次阶段性提交前必须跑一次 build**。
- CI（P6）需要一台能访问 neoforged maven 的 runner；国内建议 runner 走代理。

## 更新（2026-12-04 22:47）：采用 :core 拆分后，逻辑层已可离线验证

为绕开 blocked 的 NeoForge 依赖下载，工程已拆成两个模块：

- `:core` — 纯 Kotlin 玩法数学（无 Minecraft 导入）：RankMath / GunCodec / MatchRules /
  MapPriorityResolver / RespawnScorer / RayMath。**可离线构建与测试**：
  ```bash
  ./gradlew :core:test    # 26/26 通过（已在本机验证）
  ```
- `:mod`（根工程）— NeoForge 模组本体。依赖 `:core`（jar 内合并类）。**仍受 neoforged maven 阻断**。

另外 `core/build.gradle.kts` 已优先使用阿里云 Maven 镜像（https://maven.aliyun.com/repository/central），
国内网络下 Central 依赖下载已恢复可用；仅 neoforged userdev 制品仍卡住。

### 恢复 mod 构建的条件（只需其一）

1. 任何能访问 `maven.neoforged.net` 的代理/VPN（开好后在 gradle.properties 配 `systemProp.https.proxyHost/Port`）；
2. 或从能联网的机器拷贝 `~/.gradle/caches/modules-2` 与 `~/.gradle/caches/neoformruntime` 后 `--offline` 构建；
3. 或把 `net.neoforged:neoforge:21.1.268` 及其 POM 手工放入本地 Maven 仓库并临时替换仓库地址。

P1 代码开发不受影响，但每次提交前应能跑通 `./gradlew build`（当前仅 `:core` 可验证）。

## 最终状态（2026-12-05 00:15）：P0 全部验证通过 ✅

- `./gradlew build` → **BUILD SUCCESSFUL**，产出 `build/libs/hhfps-0.1.0.jar`（含 :core 类）。
- `./gradlew :core:test` → **26/26 通过**。
- `./gradlew runServer`（dev）→ 服务器正常启动：
  - `HHFPS Core 0.1.0 (hhfps)` 与 `Kotlin For Forge 5.13.0` 加载成功；
  - 自定义日志 `HHFPS core bootstrapping (Kotlin runtime via kotlinforforge)`（@Mod 构造器执行）；
  - `Done (10.409s)!` + `HHFPS ready: server starting`（ServerStartingEvent 生效）。

### 开发环境备忘

- dev 运行需要 `kotlinforforge-5.13.0-all.jar` 在 `run/mods/`；已加入 Gradle 任务
  `syncDevMods`（自动把 `libs/*.jar` 复制到 `run/mods/`，`runServer/runClient` 会先执行）。
- 资产首次下载慢：`./gradlew downloadAssets`（或先用 `tools/prefetch-assets.py` 走 BMCLAPI 预取）。
- 国内网络：`:core` 与根工程 Central 依赖已配置阿里云镜像；`maven.neoforged.net` 需要网络可达。

## 2026-12-05 P1a 联调备注

- `HHFPS_SELFTEST=true ./gradlew runServer`：无头自检（自动开一局 12s 调试对局→结束→关服），
  已验证 `match started -> released -> stop` 全链路（`:match_1` 维度、demo 竞技场构建/清理、状态机）。
- 全量联调加载通过：TACZ 1.2.0-hotfix + lrtactical 0.4.4 + TaCZ Tweaks 3.0.0-alpha.12 + Caliber Ammo 0.5.1 + YACL 3.8.2。
- 日志中的 `Attempted to load class net/minecraft/client/Minecraft for invalid dist DEDICATED_SERVER`
  为 dev 环境第三方 addon 客户端 mixin 引用被 RuntimeDistCleaner 拦截，属无害警告（不影响专用服务器）。
- TaCZ Tweaks 的 1.21.1 仅 alpha 通道；mods.toml 中其依赖版本门限为 `[3.0.0-alpha,)`。
- `:core` 源码已并入 mod sourceSet（dev 类加载问题修复），`:core` 模块保留用于离线单测。

## 2026-12-05 客户端同步测试（PrismLauncher `hhfps` 实例）

环境：PrismLauncher 实例 `hhfps`（MC 1.21.1 + NeoForge 21.1.268，含完整 client modpack/Connector），
服务端为本地 dev `runServer`（25565，`online-mode=false`），客户端以离线账号自动进服。

**结果：双向自定义包同步通过**
- S2C：`client received loading_overlay show=true text=sync-test:Tester`（客户端日志）
- C2S：`server received sync ack from client: ack:sync-test:Tester`（服务端日志）

**测试中处理/发现的问题**
1. `tacz_caliber_ammo 0.5.1` 与 TACZ `1.2.0-hotfix` **不兼容**：mixin 注入目标
   `GunHudOverlay.handleInventoryAmmo` 不存在 → 客户端 `InvalidInjectionException`。
   已移出 `libs/incompatible/`（客户端/服务端同步禁用）。
2. 客户端 pack 中只适配旧 TACZ 的 addon 会冲突：`tacz_fpm_compat`、`tacz_x_guns_lights_addon`、
   `tacz_tactical_breaching`、`curios_for_ammo_box` 已移入实例 `mods-disabled/`（可还原）。
3. **Veinminer** 由 KotlinLangForge（`klf:1`）编译，服务端只有 KFF → 服务端加载崩溃；
   且其客户端进服时发送 `veinminer:join` 到无该模组的服务端会直接让客户端报错断开。
   已从客户端与服务端移出（暂存 `mods-disabled/`、`libs/disabled/`）。
4. 客户端有 Curios API（网络通道 17 个），服务端补装 `curios-neoforge-9.6.1` 后通道校验通过。
5. `mods.toml` 中 Xaero World Map 版本门限修正：1.21.1 的 worldmap 是 1.x（如 1.47.0），
   之前误写 `[25.0.0,)` 会让客户端拒绝加载。
6. 复测方法：`HHFPS_SELFTEST` 不启用，服务端 `runServer` 常驻；客户端
   `prismlauncher -l <instance-id> -s localhost:25565 -o <name>` 自动进服；
   服务端日志 grep `sync probe sent|sync ack` 即可验证双向同步。

## 2026-12-05 P1b-1：客户端匹配菜单（已与真实客户端验证）

- 客户端：M 键 / `/hhfps menu` 打开 `MatchMenuScreen`（选图循环、加入/离开队列、状态行）；
  `QueueStatusPayload` S2C 同步队列人数/地图列表/自身状态；`LoadingOverlayLayer` 全屏黑屏过场。
- 服务端：`QueueActionPayload`（join/leave/status）→ `MatchManager.onQueueAction`；队列变化广播状态；
  `/hhfps menu` 命令；dev 菜单探针 `HHFPS_MENUPROBE=true`（玩家登录 3 秒后自动打开菜单）。
- 验证：PrismLauncher 客户端进服后日志 `opening match menu (maps=1 queue=0)`，
  服务端 `menu probe sent to Tester`；客户端稳定运行无崩溃。
- 注：Wayland 下 `ffmpeg x11grab` 无法抓取游戏窗口（黑图），截图验证受限，靠日志验证。

## 2026-12-05 P1b-1.5：CS 风格主界面 + 对局大厅（真实客户端验证）

- 主界面：`HhfpsMainMenuScreen` 通过 `ScreenEvent.Opening` 替换 `TitleScreen`
  （暗色渐变、橙色强调、边框、人物立绘面板、模式/地图配置、服务器地址、开始匹配）。
- 大厅：连接后服务端自动发 `QueueStatusPayload(open=true)` → `MatchMenuScreen` 弹出；
  `MatchStatePayload(1)` 时自动关闭；对局结束后 `releaseMatch` 重发 `open=true` 回到大厅。
- 全流程实测（单客户端）：主菜单点「开始匹配」→ 直连 localhost → 大厅弹出（maps=1 queue=0）
  → 入队 → 服务端日志 `match started: map=hhfps:selftest_arena dim=hhfps:match_1 players=1`。
- **ModernUI 模糊问题**：ModernUI 的 `MixinScreen` 在 `Screen.renderBackground` 中绘制高斯模糊背景，
  覆盖我们的自定义 UI。已在两个界面重写 `renderBackground` 为空规避（自绘背景）。
  若用户仍想保留 ModernUI 对其它原版界面的模糊，此改动不影响其它界面。
- 注意：`-s localhost:25565` 是自动化测试用的自动进服参数；正常流程走主界面「开始匹配」。
- 截图验证受 Wayland 限制（ffmpeg x11grab 抓不到游戏窗口），视觉验收以人工为准。

## 2026-12-05 P1b：进服前匹配（pre-connection matchmaking）实测

服务端 HTTP 匹配服务（默认 `http://127.0.0.1:8081`）：
- `POST /hhfps/queue` `{"name","preferredMap"}`、`GET /hhfps/status?name=`、`POST /hhfps/queue/leave`
- 队列达到 `match.min_players` → 服务端预分配（选图 + 维度槽位）→ 玩家状态 ASSIGNED
- 客户端主菜单 `开始匹配` → HTTP 入队 → 每 20 tick 轮询 → ASSIGNED 后自动连接服务器
- 登录消费分配：`pending match started` 直接进对局（无需先进大厅）

实测日志（单客户端）：
```
17:24:08 matchmaker queue join: tester
17:24:09 match assigned: players=tester map=hhfps:selftest_arena dim=hhfps:match_1
17:27:34 Tester logged in
17:27:35 pending match started: map=hhfps:selftest_arena dim=hhfps:match_1 player=Tester
```
配置项：`matchmaker.enabled/host/port`、`matchmaker.assignment_timeout_ticks`（默认 6000=5 分钟，
慢客户端启动较久也不会丢分配）；客户端 `matchmaker.url`（默认 `http://localhost:8081`）。

## 2026-12-05 P1b：主流 FPS 风格主界面（COD/CS2 式）与纹理路径坑

- 主界面：`HhfpsMainMenuScreen` 重做为 COD/CS2 风格布局：
  顶部栏（Logo/版本）、左侧导航页签（匹配/装备/排行/设置/退出）、中央匹配卡片与
  主按钮（排队时脉冲光效）、右侧 OPERATOR 干员展示（人物立绘+枪械剪影+属性条+呼吸浮动）、
  底部状态栏（队列 pill / 提示 / 匹配服务地址）。
- 大厅面板 `MatchMenuScreen` 同步重做（同一风格）。
- 战术背景：`assets/hhfps/textures/gui/menu_bg.png`（`tools/gen-ui-bg.py` 生成，1920x1080）；
  资源缺失时自动使用程序化兜底背景（渐变+地平线光+透视横线+斜纹）。
- **坑：1.21.1 中 `GuiGraphics.blit(ResourceLocation, ...)` 传的是完整资源路径**
  （`hhfps:textures/gui/menu_bg.png`，含 `textures/` 与 `.png`），不是命名空间+短路径；
  传短路径会 `Failed to load texture: hhfps:gui/menu_bg`（注意 ResourceManager 查得到但
  TextureManager 加载失败，容易误判）。
- 退出/设置等通过导航页签；ESC 不再关闭主界面（`onClose` 置空）。

## 2026-12-05 P1b：3D 干员 / 地图池排序 / 响应式布局

- 干员改为**真 3D 玩家模型**：不再依赖 EntityRenderDispatcher（标题无世界会失败），
  改为烘焙 `PlayerModel`（`ModelLayers.PLAYER`）+ `renderToBuffer` + 皮肤贴图，
  标题界面与游戏内大厅都用同一套 3D 渲染；日志 `operator 3D model active (PlayerModel)`。
- 地图改为**按优先级排名的地图池展示**（不提供玩家选图）：匹配服务 status 返回 `maps`
  （优先级顺序），主菜单/大厅列表展示；排队不再携带 preferredMap。
- 主菜单改为响应式布局：默认窗口 854x480 下卡片纵向堆叠、干员栏精简（760px+ 显示），
  避免重叠；底部状态栏上移，地址输入框不再压住底栏。
- 「开始匹配」在服务端未启动时会立即显示 `匹配服务不可用（服务器未启动或端口不通）`；
  服务器运行下 HTTP 排队可用。
- 关键 API 备忘：`GuiGraphics.blit` 需完整资源路径（textures/... .png）；
  `Screen.renderBackground` 在无世界时会画模糊全景（必须 override 置空）。

## 2026-12-05 3D 干员渲染三连坑（尺寸/朝向/长宽比）

- **坑 1：模型坐标是 block 单位（模型像素 ÷ 16），不是像素。**
  `ModelPart.Cube` 顶点在 `compile` 时统一 `/16`，所以玩家模型实际高度是
  `32 / 16 = 2.0` 个 block 单位。GUI 里 `pose.scale(heightPx / 2f, ...)` 才是“撑满 heightPx”，
  按 `heightPx / 32` 缩放会小 16 倍（症状：人物小到看不见）。
- **坑 2：实体模型是 y 向下（头 y=-8 … 脚 y=+24 模型像素），GUI 也是 y 向下 → 不要再翻 Y。**
  `LivingEntityRenderer` 里的 `scale(-1,-1,1)` 是为世界坐标（y 向上）准备的；
  直接 `renderToBuffer` 到 GUI 时加 `-Y` 会上下颠倒（症状：模型颠倒）。
- **坑 3：`EntityModel.young` 默认 `true`，`HumanoidModel.renderToBuffer` 会按婴儿模型
  `scale(0.5) + translate(0,1.5,0)`。** 自建模型必须 `model.young = false`，
  否则模型只有一半大且整体偏移（症状：模型偏小、头部比例怪、压住名字/状态栏）。
- 正确写法（GUI 内烘焙玩家模型）：
  `s = heightPx / 2f`；`pose.translate(cx, feetY - 1.5f * s, 0)`；`pose.scale(s, s, s)`；
  可再加 `Axis.YP.rotationDegrees(180 + yaw)` 让角色面向镜头。
- 调试手段（避免盲调）：`HHFPS_CAPTURE=1` 在菜单稳定后自动存截图
  （`screenshots/hhfps-menu-capture`），`HHFPS_DEBUG_OVERLAY=1` 画出“期望模型包围盒”
  绿框 + 参考方块，用像素对比确认尺寸/位置偏差。
- 主菜单在地图池为空时**空闲也要轮询** matchmaker status（status 同时携带地图池），
  否则永远显示“连接匹配服务后加载…”。

## 2026-12-05 主菜单/大厅收尾（HUD + 退出回主界面）

- 只替换 `TitleScreen` 不够：vanilla 从服务器退出走 `DisconnectedScreen`，
  其“返回”按钮会切到 `JoinMultiplayerScreen`（多人游戏列表）。现在 `ScreenEvent.Opening`
  把 `TitleScreen` / `JoinMultiplayerScreen` / `DisconnectedScreen` 都换成 `HhfpsMainMenuScreen`，
  并在主菜单状态行显示 `已离开对局服务器` 提示（开始匹配时清除）。
- 对局 HUD 的 RNG 细节：`LayeredDraw.Layer` 里要自己判断 `mc.options.hideGui`（F1）。
- 客户端断线/重连时必须清 HUD：`ClientPlayerNetworkEvent.LoggingOut/LoggingIn`
  以及 `MatchStatePayload != 1` 都会调 `ClientState.clearMatchState()`。
- **dev 调试开关（env，仅本地验证用）**：
  - `HHFPS_CAPTURE=1`：主菜单/对局/断线后各自动截一张图（`screenshots/hhfps-*-capture`）；
  - `HHFPS_DEBUG_OVERLAY=1`：主菜单画“期望模型包围盒”绿框 + 红色参考方块；
  - `HHFPS_AUTOMATCH=1`：进主菜单 3s 自动入队（配合匹配服务可无人值守跑完 入队→连接→开局）；
  - `HHFPS_FAKE_FEED=1`（服务端）：对局中每 5s 发一条假击杀信息，用于验证 kill feed 管线。

## 2026-12-05 配装 + 组队落地要点

- **TaCZ 只能用 compileOnly**：`libs/tacz-*.jar` 以 `compileOnly` 参与编译，运行期靠玩家安装；
  TACZ 类型全部隔离在 `TaczImpl`（`ModList.isLoaded("tacz")` 为 false 时绝不加载该类），
  否则没装 TACZ 的服务器会 `NoClassDefFoundError`。
- 枪/配件 id 必须走 `TimelessAPI.getCommonGunIndex / getCommonAttachmentIndex` 校验（实测默认包 70 把枪），
  未知 id 用 `LoadoutService.sanitize()` 丢弃并回报玩家，不要直接 `GunItemBuilder.build()`。
- 发枪时机：`MatchInstance.teleportToTeamSpawn()` 里 `inventory.clearContent()` 之后立刻 `giveLoadout()`；
  中途改配装要在 `handleSetCode` 里检测 `MatchManager.instanceOf(player) != null` 再补发。
- 组队是**连接前**的概念，所以放在匹配服务（HTTP）里，而不是游戏内：一个 `party` 里的成员
  只要有人在队列就整队入队；`PendingAssignment.teamsByName` 保证同队。
- 无人值守验证（curl 即可，不需要第二个客户端）：
  `curl "http://127.0.0.1:8081/hhfps/party?action=create&name=alice"` → 拿 code →
  `.../party?action=join&name=bob&code=CODE` → `POST .../hhfps/queue {"name":"alice"}` →
  `GET .../hhfps/status?name=bob` 应变成 ASSIGNED 且与 alice 同一 map。

## 2026-12-05 虚拟子弹 + 改枪按钮点击

- **TaCZ 的“虚拟子弹”就是 DummyAmmo**：`GunItemDataAccessor.useDummyAmmo(stack)` 的实现是
  “CustomData 里存在 `DummyAmmo` 这个 int 标签”，命中时 `LivingEntityShoot` 换弹从
  `findAndExtractDummyAmmo` 取弹而不是背包弹药。用 `IGun.setMaxDummyAmmoAmount/setDummyAmmoAmount`
  写入即可；不需要发实体弹药物品，也不需要改枪包 json。
- 每发都掉备弹，所以要**定期补满**（对局/靶场每秒一次），否则打着打着就空仓。
- UI 坑：槽位卡片是整块可点区域，「改枪」按钮落在卡片内部，
  `mouseClicked` 必须先判按钮矩形再判整卡，否则点击永远被槽位选中吞掉（症状：点改枪没反应）。

## 2026-12-05 「改不动 / 所有槽位一样」的真凶

- 症状：改完配装没反应、四个槽显示同一套、对局/靶场里枪没变。
- 真因：早期版本写的 `config/hhfps/pending_loadout.txt` **每次登录都被 `syncPendingLoadout` 推回服务器**，
  把玩家最新的配装覆盖回旧值；同时服务端回推的 canonical code 又让界面把本地编辑重置，
  表现就是“怎么改都回去了”。
- 修法：推送成功后立刻 `PendingLoadout.clear()`；登录时先消费文件再决定是否推送（比较后不一致才推）。
- 第二处：`mouseClicked` 里槽位卡片是整块命中区，把里面的「改枪」按钮吞掉了 → 按钮矩形必须先判。
- 槽位语义（用户口径）：主武器=长枪、副武器=手枪/近战、战术装备=重武器/投掷物、特殊装备=11 件池。
- 外骨骼电量上限现在读 ParCool 的 `parcool:max_stamina` 属性（"电量 = 5×体力上限"），
  ParCool 未安装时回落到内置 500；狂暴针剂通过 `parcool:stamina_recovery` 的临时修饰符
  实现 "+50% 体力恢复"。两个数值都走 `common/parkour/ParkourBridge`（只按注册名 + 反射取，
  不做编译期依赖），缺 ParCool 时全部静默降级。
- 靶场跑酷排障：ParCool 的动作门槛是 `Action.isReadyToStart()` = `isPossible()`
  （非旁观、体力未耗尽、不在流体、非滑翔、落地条件）→ `ParCoolActionEvent.TryToStart` →
  `canStart()`。配置侧 25 个动作已全部 `available=true, need_learning=false`、技能树关闭，
  所以"靶场跑酷被禁用"只可能出在体力耗尽或客户端状态；`range: parkour probe` 现在会打印
  `staminaMax/stamina/exhausted`，进靶场复现一次即可定位。
- 狂暴针剂的换弹加速是"改起表时间"而不是改枪械数据：`GunReloadSpeedMixin` 扣掉
  `reloadTimestamp`，所以客户端换弹动画会比服务端计时略快（视觉提前完成），这是刻意的取舍——
  不碰枪械 JSON 就不会污染改枪码与配装快照。
  用 TaCZ gun index 的 `type` 字段（rifle/smg/dmr/sniper/shotgun/mg、pistol、rpg…）在
  `core/GunSlots.kt` 里统一过滤，服务端再按同一规则校验（`sanitize`）。

## 2026-12-12 局内的待推送配装必须丢弃而不是排队

- 现象：进对局后服务端日志出现 `loadout change rejected during live match: Tester`，
  客户端 `LoadoutController` 的 120ms 去抖队列仍拿着一条编辑，对局结束后会推上去，
  把局内发下来的枪写回存档（又一次"配装回退"）。
- 修法：`LoadoutController.tick()` 在 `ClientState.inMatch` 时直接清 `dirtyAt` 与 `PendingLoadout`；
  `flush()` 再加一道兜底，局内不发包也不写待推送文件。局内 `LoadoutService` 依旧拒绝改配装。

## 2026-12-12 部署 jar 时不要覆盖运行中的服务端

- 现象：服务端日志刷 `matchmaker queue handler error: com/hhfps/common/match/MatchmakerService$QueueEntry`，
  客户端排队后拿不到分配结果，表现是"无法进入服务器"。
- 真因：**在 `runServer` 运行期间把新 jar `cp` 进 `run/mods/`**。JVM 持有的 `JarFile` 句柄指向被替换的文件，
  偏移失效，尚未加载的类会随机 `NoClassDefFoundError`（消息恰好是类名）。
- 正确做法：先停服务端（`python3 /tmp/stopdev.py "$(printf 'runS%s' 'erver')"`），再部署 jar，再启动。
  客户端侧的 `PrismLauncher/.../mods/` 只能在客户端进程退出后替换。

## 2026-12-05 绿葡萄（lrtactical）物品结构

- 投掷物**不是**独立物品：注册的是 `lrtactical:throwable`，具体型号放在
  `minecraft:custom_data` 的 `ThrowableId` 里（`lrtactical:m67` 等）；近战同理：
  `lrtactical:melee` + `MeleeWeaponId`。直接 `BuiltInRegistries.ITEM.containsKey("lrtactical:m67")`
  会是 **false**，必须按“基础物品 + 变体 id”构造（照抄它 `data/lrtactical/recipe/*` 的 result 写法）。
- 可用型号来自附属包索引：`data/lrtactical/index/throwable/*.json`（m67/rgn/smoke_grenade/
  flash_grenade/molotov/c4）与 `index/melee/*.json`（karambit/dagger/baseball_bat）；另有
  consumable（药品/血包）未接入配装，留给后续。
- 显示名直接 `ItemStack.getHoverName()` 就能拿到中文（lang 已本地化），不需要自己维护名字表。

## 2026-12-05 槽位列表改由服务端下发（修“没有手枪/重武器”与物品键名）

- 现象：副武器槽没有手枪、战术槽没有 RPG，列表里还显示 `item.lrtactical.m67` 这种键名。
- 真因一：客户端按 `TaczBridge.gunType()` 自己分类，客户端 TACZ 索引时机不稳时类型取到 null，
  pistol/rpg 就被判成“未知类型”从副武器/战术槽剔除。
- 真因二：显示名用了 `ItemStack.getHoverName()`，对 TACZ 枪拿到的是通用物品名，
  对绿葡萄变体在缺少客户端索引时直接回退成翻译键。
- 修法：**服务端构建分类目录并下发** `GunCatalogPayload`（每行 `slot|itemId|display`，
  TACZ 枪的 display 是 `K:<langKey>`，绿葡萄与特殊装备是现成中文名），客户端只渲染、不再猜类别；
  目录同时写 `config/hhfps/catalog_cache.txt`，离线也能用。
- 实测（服务端启动日志）：`loadout catalog: primary=53 secondary=18 tactical=8 special=11 total=90`
  （18 = 15 手枪 + 3 近战；8 = 2 重武器 + 6 投掷物）。
- 附带发现：**PrismLauncher 每次启动都要联网解析组件元数据**，网络抖动时它直接不启动游戏
  （`Component list update/resolve task failed`），与本 mod 无关；直接 `java ... EntryPoint` 绕过也不行
  （NewLaunch 引导需要启动器上下文，会 `Launch aborted by the launcher`）。

## 2026-12-06 改装 / 快捷栏 / 离线数据

- **改枪交给 TaCZ 自己**：`com.tacz.guns.client.gui.GunRefitScreen` 有无参构造，客户端 `setScreen(new GunRefitScreen())`
  就是原版改枪界面（读取手持枪械）。我们的配装台只做入口 + 只读摘要；改完由服务端
  `LoadoutService.syncFromInventory()` 每 2 秒把背包里的枪（gunId + 已装配件）回收成配装，
  所以 TaCZ UI 的改动会自动持久化。LIVE 对局中禁止改枪（拒绝 payload + 停止回收）。
- **客户端拿不到 TaCZ 枪索引**：`TimelessAPI.getCommonGunIndex` 的数据是服务端在加入时同步的，
  主菜单（未进服）里客户端查询为空 —— 所以分槽目录/配件表必须来自服务端或**打包快照**：
  `tools/gen-default-catalog.py` 从枪包生成 `assets/hhfps/default_catalog.txt` 与
  `default_attachments.txt`（2876 条枪-配件对，展开 `#tag` 后才完整）。
- **FPS 快捷栏**：`WeaponBarLayer` 在右下角竖排 4 槽（主/副/战术/特殊），
  通过 `RenderGuiLayerEvent.Pre` 取消 `minecraft:hotbar` 层来替换原版快捷栏（仅对局/靶场生效）。

## 主界面 = 本地大厅世界（2026-12）

- 主菜单现在运行在本地单人世界 `hhfps_lobby` 里（每次进主菜单删掉重建，场景绝对干净）：
  `LevelSettings("HHFPS LOBBY", CREATIVE, PEACEFUL, allowCommands)` + 固定种子 20260101。
- `LobbyService` 在登录时把关：`doMobSpawning=false`、`doDaylightCycle=false`、`RANDOMTICKING=0`、
  无天气、难度和平、玩家 `invulnerable`（每秒复查一次），并且大厅/靶场维度禁止破坏与放置方块。
- 场景由 `LobbyArena` 生成一次（黑色石甲板、橙色跑道线、石英塔、吊灯、看台栏杆），
  玩家站在看台中央，菜单打开时自动切第三人称，退出菜单/进靶场时恢复玩家自己的视角。
- 靶场（`RangeArena`）支持 `originX` 偏移：在本地大厅世界里建在 X=512，`/hhfps range` 只是同维度传送；
  专用维度 `hhfps:range` 仍然保留（服务器侧靶场用）。
- 大厅世界建不出来的兜底：`LobbyWorld` 有 watchdog（约 30 秒无进展就放弃并回到 2D 主菜单），
  `HHFPS_LOBBY=0` 可直接关闭整套 3D 背景。
- 改枪只剩一条路径：TaCZ 的 `GunRefitScreen`。候选配件通过 `LocalPlayer#getInventory` mixin 注入
  （`RefitSession` 的候选背包），改完点击会重新打开改枪台以刷新 UI；退出时回到配装台而不是主菜单。

## ParCool 的「翻滚/滑铲距离 +100%」只做到一半（2026-12）

- ParCool 暴露的属性只有 `max_stamina`、`stamina_recovery`、`breakfall_damage_reduction`、`fast_run_speed`、
  `fast_swim_speed`、`slide_down_deceleration`、`horizontal_wall_run_duration`、`charge_jump_power_scale`，
  没有「翻滚距离」也没有「滑铲距离」。
- 滑铲这一半用 `slide_down_deceleration` 做：`EquipmentRules.EXO_SLIDE_DECELERATION_MULTIPLIER = -0.5`
  （`ADD_MULTIPLIED_TOTAL`），减速减半 ≈ 滑得更远，挂在 `hhfps:exo_slide_distance` 上，脱装备即时移除。
- 翻滚距离只能改动作本身（`Dodge`/`Roll` 的 `deltaMovement` 缩放），没有公开 API，需要 mixin 进 ParCool 内部；
  风险高于收益，暂缓并在此登记。
- 超感耳机「同步小地图」按 `docs/decisions.md` 2.5.4 由我方 HUD 雷达承担（Xaero 无稳定标记 API），
  不作为缺口。

## ParCool 闪避（dodge）没有位移：取证开关

ParCool 4.0.2 的翻滚位移来自 `EntityUtil.getHorizontalMaximumSpeed`，由 `Dodge.onStartInLocalClient`
算出的速度向量驱动，客户端每 tick 由 ParCool 自己的 `BehaviorEnforcer` 覆写 `travel`。本 mod 不碰
`Dodge`，也没有任何 `setDeltaMovement` 会作用在地面翻滚上，所以「翻滚原地不动」只能靠实测定位。

用 `HHFPS_DODGE_PROBE=1` 启动客户端，按下 ParCool 的滚动键（默认 `X`，`options.txt` 里
`key_key.parcool.dodge`）后，日志会连续 20 tick 打印：

```
dodge probe: dodge key pressed, pos=(...) delta=(...) onGround=...
dodge probe[20]: pos=(...) delta=(...) horizSpeed=... onGround=... sprinting=...
```

判读方式：

- 只有 `dodge key pressed` 而没有后续行 → 按键没被 ParCool 收到（键位冲突/界面吞键）。
- `delta` 起手就是 0 → ParCool 的速度没写进去（`getHorizontalMaximumSpeed` 为 0，通常是脚下方块摩擦
  异常或移速属性被截断）。
- 第 1 tick 有大速度、第 2 tick 归零 → 别的 mod 在同一 tick 覆写了 `travel`（模块间冲突）。


## 翻滚（ParCool dodge）距离为什么是「两格多一点」

实测 + 反编译结论（2026-12-13）：

- ParCool 起手时把速度钉成 `水平朝向 × EntityUtil.getHorizontalMaximumSpeed(player)`，并用
  `BehaviorEnforcer` 的 marker 在整个动作期间强制这个 `deltaMovement`，所以整段翻滚每 tick 位移恒定。
- 公式：`accel = getSpeed() × 0.216 / friction³`，`maxSpeed = accel / (1 − 0.91 × friction)`；
  地面 `friction = 0.6` 时化简为 `maxSpeed ≈ 2.2 × getSpeed()`，再乘地面摩擦 0.546 才是每 tick 实际位移。
- 12 tick 的默认动作时长 ⇒ `2.2 × 移速属性 × 0.546 × 12 ≈ 2.25 格`（移速 0.1）。**这不是 bug**。
- ParCool 没有距离配置项（`parcool-server.toml` 的 `[action.parcool.dodge]` 只有 available/cost/learn_cost，
  `parcool-client.toml` 只有 `input = PRESS_KEY`），想调距离只能改 `MOVEMENT_SPEED` 属性。
- 我们的速度增益（外骨骼 +100%、狂暴针剂 +150%）正是加在 `Attributes.MOVEMENT_SPEED` 上
  （`src/main/kotlin/com/hhfps/common/equipment/SpecialEquipmentService.kt`），因此**翻滚距离会随之翻倍**：
  穿外骨骼 ≈ 4.5 格。
- TaCZ 的 `WeightSpeedMultiplier`（`config/tacz-server.toml`，默认 `0.015`＝每公斤扣 1.5%）会压低这个属性，
  持重枪时翻滚随之变短；该文件在 `run/` 下、被 `.gitignore` 的第 3 行忽略，改动只存在于本机。
- 站定按翻滚键不会有任何动作：`Dodge.canStart()` 读 `LogicalMovement` 四方向，方向量全 0 直接 `return false`。
