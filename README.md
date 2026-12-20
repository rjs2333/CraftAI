# CraftAI

CraftAI 是一个面向 MineAI / Numen 的 Minecraft 附属实验项目。这里是公开源码预览和自动测试入口，不是正式可安装发布。

目前包含工位观察、库存记录、短期学习反馈和可选女仆协作的源码。代码、编译回归和实际进游戏的验收彼此分开：自动测试通过不代表游戏交互、实机存档或模型自主任务已经验收。

## 快速测试

需要 Java 21 和 Python 3.11+。在项目根目录运行：

```sh
./check core
```

这是无需 Minecraft 和模型服务的核心回归，会编译纯逻辑并运行六套测试。不会启动游戏，也不会生成模组 JAR。GitHub Actions 在 Ubuntu 24.04 上运行同一条命令，不持有模型或部署密钥。

## 完整离线构建（可选）

安装依赖或试装游戏前请先阅读各自条款。完整构建需要你自己准备的合法依赖，文件相对路径和固定哈希见 `dependencies.sha256`；本仓不托管或分发这些二进制、存档和资源。

```sh
export CRAFTAI_INPUTS=/absolute/path/to/dependencies
./check
```

目标环境为 Minecraft 1.21.1、NeoForge 21.1.267、MineAI 0.1.4。完整入口是源码随附的历史测试入口，GitHub 当前不运行它，不自动发布或安装。模组 ID 沿用 `longlong_worksite_observer`。

开发中的 MineAI 修改版、自保联动、原生走位实验和证据不随这个首个源码快照发布。上游及本项目许可见 [NOTICE.md](NOTICE.md)。
