# HHFPS 实施路线图（v0.1）

> 原则：**每个阶段产出可运行、可验收的增量**；跨模块依赖先进接口后实现。每阶段结束做"验收清单"再进下一阶段。

## P0 工程骨架（进行中）

交付：
- Gradle Kotlin DSL 工程：`settings.gradle.kts` / `build.gradle.kts` / wrapper；
- Kotlin 入口 `HhfpsMod`、`HhfpsConfig`、`HhfpsAttributes`（exo_battery / mag_deflect）、`HhfpsPackets`（2 个示例包）；
- `neoforge.mods.toml`、`pack.mcmeta`、`hhfps.mixins.json`、中英 lang。

验收：
- `./gradlew build` 成功；`runServer` 能启动到 "Done" 且日志出现 `HHFPS ready`；
- KFF 装入 `libs/` 后 `runClient` 可进主菜单（P0 收尾时补）。

## P1 匹配 + 对局主循环（最大风险区，优先）

### P1a 核心（无 GUI）——✅ 已完成（2026-12-05）
- ✅ datapack 注册 8 个空维度 `hhfps:match_1..8`（void superflat、固定白天）；
- ✅ `MapCatalog` 扫描 `config/hhfps/maps/*.json`（含 `pieces` 元数据）；
- ✅ 结构模板加载：datapack `structure/` 或 `config/hhfps/nbt/<path>.nbt`（`StructureSupport`，原版 `readStructure`）；
- ✅ 多 piece 放置 + Rotation/Mirror（`MatchWorldPlacer`）+ 重放复位 + 非玩家实体清理；
- ✅ `MatchInstance` 状态机 + `MatchManager`（tick 驱动）+ 边界回传 + 破坏/爆炸保护；
- ✅ 命令队列 `/hhfps queue join|leave|status|reload|debug start|debug startmap|debug genmap|end`；
- ✅ 无头自检（`HHFPS_SELFTEST=true`，可选 `HHFPS_SELFTEST_MAP=hhfps:xxx` 先自动生成结构地图再对局）；
- ⏳ 拼图方块**连接校验**（jigsawLink）与房间自动拼接：metadata 已支持，校验逻辑留到 P1b/P2。

验收：命令可开一场 5v5v5，结构正确落位，出界被传回，对局结束整图复位重启无残留。

### P1b GUI/组队/bot（进行中：P1b-1 已完成 2026-12-05）
- ✅ **CS2 风格主界面替换 TitleScreen**（`HhfpsMainMenuScreen`：暗色渐变+橙色强调+人物立绘+匹配配置+开始匹配直连）
- ✅ 对局大厅面板 `MatchMenuScreen`（连接后自动弹出实时队列；开打自动关闭、结束自动重开；M 键可手动开关）
- ✅ 队列同步 `QueueStatusPayload`/`QueueActionPayload`；加载黑屏 `LoadingOverlayLayer`
- ✅ **主菜单→连接→大厅→入队→对局开始** 全流程真实客户端验证（players=1 实际开局）
- ✅ ModernUI 背景模糊规避（自定义界面重写 `renderBackground` 为空）
- ✅ **进服前匹配（pre-connection matchmaking）**：服务端内置 HTTP 匹配服务（默认 `127.0.0.1:8081`），客户端主菜单入队/轮询，匹配成功（ASSIGNED）后才连接游戏服务器，登录时消费分配直接进入对局；端到端实测通过
- ✅ **对局内 HUD**：`MatchHudPayload`（服务端权威，~1/s + 每次比分变化）→ 顶部记分板
  （N 队色条 + 大比分 + 倒计时 + 目标分，己方队伍橙色高亮）＋右上击杀信息（`KillFeedPayload`，
  6s 淡出）＋左下个人 K/D/在场人数；对局结束/断线自动收起（`MatchHudPayload.idle()`）。
- ✅ **组队 PartyService**（服务端内置，跑在匹配服务里）：`/hhfps/party?action=create|join|leave|status`，
  4 位邀请码；队长入队自动把全队带进队列、**整队分配到同一地图/维度且同一队伍**
  （`PendingAssignment.teamsByName`）；status 顺带返回 `partyCode/partySize/partyMembers`。
  主菜单「创建队伍 / 加入队伍(剪贴板邀请码) / 复制邀请码 / 离开队伍」。实测 alice+bob 一队 → 同一 match_1。
