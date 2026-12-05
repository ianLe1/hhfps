# HHFPS 数据协议与配置（v0.1）

> 本文是"跨模块契约"：改动这里必须同步 `HhfpsPackets` / DB 版本号 / 地图 loader 版本，并升 `HhfpsPackets.CHANNEL_VERSION`。

## 1. 地图元数据（`config/hhfps/maps/<id>.json`）

地图本体：`config/hhfps/nbt/map/<piece>.nbt`（原版 structure template，可含拼图方块）。
装配：`JigsawAssembler` 只做**确定性装配**——metadata 显式声明每个 piece 的 origin/rotation 以及 piece 之间的拼图连接对（不做随机拼图），这样地图可复现、可测试。

```jsonc
{
  "schema": 1,
  "id": "crossroads",
  "displayName": "Crossroads",
  "priority": 10,                       // 全局优先级（越大越先匹配；与决策 2.1.4 一致）
  "pieces": [
    {
      "template": "hhfps:map/crossroads/main",
      "origin": [0, 64, 0],
      "rotation": "none",               // none | 90 | 180 | 270
      "mirror": false
    },
    {
      "template": "hhfps:map/crossroads/link_north",
      "origin": [0, 64, -32],
      "rotation": "none",
      "jigsawLink": {                   // 拼图块连接：name/target 用来校验配对方向
        "fromJigsaw": "hhfps:jigsaw/door",
        "toJigsaw": "hhfps:jigsaw/corridor",
        "toPiece": "hhfps:map/crossroads/main"   // 连接到的 piece 模板 id
      }
    }
  ],
  "bounds": { "min": [-64, 48, -64], "max": [64, 96, 64] },
  "teamSpawns": [
    { "team": 0, "pos": [ 48, 65, 0 ] },
    { "team": 1, "pos": [-48, 65, 0 ] },
    { "team": 2, "pos": [  0, 65, 48 ] },
    { "team": 3, "pos": [  0, 65,-48 ] },
    { "team": 4, "pos": [  0, 80, 0 ] }
  ],
  "respawnSearchRegion": { "min": [-56, 56, -56], "max": [56, 88, 56], "step": 4 },
  "breakableRegions": [                 // 允许枪械/爆炸破坏的区块；空数组合法（= 禁止破坏）
    { "min": [-64, 48, -64], "max": [64, 96, 64] }
  ],
  "gamerules": { "doDaylightCycle": false, "doMobSpawning": false, "keepInventory": true },
  "time": "noon",                        // noon | 15500(night) | 6000(=noon) ...
  "weather": "clear",
  "ambientLight": 0.8,
  "notes": "5v5 v5 TDM core map"
}
```

格式校验失败 → 该图从候选池剔除并 ERROR 日志；**绝不**半加载进入对局。

## 2. 改枪码（Gun Code v1）

用户分享字符串：`HHG1.<Body>`，`<Body>` = Base64URL(无填充)。

Body 二进制（大端）：
```
u8  version            // 固定 1
u16 gunIdLen;  u8[gunIdLen] gunId      // UTF-8 ResourceLocation（≤64）
u8  slotCount          // ≤ 16
repeat slotCount:
    u8 attachmentType  // 与 TACZ AttachmentType 序数绑定；读取端按名字兼容映射
    u16 idLen; u8[idLen] attachmentId  // UTF-8 ResourceLocation
u32 crc32              // 对前面全部字节
```

服务端校验链（`TaczBridge.validateAndBuild`）：
1. `HHG1.` 前缀、Base64 解码、总长 ≤ 512、CRC 通过；
2. `gunId` 存在于 TACZ 索引，且在配置 `loadout.allowed_guns` 白名单；
3. 每个 `attachmentId` 存在，且 TACZ 报该枪允许该槽位类型（`IGun.allowAttachment` 同源逻辑）；
4. 用 `GunItemBuilder.setId(gunId).putAttachment(type,id)...build(provider)` 重建 ItemStack；
5. 失败返回结构化错误（枪不存在/配件槽位不合法/已达上限），客户端弹提示（决策 2.4.5）。

**存储**：`gun_presets` 表（P2 建表）；客户端本地缓存 + 登录同步（决策 2.4.3）。

## 3. 进度数据库（MySQL / SQLite）

连接：`progression.db_url` 空 → 本地 `config/hhfps/progression.db`（H2/SQLite 二选一，默认用 SQLite JDBC）；公开服建议 MySQL `jdbc:mysql://...`。

