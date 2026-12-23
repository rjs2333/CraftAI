# 第一次用 CraftAI

**先装游戏模组；想让桌宠一起玩，再装 World。** 不需要编译，也不用先填模型 Key 才能开始试玩。

## 只装游戏模组

1. 在启动器里选一个测试实例：Minecraft **1.21.1**、Java **21**、NeoForge **21.1.268**。如果已有 ATM10 实例，请先核对版本，不要把旧的 .267 CraftAI 混进去。
2. 从 [MineAI 官方发布页](https://github.com/ailiujiarui/MineAI/releases/tag/v0.1.4-1.21.1)下载 0.1.4 的 **NeoForge** 版，再把本次下载的 **CraftAI .jar** 放入同一实例的 `mods`。已有 CraftAI 时先把旧 JAR 移到 `mods` 外备份，目录内只保留一份。不用解压 JAR。
3. 启动游戏，在「模组」列表确认 CraftAI 与 MineAI 均已加载。先在新建的创造模式世界输入 `/craftai recipe minecraft:crafting_table` 查工作台配方，或 `/craftai bag minecraft:iron_ingot 32` 看你自己的背包离 32 个铁锭还差多少。这两条不需要创建同伴、授权机器或填写模型 Key。需要桌宠时再按 MineAI 的说明创建同伴，并在游戏内配置里打开你需要的功能。

## 加入桌宠（可选）

1. 用支持 **Cortico World API 6** 的 Coopanion（设置入口按 **0.2.28** 核对）。解压同次下载的 **CraftAI-World .zip**，在「World 扩展 → 扩展市场 → 手动安装 → 本地」选含 `package.json` 的 `CraftAI-World` 文件夹，按宿主提示安装并启用。不要直接选择 ZIP。
2. 进入本机单人档，在 MineAI 启用「外接大脑」。准星对着自己的同伴，输入 `/craftai connect`。再到「CraftAI World → 连接游戏」，点「从 MineAI 本机配置导入」，选择该实例的 `config/numen/mcp_server.json`，确认同一位同伴。无需把游戏端口放到公网，也不用手抄令牌。
3. 桌面聊天问「你自己背包的铁锭凑到 32 个还差多少？」。这次查看的是**同伴**的背包，和游戏里的 `/craftai bag` 不同。首次连接默认只读。想试跟随时，在游戏里输入 `/craftai allow-follow`，再在桌宠对话里说「跟我来」或「停下」；`/craftai disallow-follow` 关闭跟随，不影响查包。交货时可通过 `/craftai allow-delivery` 启用给实际选定的普通箱子交货，`/craftai disallow-delivery` 撤销该许可。
4. 当前存档保存已选同伴以及你明确启用的跟随、交货状态。退出再进入同一存档和维度后，原主人与原同伴加载完成时自动恢复游戏侧连接；不会自动重放上一条命令。切换到未连接过的存档仍需首次连接。`/craftai disconnect` 清除当前存档保存的连接，之后不会自动恢复；从旧版本升级后，因旧版只在内存记录连接，需按第 2 步配对一次并重新选择所需许可。

桌宠沿用 Coopanion 已选的模型，不必在 World 再填一份 Key。填自己的 API 地址、模型 ID 和 Key，去 Coopanion「高级模式 → 模型连接」；验证供应商是否接通，去「开始 → 已连接的模型 → 测试连接」。游戏连通和模型连通是两回事：一个失败，不需要两个都重配。

## 退回旧版

退出游戏，恢复备份的 JAR，确认 `mods` 中没有重复的 CraftAI。桌宠侧可以先关掉 World 扩展，它不会替你删游戏存档；如需回到旧版扩展，重装原来的包并还原扩展配置备份。正式存档升级前先备份。

下载目录的 `versions.json` 记录两件组件各自的版本和源码提交。`SHA256SUMS.txt` 可用于排查下载损坏，不需要玩家手填指纹。
