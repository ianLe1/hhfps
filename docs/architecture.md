# HHFPS 架构设计（v0.1）

> 本文定义模块边界、包结构、关键类职责、运行流程与第三方集成方式。数值细节见 `decisions.md`，协议细节见 `schemas.md`。

## 1. 分层总览

```
┌──────────────────────────── Client ────────────────────────────┐
│ GUI/Screens   │ HUD/Overlays   │ 输入(按键)     │ 视觉音效表现    │
│ 匹配菜单/配枪  │ 电量/磁偏转/雷达 │ 喷气/空翻     │ 后坐力/准星表现  │
└──────────────────────────────┬─────────────────────────────────┘
                    S2C 状态快照/事件 ping │ C2S 意图包（全部服务端校验）
┌──────────────────────────────┴─────────────────────────────────┐
│                        Common (同时跑在两端)                     │
│  match / map / respawn / loadout / combat / radar / progression │
│  voice / equipment / net（Codec 共享、逻辑主体在服务端）          │
└──────────────────────────────┬─────────────────────────────────┘
                   事件总线 + Mixin ───────────────┐
┌──────────────────────────────┴──────────────────────────┐
│ NeoForge / TACZ / ParCool / Xaero / Plasmo Voice 外部依赖 │
└──────────────────────────────────────────────────────────┘
```

## 2. 包结构（当前 + 目标）

```
src/main/kotlin/com/hhfps/
├─ HhfpsMod.kt                    @Mod 入口（已建）
├─ HhfpsConstants.kt              MOD_ID / id()（已建）
├─ config/HhfpsConfig.kt          配置（已建）
├─ registry/HhfpsAttributes.kt    属性注册（已建：exo_battery / mag_deflect）
├─ net/HhfpsPackets.kt            网络通道（已建：match_state / queue_join 骨架）
│
├─ common/
│  ├─ match/       MatchManager, MatchInstance, MatchTeam, QueueService, PartyService,
│  │               MatchServerAllocator, ServerAllocatorRegistry, BotManager
│  ├─ map/         MapCatalog, MapMetadata, StructureTemplateLoader, JigsawAssembler,
│  │               MatchWorld, StructureReplayer, MatchWorldProtection
│  ├─ respawn/     SmartRespawner, GroundSampler, LosTester
│  ├─ loadout/     Loadout, LoadoutService, GunCodec, GunPresetStore, TaczBridge,
│  │               LoadoutPayload*
│  ├─ combat/      CombatTracker, DamagePipeline, DownedState, DeathContext
│  ├─ radar/       VisibilityService, EnemyPingHub, SoundRadarService, ShareMark
│  ├─ progression/ GunLevelService, AssistTracker, RankMath, Database, ProgressionDao,
│  │               AdvancementHooks
│  ├─ voice/       VoiceBridge, TeamVoiceService
│  ├─ equipment/   SpecialEquipmentRegistry, ISpecialEquipment(接口), 11 个实现,
│  │               ExoskeletonService, JetpackService, CryoZone, FlareEntity...
│  └─ util/        Math2, Ray, TickerBudget
│
└─ client/
   ├─ ClientBootstrap           客户端初始化（屏幕/HUD/按键注册入口）
   ├─ screen/                   MatchMenuScreen, LoadoutScreen, GunRackScreen, RankScreen, ...
   ├─ hud/                      EquipmentHud, ShareMarkHud, DownedHud, LoadingOverlay
   ├─ input/                    JetpackKey, loadout 快捷键
   └─ mixin/                    （仅必要时；优先事件/属性）
```

命名约定：`XxxService` = 服务端（或双端）纯逻辑，无渲染；`XxxRenderer`/`XxxHud` = 客户端；`XxxBridge` = 第三方 Mod 适配层（**唯一允许 import 第三方类的地方**，便于替换/降级）；`XxxPayload` = 网络包。

## 3. 核心运行时流程

### 3.1 匹配 → 对局生命周期

```
Client(GUI)                Server
  │ QueueJoinPayload         │
  │─────────────────────────▶│ QueueService.enqueue(player, party, preferredMap)
  │                          │ 每 20t 调度：
  │                          │  1) 从 Party 池组队（保留整派对）
  │                          │  2) 选地图：配置优先级 ∩ 有空闲 MatchWorld ∩ 偏好加权
  │                          │  3) 分配 15 个席位（5 队 × 3）
  │                          │  4) 不够 3 人/队 → BotManager.fill()
  │◀──── MatchAssignedPayload │ 携带 dimension + mapId + seats
  │ (加载过场)                │ MatchInstance.PREPARING
  │◀──── LoadingOverlay       │  加载结构/拼图装配/传送
  │◀──── MatchState L OADING   │  完成后 → LIVE；广播 team 列表/语音组
  │ (游玩)                    │  击杀/助攻 → Progression；雷达 ping；重生
  │◀──── MatchEnd(S2C)        │  结束 → ENDING：结算(等级/成就/奖励) → 传回大厅
  │                          │  清理：结构 replay、实体清空、席位释放
```

`MatchInstance` 状态机：`CREATED → PREPARING → LOADING → LIVE → ENDING → CLEANUP → DEAD`，任何阶段失败进 `ABORTED` 并释放资源。**状态机是唯一的对局数据事实源**，HUD 只消费快照。

### 3.2 智能重生

1. 玩家死亡事件（`LivingDeathEvent` / 我们的 `DownedState` 结束）→ `SmartRespawner.request(player)`。
2. 在 `metadata.respawnSearchRegion` 内分层采样候选点（≤48，步长 4），仅保留"脚下实心 + 头顶 2 格空气 + 与实体碰撞体无交叠"。
3. 每候选点对每个敌人做一次 `ClipContext.BLOCK` LOS 射线；**任意可见即淘汰**（硬过滤）。
4. 对幸存点评分：`wE * 最近敌人距离 + wA * 最近队友距离`（默认 0.4/0.6，均取负方向=越近越好；可配）。
5. 最高分点重生；服务端 `teleportTo`；重生保护（默认 2s 无敌，可配）。若候选全灭：退化为队伍出生点。

