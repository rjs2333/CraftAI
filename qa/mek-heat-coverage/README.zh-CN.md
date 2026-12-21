# Mekanism 六面扩展验收：热端口不等于热流

**新覆盖候选：量子传送装置的 HEAT 和电阻加热器的不支持边界。现状是精确 .268 离线编译完成，合档源码已接入，实机尚未启动。** 不改 CraftAI 产品，没有配置器写入口。可并入下一次共用新档，不单独重启已验富集室。

原装 Mekanism 10.7.19.85（004dbc9f…）的 ItemBlockQuantumEntangloporter 默认物品组件给六面 HEAT 配置原生 INPUT_OUTPUT，但 HeatProxy 的 native flags 是 input=true/output=false。不能根据模式名编造可输出热；六面声明也不是已连通。本模块在独立逻辑服用 hasFrequency 核实未绑定，不读取频道名、远端、存量、温度或热流。真实 Resistive Heater 有 HEAT capability，却不实现 ISideConfiguration，故同 Lua 入口必须明确 unsupported_machine，不拼凑六面矩阵。

## 一个实际档，三个依次核验

1. **mek_heat_quantum_unbound**：正常原装 BlockItem.place，朝 WEST。Lua 经真实 ToolDispatcher 调 workshop.mekanism_machine.sides，全六面及五资源对账。HEAT 原装 input_output/enabled，结构允许输入、不允许输出，仍无频道。不宣称温度、连通或产出。
2. **mek_heat_heater_unsupported**：同档另一块电阻加热器；原生 HEAT capability 至少一面存在，API 返回 unsupported_machine、零通道，隐藏方块/方向/tick；不设温、不添加线或能源。
3. **mek_heat_scope_denied**：同一对方块和实际伙伴，保持原生权限，只关 CraftAI enabled。必须 unavailable、空详情。不假称原版权限收回。一个档保存，独立 closeout 再验 Anvil 五资源与未绑定；原有共享层核同伙伴 NBT、世界锁和实际退出码。

## 共用 .268 runner 接线合同（已接入候选，未启动工作流）

- 追加两个 Java 源和 heat-closeout.py，不增加 MOD。固定 Minecraft 1.21.1 / NeoForge 21.1.268 / MineAI 0.1.4 / Mekanism .85，产品不改。
- JVM 仅临时档启用 -Dcraftai.live.mek_heat_fixture=true。同一个在线创造主人与伙伴、新超平坦无命令非 LAN、核新世界 nonce 及目录。原装放置前复用共用停泊把真实伙伴移出两个机位。旧富集室若保留 (1,0,2)，可先检查 (2,0,-1)/(-2,0,1)，由 coordinator 确认未占、地面、实际射线和用户/同伴读距再用。不在正式档调用。
- Room=MekHeatCases.stage(level,owner,body,quantum,heater)。每阶段固定方块实体和资源 epoch。MekHeatCases.policySites(room) 恰好两个明确授权；先 enabled=true 两次，再 enabled=false。场景 stage 不换权限、不写 NBT、不触发 UI。runner 每批的配置重写采用原有原子置换和新代回执。
- 调用合同：prepare(room,case,level,body) → call(ticket) + sink(ticket,received) → verify(ticket,level,body,receipt)。call 在客户端核已绑定，verify 在逻辑服对账。保存前私下存 MekHeatCases.saveRows，联同共享 case tick、真实 save 和释放锁；闭档调用 heat-closeout.py 的 verify_results 和 verify_native，复用 get_chunk / named_block / not_locked。调用者公开输出只用固定阶段码，不把原 rows、异常、频道、位置或 UUID 印到 Actions。
- 与其他用例同档时，先所有正向，再统一撤权。别的模组拒读不能算作 HEAT 本案。未经根确认不启动，不复用旧首推。

离线：Java 21 执行 compile-only.py，输入已冻结 .268 SDK（17 项）、原装 .85 JAR、一个不存在的输出目录。只编译并运行纯 receipt parser。test-closeout.py 是已解码结构的合成控制，不计为实际存档；实机独立重读由公共 Anvil 解码器承担。

历史更新：独立工坊八案已在 50704362699 实机通过。本合体 QA 重用同一热侧见证，不把旧产品结果当本次合体结果；合体候选的启动门和验收范围见上一级 workshop-268-live/README.zh-CN.md。
