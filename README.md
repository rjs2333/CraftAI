# CraftAI

在 Minecraft 里用 MineAI / Numen 同伴备料时，玩家可以让同伴查看自己的背包，算出离目标数量还差多少，不必手动清点。想在游戏里试用，请从下方首装指南开始；开发者可直接跳到「快速测试」，用 `./check core` 验证核心逻辑，无需启动游戏。

> [第一次安装与连接桌宠](docs/first-install.zh-CN.md)：玩家操作说明。首装预览版已在全新 .268 单人档验收查配方、库存、World 连接与撤销。
>
> [游戏内同伴私聊与按键语音](docs/game-chat.zh-CN.md)：可改键私聊、准星箱子、正式任务停止、按住录音/转写预览，以及游戏内复用桌宠朗读。

> [NeoForge .268 只读工坊试装、回滚及实机证据](docs/read-only-workshop-neoforge-268.zh-CN.md)。旧 .267 不自动迁移，不能混装。

CraftAI 是一个面向 MineAI / Numen 的 Minecraft 附属实验项目。这里是公开源码预览和自动测试入口，不是正式可安装发布。

目前包含工位观察、库存记录、短期学习反馈和可选女仆协作的源码。代码、编译回归和实际进游戏的验收彼此分开：自动测试通过不代表游戏交互、实机存档或模型自主任务已经验收。

## 快速测试

需要 Java 21 和 Python 3.11+。在项目根目录运行：

```sh
./check core
```

这是无需 Minecraft 和模型服务的核心回归，会编译纯逻辑并运行核心测试。不会启动游戏，也不会生成模组 JAR。GitHub Actions 在 Ubuntu 24.04 上运行同一条命令，不持有模型或部署密钥。

## 备料缺口

`workshop.bag.gap("minecraft:iron_ingot", 32)` 只看已授权的 MineAI 主背包和快捷栏：实测持有 20 个会返回 `shortfall=12`；查不到时返回 `shortfall=-1`，不会把未知当作空包。它不移动物品、不读取箱子，且不拿历史计数充当当前数据。

## ATM10 主线与 Lua 适配（候选）

[查看首星依赖与第一项 Mekanism 适配](docs/atm10-87-lua-mainline.zh-CN.md)。各配方接口的离线和隔离实机证据分别记录，不是完整整合包通关。

## 完整离线构建（可选）

安装依赖或试装游戏前请先阅读各自条款。完整构建需要你自己准备的合法依赖，文件相对路径和固定哈希见 `dependencies.sha256`；本仓不托管或分发这些二进制、存档和资源。

```sh
export CRAFTAI_INPUTS=/absolute/path/to/dependencies
./check
```

目标环境为 Minecraft 1.21.1、NeoForge **21.1.268**、MineAI 0.1.4。[同机台证据规则](docs/learning-same-machine-evidence.zh-CN.md)随源码提供；合体 JAR 的离线回归和独立工坊 JAR 的实机结果[分别记录](docs/read-only-workshop-neoforge-268.zh-CN.md)。完整入口使用精确锁定依赖，普通 CI 编译和回归，不自动发布、安装或运行游戏。仍用 .267 的实例保留旧包与其独立构建。模组 ID 沿用 `longlong_worksite_observer`。

开发中的 MineAI 修改版、自保联动、原生走位实验和证据不随这个首个源码快照发布。上游及本项目许可见 [NOTICE.md](NOTICE.md)。

### ATM10 追加只读接口

- [AE2：已安装的处理样板](docs/ae2-processing-provider.zh-CN.md)，区分主产物、副产物与节点在线。
- [Mekanism：SPS 端口](docs/atm10-sps-port.zh-CN.md)，分清成型方向、进出料模式与内侧线圈。
- [EvilCraft：血液注入器和暗黑储罐](docs/atm10-evilcraft-blood.zh-CN.md)，读取现行配方、流体和注入状态。
- [Hostile Neural Networks：模拟室与战利品制造器](docs/atm10-hnn-machines.zh-CN.md)，区分计时、配置掉落与真实槽存。

四项在同一个 .268 单人测试档中通过真实 Lua 调用和独立关档读回；不是整个 ATM10 整合包通关验收。
