# 贡献与协作流程

本项目是一个 Minecraft 1.21.1 NeoForge + Kotlin 的 FPS 玩法 mod（`hhfps`）。下面是提交改动时必须遵守的流程，`main` 视为**随时可发版**的分支。

## 分支与 PR

- **不直接往 `main` 推**。每个功能 / 修复批次开一个分支，合并通过 PR 完成。
- 分支命名：
  - `feat/<短横线描述>`：新功能，例如 `feat/lobby-3d-background`
  - `fix/<短横线描述>`：缺陷修复，例如 `fix/refit-empty-attachments`
  - `docs/<短横线描述>`、`chore/<短横线描述>`：文档与杂务
- **一个 PR 只做一件事**；一个 PR 里可以有多个提交（原子提交优先）。
- PR 正文由 [`.github/PULL_REQUEST_TEMPLATE.md`](.github/PULL_REQUEST_TEMPLATE.md) 自动带出，必须如实勾选：验证方式、影响面、自检清单。
- PR 由维护者 review 后合并（默认 squash，保持 `main` 线性）。

## 提交信息

一句话说清**做了什么、为什么**，不写文件名清单。约定前缀：

```
feat: 主菜单改为本地大厅世界，人物站在场景中央
fix: 带配件的枪构建失败（TaCZ 要求传入 HolderLookup.Provider）
docs: 补充特殊装备完成度对照表
chore: 添加 PR 模板
```

## 本地验证（开 PR 前必须跑）

```bash
GRADLE_BIN=$(ls -d ~/.gradle/wrapper/dists/gradle-8.14.5-bin/*/gradle-8.14.5/bin/gradle)

# 1) 全量构建（含 Java mixin 编译）——必须通过
"$GRADLE_BIN" --no-daemon --console=plain build

# 2) 纯逻辑单测（改动 core/ 时必跑）
"$GRADLE_BIN" --no-daemon --console=plain :core:test

# 3) 服务端自检（涉及对局/计分/发枪时）
HHFPS_SELFTEST=true "$GRADLE_BIN" --no-daemon --console=plain runServer
```

> 注意：**服务端在跑的时候不要并行执行 `gradle build`**，两者共用 `build/` 输出目录会互相踩。

客户端实机链路：主菜单 → 配装台 → TACZ 改枪台 → 靶场 → 匹配进服。开 PR 时贴关键日志行或截图。

## 代码约定

- **纯逻辑放 `core/src/main/kotlin`**（数值、判定、编解码），并在 `core/src/test/kotlin` 补单测；服务端/客户端只做接线。
- **第三方 mod（TaCZ 等）调用必须守卫**：`ModList.get().isLoaded("tacz")`，且把引用类隔离在单独对象里，保证缺失时不会 `NoClassDefFoundError`。
- **Mixin**：写明 `require` / `remap` 策略与失败降级行为；只注入目标类**自己声明**的方法（例如 `getInventory()` 在 `Player` 上，`getMainHandItem()` 在 `LivingEntity` 上）；`@Inject` 的参数描述符必须与目标方法完全一致，否则会在启动时 FATAL。
- **不新增运行时依赖**；kotlin-stdlib 不进 jar（由 kotlinforforge 提供）。
- 行为或限制变化时同步文档：`README.md`、`docs/roadmap.md`、`docs/known-issues.md`。

## 目录速览

| 路径 | 作用 |
| --- | --- |
| `core/src/main/kotlin/com/hhfps/core` | 纯逻辑与数值（无 Minecraft 依赖，可单测） |
| `src/main/kotlin/com/hhfps/common` | 服务端权威逻辑：匹配、配装、靶场、进度、特殊装备 |
| `src/main/kotlin/com/hhfps/client` | 客户端界面、HUD、改枪台注入、大厅世界 |
| `src/main/java/com/hhfps/mixin` | Mixin（Java），配置见 `src/main/resources/hhfps.mixins.json` |
| `tools/` | 资源/目录生成脚本 |
| `docs/` | 路线图、决策记录、已知问题、架构说明 |
