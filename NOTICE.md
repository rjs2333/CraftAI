# 来源与许可

ourscraft（原名 CraftAI）的原创附属源码沿用其模组元数据里的 **All Rights Reserved** 声明。公开项目意味着源码可查看；本仓没有为原创部分额外授予开放源代码许可证。第三方材料仍受各自许可约束。

- [MineAI / Numen 0.1.4](https://github.com/ailiujiarui/MineAI/releases/tag/v0.1.4-1.21.1)，作者 dwinovo；目标 NeoForge 1.21.1。上游源码许可和资源声明保留于 `licenses/mineai/`，其中包含 LGPL-3.0-only、GPL 补充文本、资产声明和内嵌 Lua API 的许可。这个仓库不捆绑 MineAI 本体、贴图、头像或改版 JAR。
- Minecraft 由 Mojang 提供，NeoForge 由其项目提供。它们是可选完整编译的外部依赖；原版客户端、素材、运行库和整合包均不纳入仓库。使用前请遵守各项目的条款。
- [Patchouli](https://github.com/VazkiiMods/Patchouli)（Vazkii）为可选的书籍阅读器。游戏在安装时使用其公开接口和书页格式显示[《我们的世界》](docs/world-guide.zh-CN.md)。书中图文和速查界面由本项目提供，玩家包不包含 Patchouli 本体或其素材。
- [Touhou Little Maid](https://github.com/TartaricAcid/TouhouLittleMaid) 是可选协作接口的上游项目。小队接力使用 1.5.0 的任务、背包与拾取事件。仓库不包含女仆模组代码或资源。
- [Applied Energistics 2](https://github.com/AppliedEnergistics/Applied-Energistics-2)、[Mekanism](https://github.com/mekanism/Mekanism) 与 [FTB Quests](https://github.com/FTBTeam/FTB-Quests) 分别提供可选的网络试算、工位读数和任务进度。见[机器体检](docs/checkup.zh-CN.md)与[进度教练](docs/coach.zh-CN.md)。相应依赖由玩家另行安装。
- **仅隔离测试**：[MCP Test](https://github.com/GreedyCraftNirvanaMC/mcptest-1.21.1/tree/9fdc123d115fcc2839de7c18797a5ea43e148a5a) 的客户端操作与等待代码改编自 GCTN Team 的固定提交 `9fdc123`。[原文件、修改和归属](qa/stall/mcptest/SOURCE.md)、[MIT 许可](qa/stall/mcptest/LICENSE)和[模板声明](qa/stall/mcptest/TEMPLATE_LICENSE.txt)保留在测试目录。只在 `reuse` 场景的测试 JAR 中编译这两份源文件，不进入玩家模组或桌宠扩展。
