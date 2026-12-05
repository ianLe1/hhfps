# HHFPS 设计决策记录（ADR v0.1）

> 状态：**基线已定，按本文件开发**。文中"默认值"= 用户未逐条答复、由我按评审默认落地的条款；如与你的本意不符，直接指出编号即可改。

## 1. 环境与版本基线（已锁定）

| 组件 | 版本 | 说明 |
|---|---|---|
| Minecraft | **1.21.1** | TACZ 1.21.1 版只支持 1.21.1，因此钉死 |
| NeoForge | **21.1.268** | `maven.neoforged.net/releases` 上 21.1.x 最新 |
| JDK | **21** | 工具链 |
| 语言 | **Kotlin 2.4.21** | Kotlin Gradle Plugin；与运行时库版本对齐 |
| Kotlin 运行时 | **Kotlin for Forge (KFF) 5.13.0** | 用户端必装库 mod（内置 kotlin-stdlib 2.4.21） |
| 构建 | ModDevGradle **2.0.149** + Gradle **8.14.5** | `./gradlew build` |
| TACZ | **1.21.1-1.2.0-hotfix**（NeoForge 正式版） | 已核实源码：`GunItemBuilder.putAttachment`、`IGun.installAttachment`、`minecraft:custom_data`；mod 自报版本 `1.2.0-hotfix` |
| [TACZ] LesRaisins Tactical Equipements | **0.4.4**（官方 NeoForge 1.21.1） | 要求 TACZ `[1.2.0-hotfix,1.3)`、NeoForge `[21.1.233,)`；Hhfps 依赖声明为 optional |
| TaCZ Tweaks | **3.0.0-alpha.12+1.21.1-neoforge**（alpha 通道） | 破坏方块的责任方（2.2.4）；要求 YACL `[3.8.2+1.21.1-neoforge,)`、TACZ `[1.2.0,1.2.1)`、NeoForge `[21.1.219,)` |
| TacZ: Caliber Ammo | **0.5.1**（CurseForge，NeoForge 1.21.1） | ⚠️ **与 TACZ 1.2.0-hotfix 不兼容**（mixin 目标 `GunHudOverlay.handleInventoryAmmo` 在 hotfix 中已不存在，客户端崩溃）。暂存 `libs/incompatible/`，待其更新或 TACZ 降级方案确定 |
| YACL (YetAnotherConfigLib) | **3.8.2+1.21.1-neoforge** | TaCZ Tweaks 的前置（需要在客户端/服务器都装） |
| ParCool | **1.21.1-4.0.2.0** | 注意：1.21.1 版依赖 Curios API |
| Xaero's Minimap | **26.6.0**（`neoforge-1.21.1-26.6.0`） | client-only |
| Xaero's World Map | 26.x（与上同代） | 待随 Minimap 一并锁版 |
| Plasmo Voice | **2.1.17**（NeoForge） | 2.2.0-beta 为协议兼容的升级项，可后换 |

## 2. 已拍板的架构决策

