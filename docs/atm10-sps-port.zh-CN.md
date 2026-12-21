# ATM10：Mekanism SPS 实际端口只读查询

标准 ATM10 8.7 的首星反物质路线经过 Mekanism SPS。普通机器的 mekanism.machine.inspect 和 workshop.mekanism_machine.sides 各自仍可用，但后者基于普通机台的 ISideConfiguration，不把 SPS 多方块端口当成普通机器。SPS 的外向面由它原生的成型阀表决定，不按玩家朝向或壳体形状推断。

    local p = workshop.mekanism_multiblock.sps_port(35, 73, 32)
    if p.status == "observed" then
      return "外侧 " .. p.outside_face
          .. " / 模式 " .. p.chemical_mode
          .. " / 线圈 " .. p.coil_state
    end
    return p.status  -- “未知 / 不可读 / 未成型”都不是空库存

| 字段 | 含义 |
|---|---|
| status / formation | observed（核实端口），unformed（原生未成型），partial（已成型但缺当前这个阀或字段），unavailable 等（不可见、撤权、缺模组或接口不可用）；不混为 0。 |
| outside_face | 当前端口所在的原生成型结构对外世界方向，可能含上/下；不是正面、左面之类相对方向。缺或重复本阀不猜。 |
| chemical_mode / chemical_auto_eject | 原生的输入/输出配置。输出模式允许自动外排这条逻辑；不保证邻居接通、实际流动或另一类手动能力被禁止。 |
| declared_feedstock / declared_product | 成型 SPS 原生声明的游戏化学物品 polonium／antimatter 的注册 ID，不是当前存量、产量或生产成功。 |
| coil_state | 这一个端口是否由成型过程登记了对应内侧线圈；linked 不会被解释为有电、正在生产或电缆可接。 |
| tick / write_policy | 一次逻辑服读取的刻与只读标记。不可核实时刻 -1。 |

只有已授权、可见、近旁、准确坐标且原生安全检查允许主人与同伴访问的 mekanism:sps_port 可读；其它端口坐标、库存、连接和写口不输出。本适配不发起化学、能量或物品传输。

## 已通过的 .268 同档测试场景

在现有 .268 验收档空区摆标准 7×7×7 Mekanism SPS（可读 ATM10 原装 Ponder 的成型图）。测试最小角可设 **(32,70,32)**：A **(35,73,32)** 是北面中央原生 port；B **(38,73,35)** 是东面中央 port；只给 A 内侧 **(35,73,33)** 放一颗原装 Supercharged Coil。其它构件走原版成型验证，不从 Lua 填外向面或写假数据；可在其他用例收尾后复用同一世界，保持机器和观察者之间可见。

1. **未成型**：先故意缺一必要壳块，在 A 可见且加入工坊 station 授权时查 A。应 unformed、方向空、模式和线圈 unknown，不能显示可接料。
2. **成型并区分实际端口**：补壳块，待原生稳定成型；A 为输入模式，B 用原装操作切到输出模式。从各自外侧靠近并真实调用 Lua；A north/input_mode/disabled/linked、B east/output_mode/enabled/not_linked。对同一个 B 原装回切输入模式，应只改变模式/外排，不改变东面或线圈字段。无需通电，不需要真的生产游戏物品。
3. **拆除后重新读取**：拆必要壳块但保留 A/B 方块。待原生重新判定后，A 必须退回 unformed，之前外向/线圈不可复用。
4. **撤权**：保留可见 A 并撤去 A 的工坊 station 授权（或令原生安全拒绝两者之一）；应 unavailable，没有 block、方向、库存或刻。记录原生形态、逐次 Lua 回执及同档退出；别将外排字段当真实输送。

原始接口依据：[Mekanism 10.7.19.85 SPS 端口实现](https://github.com/mekanism/Mekanism/blob/v1.21.1-10.7.19.85/src/main/java/mekanism/common/tile/multiblock/TileEntitySPSPort.java)、[原生 SPS 成型校验与线圈](https://github.com/mekanism/Mekanism/blob/v1.21.1-10.7.19.85/src/main/java/mekanism/common/content/sps/SPSValidator.java)、[ATM10 官方 Ponder 文本](https://github.com/AllTheMods/ATM-10/blob/main/kubejs/assets/kubejs/lang/en_us.json)。边界：Minecraft 1.21.1 / NeoForge 21.1.268 / MineAI 0.1.4，目标 Mekanism 分发版本 10.7.19.85（FML 元数据为 10.7.19）。以上四阶段已在同一 .268 轻量单人测试档通过真实 Lua 和独立保存读回；这是 SPS 端口读数，不证明反物质已经生产，也不等于完整 ATM10 验收。
