# 安全策略

## 支持的版本

只有**最新 release** 会收到安全修复。请升级到最新版本后再报告问题。

| 版本 | 支持 |
|---|---|
| 最新 release | ✅ |
| 旧版本 | ❌ |

## 报告漏洞

**请不要在公开 Issue 里披露安全问题。**

通过 GitHub 的 [Private vulnerability reporting](https://docs.github.com/en/code-security/security-advisories/guidance-on-reporting-and-writing-information-about-vulnerabilities/privately-reporting-a-security-vulnerability) 提交（仓库 Security 标签页 → Report a vulnerability），或直接邮件联系维护者。

请在报告里给出：

- 影响版本与 ABI
- 复现步骤（能稳定复现的最小输入）
- 影响范围：是本地数据泄露、越权写入、还是仅崩溃
- 如果有 PoC 文件，说明其格式与大小即可，**不要上传真实受版权保护的音频**

## 处理流程

| 阶段 | 时限 |
|---|---|
| 确认收到 | 7 天内 |
| 初步评估 | 14 天内 |
| 修复并发布 | 视严重程度，通常 30 天内 |

修复发布后会在 release notes 里致谢报告者（除非你要求匿名）。

## 范围说明

本项目**不声明 `INTERNET` 权限**，所有处理都在本机完成，因此以下类别不视为漏洞：

- 「APP 会上传文件」——不会，没有网络权限
- 「输出文件可被其他应用读取」——用户主动选择公共目录时属于设计行为
- 需要 `root` 或已解锁设备的本地提权

以下**属于**漏洞范围：

- 恶意构造的 `.ncm` / `.qmc` / `.kgm` / 图片 / 媒体文件导致越界读写或任意代码执行
- SAF 输出目录的路径穿越，写出到用户未授权的目录
- 解密核心的内存安全问题（虽然纯 Kotlin 无裸指针，但整数溢出的长度计算可能造成超大内存分配）