| # | 决策 | 落地方式 |
|---|---|---|
| 1.1 | **单服多维度**起步，多服/转服预留接口 | `MatchServerAllocator` 接口；单服实现=预注册空维度池 A1..A8；未来 `VelocityTransferAllocator` 实现同一接口（`ClientboundTransferPacket`），业务代码不感知 |
| 1.2 | 客户端强制装模组；**允许 Mixin 第三方 Mod** | 但尽量先用官方 API/事件；只有 TACZ 弹道/后坐力与 ParCool 动作距离无 API 时才上 Mixin，版本锁死并在 CI 矩阵里锁定被 Mixin 的版本 |
| 1.3 | 公开服 | 所有改变伤害/移动/弹药/雷达数据的逻辑**服务端权威**；客户端只做表现层 |
| 2.1.1 | 5 队 × 3 人（15 人），**仅团队死斗**，允许中途加入/观战 | `MatchMode.TDM`；队伍 `teamId 0..4` |
| 2.1.2 | 匹配入口=**主流 FPS 风格主界面（替换 TitleScreen，COD/CS2 式布局）**；匹配**在加入服务器之前完成**（主菜单直连 HTTP 匹配服务排队，匹配成功后才连接游戏服务器） | 布局：顶部栏（Logo/版本）+ 左侧导航页签 + 中央匹配卡片、**按优先级排序的地图池**与主按钮 + 右侧 **3D 玩家模型干员展示**（烘焙 PlayerModel，含枪械剪影/属性条）+ 底部状态栏；战术背景（静态贴图或 `config/hhfps/menu_bg_frames/` 帧循环，缺失时程序化兜底）；`MatchmakerClient` HTTP 入队/轮询 → 服务端 `MatchmakerService`（`127.0.0.1:8081`）预分配 → ASSIGNED 自动连接 → 登录消费分配进对局；`MatchMenuScreen` 为直连大厅面板 |
| 2.1.3 | 好友组队、**可补齐人数** | `PartyService`；派对整体入同一队；不足 3 人由 bots 补齐 |
| 2.1.4 | 地图**玩家自行选择** | 玩家在 GUI 里设地图偏好（可 1 个"首选"）；服务端按"配置的全局优先级列表"排序候选地图，同优先级内看偏好；满/资源不足时**自动降级**到下一张并提示（不无限等待） |
| 2.1.5 | 单服自动连接=**传送进对局维度** | `ServerPlayer.teleportTo(level, x,y,z, yaw, pitch)`；转服留接口 |
| 2.1.6 | 掉线 2 分钟保留席位，超时判负不给奖励 | `MatchInstance` 记录离线离线计时，重连恢复；超时置 `ABANDONED`，不参与结算 |
| 2.1.7 | **有 bot 填充** | `BotManager` 在人数不足 3/队时补位；bot 不影响人类结算奖励；bot 计分与击杀归属按 bot 本身持有的等级 |
| 2.2.1 | 原版 **structure template**（.nbt，可含拼图方块） | 自研 NBT 模板加载 + `JigsawAssembler`（按 metadata 声明的拼图链接确定性装配，不做随机拼图） |
| 2.2.2 | metadata schema 由我设计 | 见 `docs/schemas.md` §1；地图目录 `config/hhfps/maps/<id>.json` + `config/hhfps/nbt/map/<piece>.nbt` |
| 2.2.3 | **A：预注册空维度** | datapack 注册 `hhfps:match_1..match_N`（Spawn 平台、空白世界），结构运行时放置；销毁=整区域 replay + 清实体 + 维度留作下一场复用 |
| 2.2.4 | 允许枪械/爆炸破坏方块，由 **TaCZ Tweaks** 实现（2.2.4 补充确认） | `MatchWorldProtection` 现为：对局内禁用玩家手动破坏/放置（P1a），爆炸清空 block list；P2/P5 接入 tweaks 破坏通道后按 metadata `breakableRegions` 放行，对局结束结构重放复位 |
| 2.2.5 | 整区域结构重放 + 白名单外实体清理 | `StructureReplayer.restore(region)`；实体清理白名单：对局玩家、bot、地图允许的装饰实体 |
| 2.2.6 | 加载期间 spectator 黑屏提示 | `S2C LoadingOverlayPayload`（黑底 + 进度文字），加载完成回收 |
| 2.3.1 | 评分：候选点对所有敌人 LOS 不可见（硬过滤）+ 尽量靠近敌方 + 尽量靠近我方 | `score = w_enemy * d(minEnemy) + w_ally * d(minAlly)`，权重可配（默认 0.4/0.6，队友权重更高） |
| 2.3.2 | **实时搜索地面** | 在 `respawnSearchRegion` 内采样候选（≤48 点，步长 4 格，站立检测+碰撞箱检测），过滤后评分 |
| 2.3.3 | 纯 LOS 射线（不考虑敌人朝向） | `ClipContext` 方块射线；单次重生预算 ≤48×10 条 |
| 2.3.4 | TDM 固定重生计时 | 默认 100 tick（5s），`match.respawn_delay_ticks` 可配 |
| 2.3.5 | 确认无异议 | 事件驱动，不在每 tick 跑 |
| 2.4.1–2.4.6 | 改枪码=外观+配件；服务端白名单校验；GUI 列表；两端同步；分享到聊天/队内 | 序列化格式见 `docs/schemas.md` §2 |
| 2.5.1 | **路线 A：服务端实体可见性裁剪** | Mixin `ChunkMap$TrackedEntity` 按"队友永远可见 / 敌人 180° 前向 + LOS 可见"过滤跟踪；非玩家实体同样只发"我视野内"（掉落物等） |
| 2.5.2 | FOV=**180°**；要 LOS；距离不限；队友永远显示；非玩家实体也禁 | 服务器每 3 tick 每玩家一次判定（射线预算受限） |
| 2.5.3 | ping 默认：0.5s 合并、TTL 3s、最后已知位置、不递归共享 | `EnemyPingHub` 聚合后广播 |
| 2.5.4 | 标记需视觉区分（队友/队友视野敌人/耳机/信号弹） | 客户端 `RadarOverlayRenderer` 分层图标；Xaero 地图上以叠加层绘制（不 Mixin Xaero 渲染） |
| 2.6.0 | 四槽确认；**不可中途换**；解锁门槛未答 → 默认全解锁 | `Loadout` 结构；对局内锁定 |
| 2.6.1 | 外骨骼：**独立电量池**（不消耗 ParCool 体力） | `ExoBatteryAttribute`；上限=5×体力上限（默认 500×5? 见 schemas）；每秒回 1%；耗尽→禁用增益直到回满 10% 后继续消耗电力；活跃消耗 1%/s（可配） |
| 2.6.2 | **仅装备起搏器才可倒地** | 无起搏器=正常死亡；有起搏器=downed，2s 自救，起身 1 HP |
| 2.6.3 | 脱战计时：受伤/造成伤害/开枪 重置；补给包补满=弹匣+备弹 | `CombatTracker`；弹药走 TACZ 弹药物品 |
| 2.6.4 | 狂暴针剂=消耗品，30s；-1HP/s 不致死（最低 1HP） | `BerserkStimItem` |
| 2.6.5 | 静步=脚步/落地声静音；与超感耳机互斥（静步玩家对耳机不可见） | 声音事件过滤 |
| 2.6.6 | 喷气背包=客户端按键触包+服务端校验；每次滞空 1 次；无冷却；不耗燃料；有速度上限 | `JetpackPayload` + `ServerJetpackService` |
| 2.6.7 | 超感耳机=声音半径判定、无遮挡 | `SoundRadarService` 采样显著音效、限频 |
| 2.6.8 | 爆反装甲：10% 概率完全免伤 + 等量回血，无冷却 | 伤害管线 `DamagePipeline` 内处理 |
| 2.6.9 | 冷罐：死亡爆圈，5 格球，敌人完全定身 5s，之后减速 5s；不影响友军 | `CryoOnDeathEffect` |
| 2.6.10 | 信号弹：发射器发射；半径 30；全队可见；20s 后熄灭标记同步消失 | `FlareEntity` + `ShareMark` |
| 2.6.11 | 磁偏转：初始 30%；受击（无论闪避成败）概率 -= 伤害值，下限 1%、上限 99% | 按答复字面实现；提供 `equipment.mag_deflect_mode` 配置可切到"受击 +10%/上限 99%"备选 |
| 2.7.1 | 保留指数级加值规则；**点/级/三角/六角星各自独立计数** | 见 §4 溢出分析：全程 `Long`，饱和截断 |
| 2.7.2 | 等级挂"枪型/武器类型"；刀/雷/特殊装备各自有等级；助攻按伤害占比给 | `KillAttribution` 跟踪最后伤害来源 + 伤害占比 |
| 2.7.3 | **跨服 DB**（重开服保留）；展示在单独 UI | JDBC（Hikari），SQLite 本地起步 / MySQL 跨服；schema 见 `docs/schemas.md` §3 |
| 2.7.4 | 成就"会玩就多玩"仅 Advancement 文字 | 自定义 advancement + 触发 |
| 2.7.5 | 段位图标独立界面，网上找素材 | `RankScreen`；素材放 `assets/hhfps/textures/rank/` |
| 2.8.1 | **服务器安装 PV**（单服，不走代理层） | `VoiceBridge.isAvailable()` 检测；未装则队内语音整体禁用并日志告警 |
| 2.8.2 | 对局内**关闭 proximity、仅队内**；**死亡/观战可听本队**；**需要频道 UI** | `TeamVoiceService` 维护状态机（LIVE/DOWNED/SPECTATOR）；`VoiceScreen` 显示本队成员/静音 |
| 2.8.3 | **A：用 PV API 自建每队广播源**（不依赖 pv-addon-groups） | 每队一个 `ServerBroadcastSource(listeners=本队)`；activation 截获后转发 |
| 2.8.4 | **需要多通道**：全队频道 + 死亡/观战频道（默认 2 通道）；命名 `MATCH-<id> T<team>` / `MATCH-<id> T<team>-SPECTATE` | 通道数量配置化；后续可加"指挥/静默"通道 |

