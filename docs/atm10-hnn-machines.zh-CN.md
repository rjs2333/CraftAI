# ATM10 8.7：HNN 模拟室与战利品制造器，只读

**已验证：** NeoForge 21.1.268 / MineAI 0.1.4 同一单人测试档内的两个真实 Lua 读口：空机、原生模型与库存、模拟室剩余 239 刻与制造器累计 1 刻的实读、只撤一个站点的拒读，以及正常关闭后独立读取两台机器。**未验证：** 模型随机成功、产量、完整 ATM10。

官方 ATM10 8.7 的任务有 HNN 独立章节：Simulation Chamber「Simulating Deaths」、Loot Fabricator「Creating Loot」。本包还在 KubeJS 提供自己的 Dragon、Warden 数据模型，因此必须按本档槽 0 的动态 Holder 读模型，而不是抄 Wiki 库或根据物品名猜。该适配覆盖产物准备线，不声称每件 ATM Star 的成品都必须走 HNN。

- 原包 manifest：Minecraft 1.21.1 / NeoForge 21.1.268，HNN [552574 / 9712530](https://www.curseforge.com/minecraft/mc-mods/hostile-neural-networks/files/9712530)（6.6.0），Placebo [283644 / 9153039](https://www.curseforge.com/minecraft/mc-mods/placebo/files/9153039)（9.9.4）。
- HNN [原作者发布](https://modrinth.com/mod/hostile-neural-networks/version/1.21.1-6.6.0)的二进制 SHA-256 `e001ae03bf41c033c7fed28980ea1076d75086a4e5292e37627969cbaa5a26d6`；原作者 sources JAR `f400c7eb28486332be005145a0cc895281167e50f4c2d295db16e5006b101ce6`。Placebo 官方二进制 SHA-256 `d8952c019d6e54befe37155bc9876985ec57bf73dd33872115c7a65ac6bceba0`。这些 JAR 只用于锁定，不随 ourscraft 分发。

## 同一个测试档里使用

在**新的隔离创造超平坦测试档**放两台可见机台。同一个主人和伙伴走现有 Observer 的确切站点许可：把测试实际坐标作为 `kind:"station"` 加入这个档的 `serverconfig/worksite-observer.json`，Block ID 分别是 `hostilenetworks:sim_chamber`、`hostilenetworks:loot_fabricator`。维度、伙伴、站点、距离和视线均按现有策略，不新增授权或主动加载区块。下面坐标只为示例。

```lua
local s = workshop.hnn.simulation(4, 64, -2)
local f = workshop.hnn.fabricator(6, 64, -2)
return {simulation=s, fabricator=f}
```

- 模拟室：原生槽 0 模型，1 实际本级输入（通常是矩阵），2 通用预测，3 特定预测；`runtime_ticks` **倒计时剩余**。训练或推理模式、FE、模型数据/迭代和本次原生失败旗分别回传；旗是机台最新记录，不等于实时根因。更改模式后，旧计数可能高于新模式配置的 `cycle_ticks`，不要由此计算百分比或完成时间。
- 战利品制造器：槽 0 预测，1–16 实际输出。计数为**累计**，到 60 也可能因为输出满或红石控制卡住，不能判成完成。`selected_item/selected_count` 是当前 Fixed/Queue 选择能配置的产物，列表中的 `loot_output` 才是物品已经在槽里的事实。
- `status="observed"` 的空槽是真的没东西；`status` 不可用时不把空列表和 `-1` 当作实际零。槽 0 存在但数据模型已被移除或未绑定时回 `unbound`，不沿用昨天的模型。所有结果只表达取样时刻 `tick`，上面两次调用即使在同一世界也不一定是同一服务器 tick。

**同档复核方法：** 先读空机；再手动放已训练 Zombie 模型及输入，在供电状态读模拟室倒计时；把真实预测放到另一台并手动选掉落，共读累计计数、配置的掉落和实际输出，另保留一种不同的实物库存作为反例。最后移除许可重读，应是 `unavailable` 且没有任何机台数据，正常保存退出。独立读原生机台公开方法/槽位比对，不用模型自报当证据。此 API 不训练、不选档、不改红石、不搬运，也不推断随机预测或产物来源。