### 3.3 雷达可见性（路线 A：服务端裁剪）

```
每 3 tick / 每玩家：
  VisibilityService.scan(player):
    for enemy in 同局敌对队伍玩家:
        if (dist<=∞ && inFrontHemisphere(player, enemy, 180°) && hasLos(player, enemy)):
            markVisible(player, enemy)
    for 非玩家实体（掉落物/弹药箱等）: 同构（180°+LOS）
  结果 → ChunkMap.TrackedEntity Mixin 决定是否给该玩家发 update/broadcast
队友实体：始终可见（不参加过滤）
```
- 客户端绝不主动请求"隐藏实体"的坐标，因此**雷达合法**且天然防透视。
- `SoundRadarService` 采样脚步/枪声，对"耳内玩家"发 `ShareMark`（TTL 8s、限频 0.2s）；`静步鞋` 玩家不被采样。
- `EnemyPingHub`：队友视野内敌人 → 0.5s 合并 → 全队 `EnemyPingPayload`（最后已知位置、TTL 3s、来源区分/不递归）。

### 3.4 队内语音（Plasmo Voice）

1. 对局开始时 `TeamVoiceService.onMatchStart(instance)`：对每队创建一个 PV `ServerBroadcastSource`（listeners = 本队 VoicePlayer），并注册该队专属 activation 音频转发。
2. 玩家加入/换队/离开/对局结束：`source.setPlayers(...)` 增量更新；离局恢复 proximity。
3. 事件驱动：PV `PlayerConnect/Disconnect` + 我们的 match 事件；所有回调在服务端主线程。
4. 跨服（未来）：改走代理层 PV + `pv-addon-groups` 或自建代理中继；`VoiceBridge` 接口保持不变。

## 4. 第三方集成与 Mixin 清单

| 目标 | 方案 | 风险 / 兜底 |
|---|---|---|
| TACZ 枪械/改枪 | **官方 API**：`GunItemBuilder.putAttachment(type,id).build(provider)`、`IGun.installAttachment`、`ChangeGunPropertyEvent` | 输出 ItemStack 永不信任客户端；枪不存在/配件不合法直接拒绝 |
| TACZ 后坐力/精准度（狂暴针剂） | 先试 `ChangeGunPropertyEvent`/属性修改器 | 不够则 Mixin `GunData` 计算链；版本锁定 TACZ 1.21.1-1.2.0（CI 校验） |
| ParCool 体力/翻滚滑铲距离 | 读属性/事件；距离修改优先 attribute，否则客户端 Mixin `ActionData` | 版本锁定 ParCool 4.0.2.0；外骨骼用独立电量（2.6.1）降低耦合 |
| Xaero 地图 | **不改渲染**：我方 HUD 叠加层绘制标记；雷达内容由服务端裁剪保证 | 若叠加层与地图 UI 冲突，再评估 Xaero Mixin；不阻塞 P3 |
| PV | 官方 API（Broadcast/Direct source + activation） | 2.1/2.2 协议兼容；PV 未装则整个模块关闭并日志警告 |
| 服务端实体跟踪 | Mixin `net.minecraft.server.level.ChunkMap$TrackedEntity`（同名混淆映射以 NeoForge 21.1 为准） | 公开服必做；按玩家每 150ms 预算；若版本升级导致映射漂移，CI 检测 + 锁版 |
| 声音事件 | `ServerLevel.playSound` 的 Mixin（采样脚步/枪声/爆炸） | 先事件后 Mixin；无 Mixin 时退化为"玩家移动+开火事件"近似 |

## 5. Kotlin 工程约定

1. 入口类用 `@Mod class HhfpsMod(bus, container)`；**禁止**用全局可变单例持有世界/玩家引用（防泄漏），服务端状态统一放 `SavedData` / `MatchManager`。
2. 纯逻辑（重生评分、改枪码、段位数学、匹配排序）写成不依赖 MC 的 Kotlin 类 → 用 JUnit 覆盖。
3. 数据库/HTTP 等阻塞 IO 用 `kotlinx.coroutines` + 专用单线程调度器（后续引入，P4）。
4. Mixin 只做"抓数据/拦一次"，业务逻辑永远在 Service；Kotlin 写 Mixin 时只注入到方法头/尾且参数简单，避免 Kotlin 内联函数。
5. 每个模块的 `XxxBridge` 对外暴露最小接口；第三方 Mod 缺席时模块软禁用（`isAvailable()` 判定），不抛异常。

## 6. 关键类骨架（P1 交付时落地）

```kotlin
interface MatchServerAllocator {            // 单服=A 实现；多服=转服实现
    fun acquire(): MatchSlot?               // 空闲维度或转服目标
    fun release(slot: MatchSlot)
}

class MatchInstance(
    val id: UUID,
    val map: MapMetadata,
    val world: ServerLevel,
    val teams: List<MatchTeam>,             // 5 队 × 3 席
) {
    var state: MatchState = MatchState.CREATED
    fun tick() { /* 状态机推进 */ }
}

class MatchTeam(val match: MatchInstance, val index: Int) {
    val players = mutableSetOf<UUID>()
    var score: Int = 0
}
```

--- 

> 提醒：`2.8` 语音细节、对局胜负规则、破坏 mod 名称这三个"默认值"项一旦修改，改动集中在 `TeamVoiceService`、`MatchRules` 与 `MatchWorldProtection` 三个类，不会扩散。
