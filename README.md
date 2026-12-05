# HHFPS — COD 风格 FPS 核心玩法模组

Minecraft **1.21.1** · **NeoForge 21.1.x** · **Kotlin 2.4.21**（Kotlin for Forge 5.13.0）

> 当前阶段：**P0 工程骨架**（`./gradlew build` 通过后进入 P1 匹配/对局）。

## 版本矩阵（锁定）

| 组件 | 版本 |
|---|---|
| Minecraft | 1.21.1 |
| NeoForge | 21.1.268 |
| JDK | 21 |
| Kotlin / KFF | 2.4.21 / kotlinforforge 5.13.0 |
| TaCZ | 1.21.1-1.2.0-hotfix（正式版） |
| LesRaisins Tactical Equipements | 0.4.4（TACZ 官方附属） |
| TaCZ Tweaks | 3.0.0-alpha.12+1.21.1-neoforge（alpha） |
| TacZ: Caliber Ammo | 0.5.1（CurseForge） |
| YACL | 3.8.2+1.21.1-neoforge（Tweaks 前置） |
| ParCool | 1.21.1-4.0.2.0（需 Curios） |
| Xaero's Minimap | 26.6.0（client） |
| Plasmo Voice | 2.1.17（NeoForge） |

## 模块结构

- `:core` — 纯 Kotlin 玩法数学（无 Minecraft 导入），**可离线构建/测试**：`./gradlew :core:test`
- `:mod`（根工程）— NeoForge 模组本体，依赖 `:core`，构建需要能访问 `maven.neoforged.net`（见 docs/known-issues.md）

## 快速开始

```bash
# 终端 1（需要 JDK 21；首次会下载 NeoForge userdev，较慢）
./gradlew runServer
./gradlew runClient

# 构建发布 jar（build/libs/hhfps-0.1.0.jar）
./gradlew build
```

终端用户环境：把 `hhfps-0.1.0.jar` 与 **kotlinforforge 5.13.0** 一起放进 `mods/`；TACZ/ParCool/Xaero/PV 按 `docs/decisions.md` 的版本矩阵安装。

## 目录

```
docs/
  decisions.md   已拍板的设计决策 + 默认值 + 溢出/安全红线
  architecture.md 模块/包结构、运行流程、第三方集成与 Mixin 计划
  schemas.md     地图 metadata、改枪码、DB、网络包、配置、属性
  roadmap.md     P0–P6 分阶段交付与验收
src/main/kotlin/com/hhfps/   源码（入口/配置/属性/网络）
src/main/resources/          mods.toml / mixins / 语言文件
```

## 状态与下一步

- [x] P0：Gradle + Kotlin 骨架、配置、属性注册、网络通道骨架（build ✅ / :core 26 test ✅ / runServer 启动 ✅）
- [ ] P1：匹配/队列 → 维度池 → 结构装配 → TDM 主循环（无 GUI）→ GUI/组队/bot
- [ ] P2：装备槽 + 改枪码（TACZ API）
- [ ] P3：智能重生 + 服务端雷达裁剪 + 共享标记
- [ ] P4：枪械等级/段位/成就 + 队内语音（PV）
- [ ] P5：11 件特殊装备
- [ ] P6：压测、反作弊审查、版本矩阵 CI

细节与待确认项见 `docs/decisions.md` §3。
