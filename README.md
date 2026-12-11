# HHFPS — Minecraft 1.21.1 / NeoForge 的战术 FPS 核心玩法（Kotlin）

像 COD/CS2 一样在 MC 里打团队死斗：**进服前匹配 → 选图 → 配装改枪 → 开局计分 HUD → 靶场练枪**。
纯 Kotlin 实现（Kotlin for Forge），玩法数学与规则全部放在 `:core` 纯 Kotlin 模块里做单测。

## 现在能玩什么

| 模块 | 状态 | 说明 |
|---|---|---|
| 匹配（进服前） | ✅ | 服务端内置 HTTP 匹配服务（默认 `127.0.0.1:8081`），主菜单排队 → 匹配成功才连接服务器；地图按优先级排序分配 |
| 组队 / 邀请 | ✅ | 4 位邀请码；`在线` 列表把**停在主菜单的玩家也算在线**（presence 20s），点名字一键邀请，被邀请者一键接受 |
| 对局 | ✅ | 8 个空维度 `hhfps:match_1..8`、结构地图放置与复位、5 队 TDM、边界回传、破坏/爆炸保护 |
| 对局 HUD | ✅ | 顶部记分板（队色条 + 比分 + 倒计时 + 目标分，己方高亮）、击杀信息、个人 K/D/在场人数 |
| 智能重生 | ✅ | 候选点按边界采样 + 地面扫描 + 敌人 LOS 过滤 + 评分（近敌近友优先），日志可查 |
| 雷达 | ✅ | **服务端权威可见性**：自己视野+LOS / 队友视野共享 / 枪声记忆，只下发允许显示的敌人；客户端画雷达方块 |
| 主菜单 | ✅ | 主菜单**就是一个本地世界**：自动建好预设大厅世界（`hhfps:lobby`，无刷怪、时间锁正午、无天气、地形受保护、玩家无敌），第三人称站在场景中央当 3D 背景，UI 靠边（干员展示已删除） |
| 配装 / 改枪 | ✅ | 独立全屏「配装台」只负责选枪；**所有改枪在 TaCZ 原版改枪台里完成**（候选配件由 mod 注入），改枪台底部多出 HHFPS 按钮条：保存方案 / 载入方案 / 复制改枪码 / 粘贴改枪码 / 卸下全部；退出改枪台回到配装台 |
| 改枪码 | ✅ | `HHL1.` 多槽码（CRC32），可复制/粘贴分享；服务端白名单校验并丢弃非法内容 |
| 虚拟子弹 | ✅ | 用 TaCZ `DummyAmmo` 作为无限备弹（COD 式），对局与靶场自动补满 |
| 本地靶场 | ✅ | 靶场和大厅在**同一个世界**（X 轴偏移 512 格），进去只是普通传送（无维度切换、无重载），3 条靶道、自动补弹回血、掉下甲板自动拉回 |
| 特殊装备 | ✅ 效果已接 | 11 件池：爆反装甲 / 磁偏转 / 综合补给包 / 静步鞋 / 外骨骼 / 起搏器 / 狂暴针剂 / 超感耳机 / 自爆冷罐 / 信号弹（喷气背包待做） |
| 进度 / 排行 | ✅ | 击杀·阵亡·对局·胜场 + `RankMath` 段位（10 点=1 级 / 100 级=1 三角 / 1000 三角=1 六角星），`/hhfps rank`、主菜单「排行」页 |
| Bot 填充 / 语音 | ⏳ | 见 `docs/roadmap.md` |

## 构建与运行

```bash
# 只跑纯逻辑单测（54 个）
G=$(ls -d ~/.gradle/wrapper/dists/gradle-8.14.5-bin/*/gradle-8.14.5/bin/gradle)
"$G" --no-daemon :core:test

# 构建 jar
"$G" --no-daemon build          # -> build/libs/hhfps-0.1.0.jar

# 开发服务器（含匹配服务 8081 + 游戏端口 25565）
"$G" --no-daemon runServer
```

依赖的模组放进 `libs/`（编译期）与 `run/mods/`（开发运行期）：TaCZ 1.21.1-1.2.0-hotfix、
绿葡萄 lrtactical、YACL、Kotlin for Forge。TaCZ 为 `compileOnly`，未安装时配装功能自动降级。

## 玩法指令

```
/hhfps queue join|leave|status     匹配队列
/hhfps range [leave]               本地靶场进出
/hhfps rank                        查看自己的点数与段位
/hhfps status                      匹配状态
/hhfps debug start [秒] | startmap <地图> | genmap <地图> | end   开发用
```

## 开发用环境变量（仅调试）

- `HHFPS_CAPTURE=1`：菜单/对局/断线后自动截图（`screenshots/hhfps-*-capture`）
- `HHFPS_DEBUG_OVERLAY=1`：主菜单画期望包围盒绿框
- `HHFPS_AUTOMATCH=1` / `HHFPS_AUTOLOADOUT=...` / `HHFPS_RANGE=1`：无人值守跑通 入队→连接→开局→靶场
- `HHFPS_FAKE_FEED=1`（服务端）：每 5s 发假击杀信息；`HHFPS_FAKE_KILL=1`：定时击杀并自动重生

## 文档

- `docs/roadmap.md`：路线图与各阶段完成情况
- `docs/architecture.md`、`docs/decisions.md`、`docs/schemas.md`：架构、决策、协议
- `docs/known-issues.md`：踩过的坑（TaCZ 模型单位/虚拟子弹/绿葡萄变体物品/Prism 联网启动等）

## 贡献

提交与 PR 流程见 [CONTRIBUTING.md](CONTRIBUTING.md)（分支命名、提交信息、本地验证命令、代码约定）。
