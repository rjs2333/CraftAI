# ATM10 8.7：读取压力室当前有效配方

    local r = workshop.pneumatic.pressure_recipe("pneumaticcraft:pressure_chamber/compressed_iron_ingot")
    if r.status ~= "effective_exact" then return r.status end
    return {pressure_required = r.required_bar, needs = r.inputs, recipe_outputs = r.outputs}

这是配方门槛，不是实际槽位、已供压力、开工状态或收货。这条接口只看已授权伴随者所在逻辑服的当前 RecipeManager；不搜附近区块、不动机台、不导入外部 Wiki 数字、不记录库存、拒绝重放。输入保留 item 与 tag 的区别，不把一个标签简化成某个固定物品，也不保证标签当前有可用成员。只接受固定压力实现、每行一个原生选择项、和没有修改组件的普通产物。动态压力、复合选择器、缺号、模组缺失或版本不符均拒绝给数；-1 不是零。

## 原包依据

标准 ATM10 8.7 的概率装置要求 PneumaticCraft Aerial Interface；正式 PneumaticCraft 8.2.24（官方文件 9363728）中，其压力室外壳/强化砖/强化石回溯到压缩铁。标准固定配方 pneumaticcraft:pressure_chamber/compressed_iron_ingot 的默认定义是 1 个 c:ingots/iron 标签成员、2.0 bar、产出 1 个压缩铁锭。压力及数量以当前加载为准。

官方普通实现 PressureChamberRecipeImpl 的 getPressure 和 getCraftingPressure 都返回同一个 pressureRequired，getInputs/getOutputs 给出声明的有效输入/产物。已有 AE2 的网络观察、合成状态和样板工具继续直接复用；不重做网络，也不把压力室规则混入无线或桌宠逻辑。

## 验收安排

Java 21/.267 固定依赖离线全构建；真实 MineAI 0.1.4 Lua VM 及 SDK 编解码测试，使用两个同 ID 不同门槛与数量的合成响应和一个缺失响应。它只证明 API 合同，不声称真实 reload、模组对象或实际游戏已通过。

下一次薄客户端可用同一超平坦创造档：正式 PneumaticCraft 8.2.24 本身只要求 Minecraft 与 NeoForge，Patchouli/JEI/EMI 可省，尽量合用后续一轮。经实际 MineAI ToolDispatcher 先读取原定义，与逻辑服 public getPressure/getInputs/getOutputs 独立对账；在同一新档以受控 datapack 修改确切同 ID（例如 3.25 bar、1→2 或 2→3），真实等待 reload 完成并证实 RecipeHolder.value 已换后原脚本再次读；再读不存在和另一类型 ID 拒答。无需搭机器、联网模型或重复开关；闭档并发出最小固定回执。真实机台压力、实际物品流、.268 全包是后续不同验收项。
