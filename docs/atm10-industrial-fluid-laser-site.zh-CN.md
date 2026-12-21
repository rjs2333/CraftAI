# 流体激光：连到这台了吗，罐里真有东西吗？

使用 **workshop.industrial.fluid_laser_site** 查询一组已经批准且可见的原生流体基座和激光钻头。它不替代 **fluid_laser_recipe**：前者读眼前两台方块（实际罐量），后者读 RecipeManager（配方声明）。旧实机 50637511662 验过以太气体/熔岩声明和权限反例，不是入罐证据。

- ATM10 8.7 清单固定 [Industrial Foregoing 266515/9917947](https://www.curseforge.com/minecraft/mc-mods/industrial-foregoing/files/9917947) 1.21-3.6.40，SHA256 cc1295e726fab8bc532e9e0a67c3c81b4d573f942158e723bc814114564f4f66；[Titanium 287342/9917135](https://www.curseforge.com/minecraft/mc-mods/titanium/files/9917135) 4.0.57，SHA256 8a0ef19c0e1aac80dc7628f60e8fa699fd859ef04e7e9e7890d66bb078a50a6c。薄档目标 Minecraft 1.21.1 / NeoForge 21.1.268 / MineAI 0.1.4。
- 基座方块是 industrialforegoing:fluid_laser_base；钻头方块是 industrialforegoing:laser_drill。两处都要登记成同一隔离档的可信 Observer station，并由同一主人/伙伴、同维度、范围及视线现查所覆盖。只读逻辑服，无额外鉴权、无泛扫或跨区块寻找。
- 返回 connection 的 latched_to_this_base / no_target / not_this_base 来自钻头原生缓存目标。它会滞后，且不代表正在钻；如果连到别处，不回传那台机器的坐标、种类或库存。
- head_energy_for_operation 只是原生 hasEnergy 对当前一次钻头操作费用的判断，不代表红石允许、放了正确镜片、满足基座采掘深度/生态/维度或附近实体合适。镜片、基础进度和当前费用各自是观察；此读取不触发、迁移、重找目标，不模拟任意实体满足与否。
- output_fluid、output_mb、output_capacity_mb 读基座实际命名 output 组件，不用外部能力中可能遮蔽的侧面，不读 RecipeManager 猜。observed 的 0 是空罐；不可用时 -1 表示未知。两个样本间的 mB 增量只是状态变化，除非宿主能独立排除注入/排出/换机，否则不归因给进度条、某个钻头或 AI。

## 同档小验收

新隔离档中放置一台基座及同轴两格外的钻头，另一批准钻头朝反向或尚未找到目标。用真正的 MineAI ToolDispatcher 执行以下 Lua；坐标替换成该档的可信许可值：

    local recipe = workshop.industrial.fluid_laser_recipe('industrialforegoing:laser_drill_fluid/lava')
    local machine = workshop.industrial.fluid_laser_site(8,12,-3,10,12,-3)
    return {recipe=recipe, actual=machine}

1. 先读空罐（0 mB）、无镜片和低于费用的钻头。即使 recipe 已知，actual 仍是原生状态。对照钻头如果未锁定这台，不回报外部坐标。
2. 原版熔岩正例：同一隔离存档进入下界，基座放在原配方深度 5–20（示例 Y=12），插入 **industrialforegoing:orange_laser_lens**，只给正确方向的钻头供电。若合并的超平坦主试档不便切维度，使用一份明确标注、单独锁定的 QA-only Overworld fluid laser recipe 来检验真实原生进罐，不把它叫原版熔岩配方测试。
3. 等游戏自然 tick；记录同档同基座，独立观察钻头缓存目标、基座进度和真实罐从 0 增长。试件禁止人工填罐、外接流体管道和工作期间换基座；原版熔岩配置下首次应实际增长 100 mB。不要把独立 recipe 的 100 mB 值单独计为生产证明。
4. 移除钻头许可而保留基座许可，原查询应 unavailable 并不给出任何一端的库存；可另确认独立配方查询仍不变。最后正常关档并独立核对同一保存中的机器与罐量（不得上传存档原件）。

**实际验证：** 在 Minecraft 1.21.1 / NeoForge 21.1.268 的新超平坦单人测试档，零库存、空罐起步；原装钻头锁定基座并自然推进，真实 Lua 首次看到 137 mB 水，撤回钻头许可后读取被拒，独立关档读回同一罐 137 mB。用的是仅限试件的 Overworld 水配方，不是 ATM10 默认熔岩或乙太气配方；未验证完整整合包、原版下界产出或自动接线。