- ✅ `MatchAssignedPayload`：开局横幅（地图名 + 模式 + 队伍 x 人数 + 你的队伍），5s 淡出。
- ✅ **快捷邀请在线玩家**：匹配服务记录 presence（**主菜单轮询 status 即算在线**，20s 无请求判离线），
  `status` 返回 `online`（`name|state`：in_game/queued/party/assigned/menu）与 `invites`（`from|code`）；
  主菜单「在线 ONLINE」列表点人名一键邀请（没队伍时自动建队），被邀请者主菜单顶部出现
  `X 邀请你加入队伍 CODE` + 接受/拒绝。实测：alice 建队 7QEG → 邀请 bob → bob 看到邀请并接受 → 同队。
- ⏳ bot 填充（`BotManager`：假玩家实体 + 简化 AI）、中途加入/观战/掉线宽限；
- `BotManager`：`Bot` 实体（玩家模型渲染 + 简单游走/瞄准/开火 AI，使用与真人同源的枪械逻辑）；
- 中途加入/观战/掉线 2 分钟宽限。

验收：端到端跑通"开服 → 入队 → 进图 → 打完 → 结算 → 回大厅"。

## P2 装备/配枪（TACZ）——✅ 核心已完成（2026-12-05）

- ✅ `Loadout` 4 槽模型 + `LoadoutCodec`（`HHL1.` 多槽码，CRC32，纯 Kotlin，9 个单测）：
  主/副/战术=枪械+配件，特殊=装备 id；`core/src/main/kotlin/com/hhfps/core/Loadout.kt`。
- ✅ `TaczBridge`/`TaczImpl`：`GunItemBuilder` 重建枪 + 配件、`AmmoItemBuilder` 发弹、
  `TimelessAPI.getCommonGunIndex/AllCommonGunIndex` 做**白名单校验**与枪列表（实测 70 把）；
  TACZ 未安装时全部安全降级（`compileOnly` 依赖 + 类隔离）。
- ✅ 服务端权威 `LoadoutService`：`sanitize()` 丢弃未知枪/无效配件并回报、持久化到玩家
  `persistentData`（重启保留）、**对局开始按配装发枪发弹**（实测 8 件：hk416d/ak47/uzi＋弹匣×3），
  对局中途改配装立即补发、登录自动 sync。
- ✅ `SetLoadoutPayload` / `LoadoutSyncPayload`（含枪列表快照）+ 客户端 `ClientState` 缓存。
- ✅ **配装台（`LoadoutScreen`，独立全屏）**：左=4 槽位、中=按槽位过滤的枪械列表（主/长枪、
  副/手枪近战、战术/重武器投掷物、特殊/11 件池）、右=改枪（配件即时生效）。
  **点枪即装备、点配件即生效，没有保存按钮**；`LoadoutController` 客户端去抖 350ms 自动推送服务端，
  离线写 `pending_loadout.txt`，登录后一次性推送并删除（避免旧文件反复覆盖服务器存档）。
  槽位语义与过滤规则在 `core/GunSlots.kt`（含单测），服务端 `sanitize()` 按同一规则丢弃错槽武器。
- ✅ 预设（`config/hhfps/loadouts.json`）、复制改枪码、粘贴导入、清空当前槽。
- ✅ **改枪（配件编辑）**：配装页每把枪的「改枪」按钮 → 6 类配件（瞄准镜/枪口/枪托/握把/激光/扩容弹匣）
  用 `-` / `+` 循环切换（循环到“无”即卸下）；可选列表由服务端用
  `TimelessAPI.getAllCommonAttachmentIndex()` + `IGun.allowAttachment()` **按枪过滤**后下发
  （`GunAttachQueryPayload` → `GunAttachmentsPayload`），保存时服务端再做一次
  `attachmentAllowed()` 校验，非法配件直接丢弃。
- ✅ **虚拟子弹（COD 式备弹）**：配装发枪时给枪写入 TaCZ `DummyAmmo`（`IGun.setMaxDummyAmmoAmount/
  setDummyAmmoAmount`），换弹消耗**枪自带的虚拟备弹池**而不是背包里的实体弹药；
  对局内与靶场每秒自动补满（`LoadoutService.topUpVirtualAmmo`）。配置开关
  `loadout.virtual_ammo`（默认 true）+ `loadout.virtual_ammo_amount`（默认 999），关掉则回退发实体弹匣。
  实测日志：`gave loadout to Tester: 1 gun(s) with virtual ammo`。
- ✅ **本地靶场**：主菜单「本地靶场 · PRACTICE RANGE」按钮（或 `/hhfps range`）→ 固定维度
  `hhfps:range` 一次性建成靶场（石制甲板、3 条 12/24/36 格靶道、靶块+白色混凝土+萤石照明、
  弹药桶装饰）；进入后按配装发枪、**每 2 秒自动补弹药/回血**、掉下去自动拉回射击线，
  `/hhfps range leave` 回大厅。靶场不参与任何对局状态。
