<!--
PR 标题请用一句话说清"做了什么"，不要写文件名列表。
一个 PR 只做一件事；顺手的重构/格式化请拆成单独的 PR。
-->

## 变更内容

<!-- 这个 PR 解决了什么？为什么现在做？ -->

-

## 关联

- Issue / 需求：
- 相关模块：<!-- 匹配 MatchManager/MatchmakerService · 配装 LoadoutService/LoadoutScreen · 改枪 refit/* · 靶场 RangeService · HUD · 特殊装备 EquipmentRules/SpecialEquipmentService -->

## 验证方式

<!-- 至少写清"怎么证明它生效了"，最好附日志关键行或截图 -->

- [ ] `gradle build` 通过
- [ ] `gradle :core:test` 通过（纯逻辑改动必做）
- [ ] 客户端实机验证：<!-- 主菜单 → 配装 → 改枪台 → 靶场 → 匹配进服 -->
- [ ] 服务端验证：`runServer` + `HHFPS_SELFTEST=true`（涉及对局/计分时）

关键日志 / 截图：

```

```

## 影响面

- [ ] 主菜单 / 配对流程
- [ ] 配装 / 改枪（TaCZ 改枪台、方案、改枪码）
- [ ] 靶场
- [ ] 对局规则 / HUD / 雷达
- [ ] 特殊装备数值
- [ ] 仅有内部重构，无行为变化

## 自检清单

- [ ] 纯逻辑（数值/判定/编解码）放在 `core/src/main/kotlin`，并补了 `core/src/test` 单测
- [ ] 所有 TaCZ / 第三方 mod 调用都在 `ModList.isLoaded(...)` 守卫后，缺失时不会崩
- [ ] 新增/修改的 mixin 写明 `require` / `remap` 策略，并说明失败时的降级行为
- [ ] 没有新增运行时依赖，也没有把 kotlin-stdlib 打进 jar
- [ ] 文档同步：`README.md`、`docs/roadmap.md`、`docs/known-issues.md`（行为或限制有变化时）
- [ ] 提交信息说明了**为什么**这么改，而不只是改了什么

<!-- 已知取舍 / 后续待办 -->

## 备注

-

---

[![](https://img.shields.io/badge/powered_by-dsh-4D6BFE?style=flat-square&logo=deepseek&logoColor=white)](https://github.com/deepseek-ai/deepseek-harness)
