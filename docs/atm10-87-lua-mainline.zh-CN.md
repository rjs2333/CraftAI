# ATM10 8.7 首星路线与 Lua 适配顺序

范围：标准 ATM10 8.7、MC 1.21.1。原包运行器是 NeoForge 21.1.268。早期适配在 21.1.267 上验证；ourscraft 主线现已锁定 [21.1.268](read-only-workshop-neoforge-268.zh-CN.md)，各项实测仍以记录的环境为准。“主线”指生存档做出**第一颗** ATM Star，不等于全任务清单。顺序是开发验收顺序，不要求玩家按相同步骤跑所有模组。

## 由材料往回追

| 优先 | 模组 / 工艺 | 路线身份 | 先补的 Lua 缺口 |
|---|---|---|---|
| 1 | **Mekanism** | 首星的 Improbable Probability Device 需要反物质颗粒；Nexium Emitter 要 Mekanism 重力模块，部分祭坛端口用终极控制电路。化学结晶的默认路径不能替代当前世界实时结果。 | 已有机台朝向、接口、储能与化学储罐读取；补有效配方读数（本次）。后续再看合成班次、产线瓶颈；不自动接管反应堆。 |
| 2 | **Modern Industrialization（MI）+ Forbidden & Arcanus** | 最终机器是 Runic Star Altar。结构和控制器链绑定禁忌与奥秘材料；无需假定先打通全部 MI 科技树。Auto Forge 需要 Hephaestus Forge Tier 5；祭坛控制器原包脚本另连 Eternal Starlight、Ender IO、EvilCraft；端口还连 Actually Additions 和 Mekanism。 | 下一项：读祭坛精确控制器类型、是否成型、允许的端口；再读配方和能量阈值，不能依赖 GUI 图片或计划值。原装 [Hephaestus Forge 现场与仪式只读](atm10-hephaestus-forge.zh-CN.md) 已进 .268 单档验收，MI Auto Forge 的现场读口另验。 |
| 3 | **Allthemodium + Mystical Agriculture / Agradditions + 下界之星供应** | 首星要求合金、觉醒合金、Creative Essence 与压缩下界之星。工业先锋与 Productive Bees 在 Wither's Compass 还有指定部件/蜂巢输入；这不意味着大量下界之星只有一种农场解。 | [觉醒祭坛已在 .268 单档验收](atm10-mystical-awakening.zh-CN.md)，可按供台与精华容器核对缺口并读取现场产物；其他组件、压缩比与批量库存仍独立推进。 |
| 4 | **AE2 + 附属、PneumaticCraft、Powah** | 概率装置用 AE2 奇点及 PneumaticCraft 部件，Nexium 用氮晶发射器和 AE2 附属；AE2 量子环另进 Pulsating Black Hole。部分外壳/电机位有择一。 | 复用 MineAI 的 AE2 网况、合成回执与配置接口；现场处理样板用 [AE2 本地只读](ae2-processing-provider.zh-CN.md)。PneumaticCraft 先补压力和配方，Powah 先补 Energizing Orb 输入/能量/产物。 |
| 5 | **Oritech、EvilCraft、Occultism、Ars Nouveau 和其余指定工艺** | Oritech 有首星组件；EvilCraft 的血贯穿 Auto Forge 并直接进组件；Occultism、Apothic Enchanting、Productive Trees/Bees、暮色森林、Cataclysm 等连接 Dragon Soul 或 Oblivion Shard；Ars 的 Wither glyph 进 Wither's Compass，仪式设备亦连接 Runic Crucible。 | 各选一条真缺口：[EvilCraft 血量、配方与容器](atm10-evilcraft-blood.zh-CN.md)、仪式前置与验证、附魔/物品组件筛选。能用 FTB Quests、JEI、普通库存/交互完成的先复用。 |

- **Create 不是首星的独占门槛。** 普通 Patrick Star 同时有机械合成与祭坛配方；其他组件个别格位允许 Create 或 MI 的备选。选路后才验该路线的机器。
- **星碎片是复刻路线，不是绕过首星。** 同一祭坛另有碎片配方；自动化任务以已有 ATM Star Block 变异/授粉取得碎片，Mekanism 粉碎已有星也不会使其成为从零捷径。不能把两张配方合成一张依赖图。
- 任务文件也包含研究/奖励，有的任务可跳过或择一。门槛以生效配方与放置要求为准，不按任务章节数量打分。

## 第一项：Mekanism 化学结晶

MineAI 0.1.4 的 mekanism.machine.inspect 已能读机台状态；JEI 是客户端查询，FTB Quests 是任务进度。这里另加 MineAI Lua 的 workshop.mekanism.crystallizing(recipe_id)，只读当前逻辑服 RecipeManager 的指定 ID。它既不复写机台读取，也不承诺输出一定已在机器中。启用 ourscraft 的授权本地角色后：

    local r = workshop.mekanism.crystallizing('mekanism:processing/lategame/antimatter_pellet/from_gas')
    if r.status ~= 'effective_exact' then return {status = r.status} end
    return {chemical = r.chemical, input_per_operation = r.amount,
            output = r.item, output_per_operation = r.count, observed_tick = r.tick}

只接受明确单一化学物与普通物品产物。无 Mekanism、未找到配方、类型不对、输入标签或复杂组分、未授权/回放等都拒绝出具数值，不能把 -1 当 0。世界重载后重新调用，无跨 reload 缓存；另用原生机台接口确认储罐、插槽与供能，沿用常规权限和操作规则。

**验收边界：** Java 21 全量编译；使用 MineAI 0.1.4 原生 Lua VM + 真实 SDK catalog/参数/回执构造完成脚本往返。响应由测试夹具提供，已核对同 ID 输入量/产量变化与标签、缺失、溢出拒答。未启动 Minecraft，因此未证明原生游戏实体授权、NeoForge 注册、真实 Mekanism codec 或 ATM10 .268 客户端运行。下一轮以隔离 .267 轻量客户端从 MineAI Lua 发起：默认反物质配方 → 同 ID 修改量、重载后重新调用 → 移除配方或 Mekanism 后退回未知；不以 GUI 显示、源码值或单次成功返回代替实机验收。

## 可复核来源（均为 ATM10 8.7 包内定位）

- config/ftbquests/quests/chapters/{chapter_2_the_star,achapter_2r_6the_atm_star,mekanism_reactors}.snbt 及对应 lang/en_us/chapters/：首星、自动化与 Mekanism 任务。
- kubejs/server_scripts/modpack/att_items.js：逐个首星组件的配方和择一标识。
- kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js：首星、碎片复刻、觉醒合金与 Patrick Star。
- kubejs/server_scripts/modpack/runic_multis/controllers.js 及 kubejs/startup_scripts/Modern-Industrialization/multiblocks/runic_star_altar.js：控制器、端口和祭坛结构。旧 Modular Machinery 脚本同在目录，不能只见文件就当实装路线。
- kubejs/server_scripts/modpack/atm_star.js：Create 的 Patrick Star 替代配方，不是最终星配方。
- Mekanism-1.21.1-10.7.19.85.jar!/data/mekanism/recipe/processing/lategame/antimatter_pellet/from_gas.json：默认结晶确切输入/输出；实时查询仍以世界加载为准。