- ✅ **绿葡萄（lrtactical）接入槽位**：副武器槽追加近战（爪刀/匕首/棒球棍），战术装备槽追加
  投掷物（M67 / RGN / 烟雾弹 / 闪光弹 / 燃烧瓶 / C4，×4 发放）；TACZ 重武器（RPG7、M320）同槽。
  道具构造方式与它自己的铁匠台配方一致：`lrtactical:throwable` + `custom_data{ThrowableId}`、
  `lrtactical:melee` + `custom_data{MeleeWeaponId}`（`LoadoutItems.buildGreenGrape`）。
  槽位规则集中在 `core/GunSlots.kt`（`acceptsItem` 同时覆盖 TaCZ 与绿葡萄），服务端 sanitize 同规则；
  实测进靶场拿到 3 件：`hk416d` + `lrtactical:karambit` + `lrtactical:m67`。
- ✅ **服务端下发分类目录**：`GunCatalogPayload`（`slot|itemId|display`，TACZ 用 `K:<langKey>`，
  绿葡萄/特殊装备用中文名），客户端不再自行判断槽位类别，并缓存到 `catalog_cache.txt` 供离线使用。
  副武器 18 项（15 手枪 + 3 近战）、战术 8 项（2 重武器 + 6 投掷物）、主武器 53、特殊 11。
- ⏳ 改枪台可视化 GUI（拖拽配件到枪上）、枪械等级与解锁、`ChangeGunPropertyEvent` 钩子。

验收：✅ 改枪码生成→服务端校验→保存→进对局拿到同一套枪（已实测）。

## P3 重生 + 雷达/共享标记（✅ 核心完成 2026-12-05）

- ✅ `SmartRespawner`：候选点采样（夹取到地图边界）+ 地面扫描 + 敌人 LOS 硬过滤 + 评分选点；
  日志 `smart respawn <name>: pos=(...) fallback=false candidates=N safe=M`（实测进靶场重生正常）。
- ✅ `RadarService`（服务端权威可见性）：每秒为每个观察者计算 `自己视野+LOS` / `队友视野共享` /
  `枪声记忆（TACZ 子弹生成即记录，4 秒）`，只把允许显示的敌人下发给该玩家
  （`RadarPayload`，`x|y|z|kind`）；客户端 `MatchHudLayer` 画雷达方块（朝向旋转、红点=看见、黄点=听见）。
  纯规则在 `core/RadarRules.kt`（FOV 半角 90°、96 格上限、队友并集、声音窗口，含单测）。
- `VisibilityService` + `ChunkMap$TrackedEntity` Mixin（路线 A）+ 射线预算；
- `EnemyPingHub`/`SoundRadarService`/`ShareMark` + 客户端 `RadarOverlayRenderer`（Xaero 叠加层，4 类图标：队友/队友视野敌人/耳机/信号弹）；
- 静步鞋/超感耳机/信号弹的"采集侧"实现。

验收：敌人绕后接近时雷达不显示；队友可见敌人出现在我方地图；180° 前向+LOS 规则可复现验证（内置 debug 命令打印判定表）。

## P4 进度系统 + 语音（进度 ✅ / 语音 ⏳）

- ✅ `ProgressionStore`：`config/hhfps/progression.json` 持久化 kills/deaths/matches/wins/points，
  用 `RankMath`（10 点=1 级 / 100 级=1 三角 / 1000 三角=1 六角星 / 上限 1e10）算段位；
  对局结束逐人结算 + 下发 `ProgressionPayload`，登录也下发；主菜单「排行 RANKS」页可看，
  `/hhfps rank` 查看自己；客户端缓存 `progression_cache.txt` 供离线查看。
- ⏳ `GunLevelService`（枪械等级）、`AssistTracker`（伤害占比助攻）、SQLite 迁移；
- `AdvancementHooks`："会玩就多玩"（10^4 六角星）；
- `RankScreen`（图标素材放 `assets/hhfps/textures/rank/`，素材来源待定）；
- `TeamVoiceService` + `VoiceBridge`（PV BroadcastSource 路由；对局进出/掉线/换队）。

验收：击杀/助攻落库正确；重启服务端数据保留；语音按队隔离（外人听不到）。

## P5 特殊装备池（两批，第一批 ✅ 效果已接）

