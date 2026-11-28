## 这个 PR 做了什么

<!-- 一句话说明 -->

## 类型

- [ ] 新功能（feat）
- [ ] 修复（fix）
- [ ] 重构 / 性能（refactor / perf）
- [ ] 文档（docs）
- [ ] 构建 / CI（build / chore）

## 改了哪些地方

<!-- 列出主要文件，例如 app/src/main/java/com/formatunlock/app/ui/Chips.kt -->

## 为什么这么改

<!-- 描述痛点或背景，而不是复述 diff -->

## 怎么验证的

<!-- 勾选并补充 -->
- [ ] `./gradlew :app:testArm64DebugUnitTest` 全绿（8 个用例）
- [ ] `./gradlew :app:assembleArm64Release` 成功
- [ ] 真机/模拟器上手动验证过（机型 + 系统版本：）

补充说明：

## 自查清单

- [ ] 没有提交 `*.jks` / `keys.properties` / `local.properties` / `app/libs/*.aar`
- [ ] 新增字符串放在 `res/values/strings.xml`，没有硬编码中文
- [ ] 新增依赖是 GPL-3.0 兼容许可，且不需要联网
- [ ] 如果改动了解密核心，同步更新了 `app/src/test/resources/testdata/` 夹具与测试
- [ ] 如果新增第三方组件，更新了 `LICENSES/THIRD-PARTY.md`
- [ ] 没有引入自定义 `onDraw` 的容器 View

## 关联 Issue

<!-- Closes #123 -->
