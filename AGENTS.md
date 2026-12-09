# 仓库级开发与发版规范

## 平台范围默认约束（重要）

1. **默认仅更新 Android 端（`app/`）**
   - 后续功能迭代、Bug 修复、UI 调整、单元测试及发版构建，默认**只针对 Android 端**执行。
   - **除非用户主动、明确要求“必须更新 iOS 端”**，否则禁止主动修改 `ios/` 目录下的任何文件（即使新需求涉及功能或设置项新增）。
   - 若涉及跨端 `.klbk` 备份或设置结构扩展，Android 端需保持向后兼容与安全默认值（缺省字段安全回退），无需同步改动 `ios/`。

2. **GitHub Actions 发版工作流规则（`.github/workflows/android-build.yml`）**
   - 常规 `push`、`pull_request` 及默认 `workflow_dispatch` 触发的 CI 流程 **默认仅执行 Android 单元测试、Release APK 构建与 GitHub Release 发布**，自动跳过 `ios` Job（不占用 `macos-latest` 节点）。
   - **仅当用户明确要求同时更新 iOS 端时**，才在修改与核对 `ios/project.yml` 版本及代码后通过以下任一方式显式开启 iOS 构建：
     1. 在提交信息（commit message）中包含 `[build ios]`（大小写不敏感）；
     2. 在 GitHub Actions 手动触发 `workflow_dispatch` 时将输入参数 `build_ios` 设为 `true`。
   - 仅做 CI 校验但不发布新版本 Tag 时，提交信息可附带 `[skip release]`。