- ✅ 第一批效果（`core/EquipmentRules.kt` 纯数值 + 单测，`SpecialEquipmentService` 接事件）：
  爆反装甲（爆炸伤害 -55%）、磁偏转（15% 完全免疫子弹并打日志）、
  综合补给包（脱战 5 秒后每秒回 1 血）、静步鞋（潜行时服务端静音 + 潜行速度 ×1.35）；
  作用于对局与靶场内的玩家（`LivingIncomingDamageEvent` 钩子）。
- ✅ **11 件按用户书面规格重写**（`core/EquipmentRules.kt` + `SpecialEquipmentService`，含 `EquipmentSpecTest`）：
  外骨骼（+100% 移速/电量循环 5×体力上限、每秒回 1%、使用掉 2%/耗尽禁用）、起搏器（倒地自救 2s → 1 HP）、
  综合补给包（击倒回满 + 脱战 20s 回满血与弹药含枪内子弹）、狂暴针剂（+150% 移速、每秒 -1 血）、
  静步鞋（完全静音 + 蹲走禁连跳）、喷气背包（每次滞空一次喷气、落地重置）、
  超感耳机（60 格内发声敌人全部标记）、爆反装甲（10% 伤害转治疗）、
  自爆冷罐（5 格冰冻圈 5s）、信号弹（20s 共享标记）、磁偏转装甲（闪避 50% ±10%，1%~99%）。
  ✅ 狂暴针剂的 **换弹 +50%** 已接 TACZ：`common/tacz/GunReloadSpeedMixin` 在
  `AbstractGunItem.startReload(...)` 返回时把 `ShooterDataHolder.reloadTimestamp` 往前挪
  `整段换弹时长 × (1 - 1/1.5)`（时长取枪械数据 feed+cooldown，规则在
  `core/EquipmentRules.rageReloadSavingMillis`，`RageReloadTest` 覆盖），枪械数据本身不改。
  ✅ 外骨骼电量上限已按 "5×体力上限" 读 ParCool 的 `parcool:max_stamina`，狂暴针剂通过
  `parcool:stamina_recovery` 的临时修饰符实现 +50% 体力恢复（`common/parkour/ParkourBridge`，
  缺 ParCool 静默降级）。
  仍需外部 mod 支持的部分：**后坐力/散布恢复**（TaCZ 无公开 API）、**翻滚/滑铲距离 +100%**
  （ParCool 的 Dodge/Slide 直接改 `deltaMovement`，没有 per-player 钩子，硬改需要 mixin 到动作类，
  风险高，暂缓）。超感耳机的"同步小地图"按 `docs/decisions.md` 2.5.4 的既定方案由我方 HUD
  叠加层承担（不 Mixin Xaero 渲染），因此不算缺口。
- 旧批次记录（已并入上面）：：外骨骼（+15% 移速、免疫摔落）、起搏器（致命伤免疫一次并回到 40% 血，
  换配装重置）、狂暴针剂（血量 ≤40% 且冷却 60s 外 → 5s 加速+力量）、超感耳机（声音记忆 8s、雷达半径 140）、
  自爆冷罐（死亡时 5 格烟幕 + 附近敌人缓慢）、信号弹（每 45s 自动标记 40 格内敌人）。
  数值全部在 `core/EquipmentRules.kt`（含 `EquipmentRulesBatch2Test`）。
- ⏳ 喷气背包（需要服务端读取跳跃输入，留到有客户端输入的阶段）。

验收：每件装备的"状态机 + 溢出边界 + 对应单测/调试命令"齐全；HUD（电量/磁偏转/针剂时长/冷罐圈）显示正确。

## P6 收尾

- 地图制作工具文档（metadata 模板 + NBT 导出流程）；
- 性能压测（15 人并发 4 局）、反作弊审查清单逐条核对；
- 版本矩阵 CI：NeoForge 补丁级 + TACZ/ParCool/Xaero/PV 版本锁定 + `runClient/runServer` 冒烟；
- 发布渠道（Modrinth/CurseForge）与 KFF/PV 依赖说明。

## 测试策略

- 单元测试（Kotlin JUnit5，`src/test/kotlin`）：`GunCodec`、`RankMath`、`SmartRespawner`（mock 射线）、`QueueService` 排序；
- GameTest：结构放置/复位、bounds 拦截、TDM 计分；
- 手工验收：每阶段结束按"验收"行逐条过（会记入 `docs/acceptance/Px.md`）。

## 当前 P0 已知收尾项

1. `libs/` 放 KFF 5.13.0（**dev 不需要**，Gradle classpath 自带 stdlib；正式发布由用户安装）。
2. P1 起需要真正的 `config/hhfps/maps` 样例 + 一张 `.nbt`（用户提供或我用结构方块自建 demo 图）。
3. CI 环境（GitHub Actions + 服务器冒烟）在 P1 末尾搭。