```sql
CREATE TABLE IF NOT EXISTS gun_levels (
  player_uuid CHAR(36) NOT NULL,
  weapon_type VARCHAR(64) NOT NULL,        -- TACZ gunId 或 MELEE/GRENADE/SPECIAL:<id>
  points      BIGINT NOT NULL DEFAULT 1,   -- 原点数（击杀加值单位）
  updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (player_uuid, weapon_type)
);

-- 派生展示计数不落库（rank=points/10, triangle=points/1000, hexagram=points/1000000,
-- 上限 hexagram=10000 ⇒ points 上限 1e10，超过即饱和截断）——满足"每个单独一个变量"：
-- UI 端每次快照携带 {points, rank, triangle, hexagram} 四个独立字段。

CREATE TABLE IF NOT EXISTS gun_presets (
  id AUTO_INCREMENT PRIMARY KEY,
  player_uuid CHAR(36) NOT NULL,
  name VARCHAR(64) NOT NULL,
  code VARCHAR(512) NOT NULL,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_preset (player_uuid, name)
);

CREATE TABLE IF NOT EXISTS player_achievements (
  player_uuid CHAR(36) NOT NULL,
  achievement_id VARCHAR(128) NOT NULL,
  unlocked_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (player_uuid, achievement_id)
);

CREATE TABLE IF NOT EXISTS player_loadouts (
  player_uuid CHAR(36) NOT NULL,
  slot TINYINT NOT NULL,            -- 0 主/1 副/2 战术/3 特殊
  ref_id VARCHAR(128) NOT NULL,     -- 物品/枪型/装备 id
  code VARCHAR(512) NULL,           -- 改枪码（仅主/副武）
  PRIMARY KEY (player_uuid, slot)
);
```

写入策略：每局结算批量 upsert；脱机玩家结算缓冲；**单线程 DB 执行器**，绝不阻塞服务器主 tick。

## 4. 网络包目录（`HhfpsPackets.CHANNEL_VERSION = "1"`，已实现最小骨架）

| 方向 | id | 字段 | 频率 | 说明 |
|---|---|---|---|---|
| S2C | `match_state` | `varInt state` | 状态变化时 | 对局生命周期（P1 扩展为快照） |
| C2S | `queue_join` | `string preferredMap` | 玩家点击时 | 入队意图（服务端校验资格） |
| S2C | `match_assigned` | uuid matchId, string mapId, int dimId, list seats | 一次 | 分配结果 |
| S2C | `loading_overlay` | bool show, string text | 一次 | 黑屏过场（2.2.6） |
| S2C | `team_sync` | 5×team(players, score, voiceGroup) | 变化时 | 队伍 UI/语音 |
| S2C | `enemy_ping` | list\{(pos 0.5 量化), ttlTicks, sourceType\} | 0.5s 合并 | 队友视野/耳机/信号弹标记 |
| S2C | `loadout_sync` | 4 槽 + 改枪码列表 | 登录/变更 | P2 |
| S2C | `gun_level_snapshot` | list\{weapon, points, rank, triangle, hexagram\} | 结算/查询 | P4 |
| C2S | `jetpack_activate` | (无) | 按键 | 服务端校验滞空/单次/速度上限（2.6.6） |
| C2S | `gun_code_import` | string code, int slot | 导入时 | 服务端白名单重建 |
| C2S | `set_loadout` | 4 槽 | GUI 保存 | 服务端校验 |

所有 C2S 包在服务端**逐字段校验**，非法值丢弃并记录。

## 5. 配置键（`HhfpsConfig` 已含骨架项）

| key | 默认 | 说明 |
|---|---|---|
| `match.map_priority` | `crossroads,warehouse` | 全局地图优先级（逗号分隔，降序） |
| `match.max_concurrent` | 8 | 并发对局上限 |
| `match.respawn_delay_ticks` | 100 | TDM 重生计时 |
| `match.score_limit` / `match.time_limit_min` | 75 / 10 | 胜负规则（默认，可改） |
| `equipment.out_of_combat_ticks` | 400 | 补给包脱战计时 20s |
| `equipment.exoskeleton_drain_per_second` | 1.0 | 外骨骼活跃消耗 %/s |
| `equipment.mag_deflect_mode` | `decay` | `decay`（受击减伤值，按答复字面）或 `gain_on_hit`（+10%/上限99%） |
| `radar.visibility_scan_interval_ticks` | 3 | 雷达可见性扫描周期 |
| `radar.ping_ttl_ticks` | 60 | 共享标记 TTL（3s） |
| `voice.team_only_during_match` | true | 对局内只开队内（默认，待确认） |
| `progression.db_url/user/password` | 空 | 跨服 DB（决策 2.7.3） |

## 6. 属性目录

| attribute | 默认/范围 | 同步 | 用途 |
|---|---|---|---|
| `hhfps:exo_battery` | 500.0 / [0,5000]（=5×体力上限，可配） | 是 | 外骨骼电量 |
| `hhfps:mag_deflect` | 30.0 / [1,99] | 是 | 磁偏转闪避率 |

后续 P4/P5 会加入：`gun_level_gain`（可选）、`supply_pack_combat_ticks` 等，全部经 `HhfpsAttributes` 注册。

## 7. 版本与兼容规则

- `CHANNEL_VERSION` 变更 = 客户端/服务端协议不兼容，登录时校验拒绝（NeoForge 网络层自动）。
- DB `schema_version` 表记录迁移；升级脚本集中在 `ProgressionDatabase.migrate()`。
- 地图 metadata `schema` 版本 1；新增字段必须向后兼容（缺省值兜底）。
- 依赖 Mod 版本锁在 CI：TACZ `1.21.1-1.2.0`、ParCool `4.0.2.0`、Xaero `26.6.0`、PV `2.1.17`（升级需先跑兼容性冒烟测试）。
