# 参与贡献

感谢你愿意改进这个项目。下面是最小但必要的规则。

## 开发环境

| 工具 | 版本 |
|---|---|
| JDK | 17 |
| Android SDK | compileSdk 35 / build-tools 36.0.0 |
| Gradle | 9.3.1（用仓库自带 wrapper） |

```bash
git clone https://github.com/<your-name>/format-unlock.git
cd format-unlock
echo "sdk.dir=$ANDROID_SDK_ROOT" > local.properties

./gradlew :app:testArm64DebugUnitTest      # 单测
./gradlew :app:assembleArm64Release        # 出包
```

国内网络可加 `USE_MAVEN_MIRRORS=1` 走阿里云镜像。

**不要在仓库里提交**：`*.jks` / `*.keystore` / `keys.properties` / `local.properties` / `app/libs/*.aar` / `build/`。这些都已在 `.gitignore` 中，如果你发现它们被追踪，说明改坏了忽略规则。

## 提交前自检

1. `./gradlew :app:testArm64DebugUnitTest` 全绿 —— **解密核心的 8 个用例不能被你改动破坏**。
2. `./gradlew :app:assembleArm64Release` 成功。
3. 新增/修改的字符串放进 `app/src/main/res/values/strings.xml`，**不要硬编码中文到布局里**（`app/src/main/java/com/formatunlock/app/ui/BaseTaskFragment.kt` 里还有个 `"开始（N）"` 的硬编码，属于历史遗留，可顺手改）。
4. 新增的资源要能被 `aapt2` 解析（`./gradlew :app:processArm64ReleaseResources` 不报错）。

## 代码风格

- Kotlin，4 空格缩进，不加分号。
- 注释用中文，讲**为什么**而不是**做了什么**。
- UI 只用标准控件或 `LinearLayout` 派生类；**不要引入自定义 `onDraw` 的容器 View** —— v4 曾因为自绘面板在部分机型上渲染异常，整层被移除（见 git 历史）。
- 任务一律通过 `TaskHub` 提交，不要自己 `new Thread` / `Executors.newXxx`。
- 所有落盘走 `OutputSink.open(...)`，不要直接 `FileOutputStream` 到公共目录。

## 第三方依赖

新增依赖必须满足：

- 是 **GPL-3.0 兼容**许可（MIT / Apache-2.0 / BSD / ISC / MPL-2.0 / LGPL 可以；专有许可不行）。
- 同步更新 `LICENSES/THIRD-PARTY.md` 与 `app/src/main/assets/licenses/`（如果引入新的许可文本）。
- **不能引入任何需要联网的依赖**（本项目不声明 `INTERNET` 权限）。

## 解密算法改动

`app/src/main/java/com/formatunlock/app/unlock/` 下的实现是 [unlock-music](https://github.com/ix64/unlock-music) 的 Kotlin 移植。改动这部分时：

- 优先对照上游 TypeScript 源码，保持逐字节一致。
- 必须用 `app/src/test/resources/testdata/` 的官方夹具验证，不要只测合成数据。
- 新增格式请同时提交对应夹具与测试用例。

## 提交信息

```
<type>: <简短描述>

<可选正文：为什么这么改>
```

`type` 用 `feat` / `fix` / `refactor` / `perf` / `docs` / `build` / `chore`。

## 提交 Pull Request

1. Fork → 从 `main` 建分支（`feat/xxx`、`fix/xxx`）。
2. 一个 PR 只做一件事，避免混入无关格式化。
3. PR 描述里写清楚：改了什么、为什么、怎么验证的（截图/日志/测试输出）。
4. CI 必须绿（`Build APK` 工作流的 test 与 build 两个 job）。

## 许可

提交贡献即表示你同意以 **GPL-3.0-or-later** 授权你的改动。
