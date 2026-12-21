# Runic Star Altar：成型与端口模板（候选）

承接[首星路线和 Mekanism 第一项](atm10-87-lua-mainline.zh-CN.md)。本项固定 Modern Industrialization 2.5.14。以授权单人 NeoForge 世界中、角色视野内、批准为 station 的精确控制器为目标：

    local a = workshop.runic.altar(0, 64, 0)
    return a

- shape 是 MI 控制器报告的形成或未形成，不是 CraftAI 重扫区块，也没有强制重新匹配。
- ports 为 template_only 时，allowed 与 eligible_cells 来自**当前活跃模板**。同一个模板格可允许输入、输出、能量三个角色，只计一个格；这些不是已安装、匹配到此机器、通电或投料的端口。未知或不支持时数量为 -1。
- 不下探 MI 私有实时 matcher。MI 2.5.14 对已有实例公开 isShapeValid 和 getActiveShape、模板 hatchFlags 及其 values、HatchType.id；公开的 createShapeMatcher 会创建新对象，不能当活动匹配器。未确认已安装端口与该控制器的关联前，不能宣称现场端口接通。
- 原包模板看起来有 11 个允许端口的格，每格同样允许三类角色，作为静态验收参考，不写入运行常量。模板还含大量 noHatch 格；这些不计入口数量。新接口读授权/现存/在视线的精确方块，不读取其他站点、箱子、模板坐标或库存、不触发匹配，也不改变方块。
- 已过 17 锁定输入离线构建、实际 MineAI 0.1.4 Lua VM 与真实 SDK 数据往返，夹具覆盖未成型、未知/不支持的模板和同一格允许多角色。未跑游戏；MI 反射调用与 ATM10 实装仍待验。ATM10 的 .268 未从 CraftAI .267 编译证据推导。

## 两个可分开跑的最小游戏试件

1. **Mekanism RecipeManager**：.267 隔离单机只装锁定 MineAI、CraftAI、Mekanism 和必要依赖。建立临时世界，只授权指定陪伴角色，不调用真模型。Lua 读取默认 antimatter_pellet/from_gas。用此档内数据包在同一 recipe ID 配置不同的化学量和产量，实际重载成功后再读；最后禁用该数据包或做精确不存在的 ID 与非结晶配方的负例。每步留存服务端数据源、Lua 收据与世界 tick；不能直接把构建夹具响应当成游戏结果。若另证“真的结晶并领货”，再做供能、机器完成、机槽和背包差分，不与查询通过混算。
2. **MI Runic Star Altar**：.267 使用 MI 2.5.14 和明确版本的测试注册脚本建立临时控制器，或在已单独确认 .268 兼容后读取原包。只测控制器读数时，可用授权试件工装搭建或拆掉一块外壳，不把此工装当成自主建造。让 MI 正常自行更新后，在同一位置由 Lua 分别取未成型与成型读数，模板角色应独立不变；再用授权外坐标、阻挡视线与替换控制器作负例。匹配状态不等于已供电、合成完成，不应立刻驱动运输或消耗。只有真实世界 receipt 通过后再考虑已安装端口探针。
