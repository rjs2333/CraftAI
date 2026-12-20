# Wave 1：Ars 与 Occultism 同档实机门（仅隔离 QA）

本候选只新增 QA 文件。唯一父提交为 PR #9 产品 `f27fabd71c34bed4b0c867e3eb8d7326d34392d5`；完整构建 JAR 必须为 `de1ce41d71b9d62d73b4275307c62a2f159ff10eb4203fc5ac0421849b0c9442`。源码编译见证 SHA 固定 `1bc112a48c7c52b62c3ebf342f5176fb3cd19e94582dd0ab2099f50169800967`。两路原见证 Java 文件来自冻结点 Ars `56c3ff9a12b1f4a74e5af7327c309e49e8931914`、Occultism `9e05800d53931b8e5a4c7a0d630a32b853cb6ae9`，未修改模块代码。

## 唯一入口

仅 `rjs2333/CraftAI` 上 `qa/wave1-magic-shared-live` **首次新分支 push**（before 为空对象 / first attempt / 非删除）会运行。更新现存分支、PR、手动重复、其他库不会运行。若失败，先核查固定失败摘要，再独审新方案；不用删除重建分支来规避一轮门限。根代理负责是否发布；此文件不代表已推送或已启动。工作流权限仅 contents:read，无账户/API secrets、无上传或缓存；运行区只位于当次 GitHub runner 临时目录，退出清除。不提交或保存运行所用 mod / Minecraft / SDK / world 或原始日志。

## 冷启动输入

- 复用产品根 `ci/prepare-sdk-inputs.py`，对 Mojang 1.21.1、NeoForge 21.1.267 和 MineAI 0.1.4 的 17 个编译输入严格验 SHA；所用产品构建额外锁单一 JAR。运行时官方 profile 三元组和 `--fml.neoForgeVersion` 再校验。
- 六个魔法组附件 `upstream-downloads.tsv` 按确切 SHA `mod-inputs.tsv`：Ars [9924713](https://www.curseforge.com/minecraft/mc-mods/ars-nouveau/files/9924713)、Curios [9806453](https://www.curseforge.com/minecraft/mc-mods/curios/files/9806453)、GeckoLib [9939003](https://www.curseforge.com/minecraft/mc-mods/geckolib/files/9939003)、Occultism [10080419](https://www.curseforge.com/minecraft/mc-mods/occultism/files/10080419)、Modonomicon [10095804](https://www.curseforge.com/minecraft/mc-mods/modonomicon/files/10095804)、SmartBrainLib [7055149](https://www.curseforge.com/minecraft/mc-mods/smartbrainlib/files/7055149)。GeckoLib 使用发布页标注的 Curse Maven 坐标，已和同一官方 jar SHA 对上；其余用官方 CurseForge CDN。九个游戏目录 JAR 白名单精确复核，第三方包只下载、不转发。
- 沿一次实跑已收口的 thin 客户端路线：固定 [HeadlessMC 3.0.0-RC9](https://github.com/headlesshq/headlessmc/releases/tag/3.0.0-RC9) JAR，使用其文档限定的 headless CI/CD 测试能力，只在受控 Xvfb 中启动一个新空 profile。dry-run 仅解算官方 runtime，不算一次启动；真实启动命令只有一条。没有用户账户、没有密码、没有外部服务器、没有公开局域网、没有授权修改，不能用此模式进入普通用户游戏。真实启动环境只继承白名单变量，无 runner 或连接器凭据。

## 单档门槛

一个真正客户端、一个集成服、一个新创造超平坦世界、一个 owner/短名 MA、实际 UUID 绑定及共享真实 ToolDispatcher。授权阶段：Ars 原配方 / 复制组件拒答；Occultism 实验 native 物品声明 / 实体声明 / 不支持 / 缺失；交错访问实际未安装 IF 和 Productive Bees，必须回 `mod_unavailable` 而非无权；旧 `workshop.bag.lookup` 在已授权但全新无快照的档内回 `unknown`，且不写历史。随后一次原子撤权后分别对 Ars、Occultism 再读，必须返回不泄露。真实旁观对照来自两模块当前逻辑服的 recipe holder、身份、策略和库存。

关闭：显式保存一次，等待整个 client 正常退出；独立进程解析同档 NBT、伴随者 UUID、完整主背包槽项、终态撤权，并在读存档前后分别核 OS 文件锁已释放。通过才输出每条固定状态，不输出坐标、身份、运行路径、原始工具回执或日志。标为「薄客户端、声明读取」；并非完整 ATM10 8.7、自动施法、实际产出或正式桌宠。

本地只跑过固定编译、组合 SDK、冷下载校验、YAML/脚本和合成 NBT/实际 OS 文件锁正负对照。合成回执不是游戏见证。