## 3. 按默认值落地、但请你确认的项（影响代码量，确认前我会先写抽象层）

1. **2.8 语音细节**（PV 部署层级 / 是否保留 proximity / 频道 UI 需求）。
2. **对局胜负规则**：默认"单队 75 淘汰或 10 分钟先到"，是否改？
3. **2.6.0 弹药经济**：默认"有限备弹（TACZ 弹药物品）+ 补给包补满"，解锁默认全开。
4. ~~"额外破坏 mod"名称~~ → 已确认：TaCZ Tweaks（依赖 YACL）。
5. **磁偏转语义**：按"受击即减值、只降不升"实现；若你要"受击 +10% 反向增长"，一个配置开关即可。
6. **枪械等级单位链最终确认**：我按 10 点=1 级、100 级=1 三角、1000 三角=1 六角星（即 1 六角星=10^6 点，上限 10^4 六角星=10^10 点）实现；`Long` 存储、UI 三计数器独立展示。
7. **地图基准样例**：给我 1 张 `.nbt` + 出生点/边界信息，我据此校正 metadata schema。

## 4. 数值与溢出红线（实现约束）

- 枪械等级：`Long`；显示层计数器 `rank/triangle/hexagram` 独立字段；一次击杀加值做 **饱和截断到上限**，禁止回绕。
- 百分比类（磁偏转/爆反）：服务端 `Attribute` + 状态机，禁止客户端直接写。
- 电量/体力换算：统一用 `double` 属性、百分位计算；换算比例只允许在 `ExoskeletonService` 一处。
- 改枪码：长度上限 512 字符、CRC 校验、服务端重建 ItemStack（永不信任客户端 NBT）。
- 雷/Ping 坐标：量化到 0.5 格（`pos/0.5`）再同步，防超频抖动。
- TTL 类计时（ping/信号弹/脱战）：服务端 tick 落表，避免 `System.currentTimeMillis`（跨服时钟不一致）。

## 5. 安全与反作弊约束（公开服）

1. 所有伤害/治疗/血量改动只能在服务端 `DamagePipeline` 完成。
2. 移动类（外骨骼/喷气/翻滚距离）不信任客户端位移；必要时用"服务端授予 velocity + 客户端补间"实现。
3. 雷达数据最小化：不把敌人坐标发给"看不见敌人"的玩家（这是路线 A 的核心收益）。
4. 改枪码导入永不直接应用物品 NBT，服务端按白名单重建。
5. 数据库账号权限最小化（只给该库读写）。

## 6. 待办提醒（评审遗留）

- `refs/tacz/` 是 TACZ 源码核对材料，可随时删除。
- KFF 在 **dev 环境不需要**（Gradle 的 kotlin-stdlib 在 classpath 上即可加载）；正式客户端/服务器必须安装 `kotlinforforge 5.13.0`。
- ParCool/Xaero/TACZ/PV 的 jar 在 P1 联调前放 `libs/`（见 `libs/README.txt`）。
