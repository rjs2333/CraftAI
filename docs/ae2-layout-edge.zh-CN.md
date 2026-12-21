# AE2：指定线缆面的小范围只读提示

**回答“这一面现在有没有原生连接、这根线本地是否已满”，不回答“再接一台一定能用”。** 原 ATM10 8.7 manifest 锁 NeoForge 1.21.1 / [AE2 19.2.20 文件 9676922](https://www.curseforge.com/minecraft/mc-mods/applied-energistics-2/files/9676922)。首星配方链的 Nexium Emitter、Pulsating Black Hole、以及先前的奇点/量子环依赖可在原包 `att_items.js` 和 `star_altar.js` 核对。代码版本和运行时原包对照来自 [AE2 发布](https://github.com/AppliedEnergistics/Applied-Energistics-2/releases/tag/neoforge%2Fv19.2.20)。原包写 DEFAULT 不是现场的频道证明。

MineAI 0.1.4 自带 `ae2.network.inspect`：它已经提供节点/全网的频道、电力、控制器与设备汇总，其原生实现会遍历 `IGrid.getNodes()`。本接口不重写这些内容也不暗中调用该整网查询。新增的是**指定世界面的已存在原生邻接边**和保守的本地提示。原生调用只在一个中心线缆节点的最多 12 条直接边内选择，忽略内部/P2P 逻辑边；不访问另一端节点、不枚举线路、不读配置写入或库存。

```lua
local e = workshop.layout.ae2_link(100, 65, 200, "east")
return {connection=e.connection, node_hint=e.node_channel_hint, used_on_side=e.edge_channels,
        why=e.reason, can_add=e.can_add_device}
```

- `connected` / `no_native_edge` 是这一面 AE2 原生在世界里的连接，不凭同色/相邻猜，不是物品流、是否能扩建或设备已经工作。网没启动/边异常/许可或证据缺失，一律 `unknown`。
- `edge_channels` 是此原生边上次结算缓存的已使用频道，不能拿来和另一条线的容量相减；-1 是未证，0 才是实读零。供电且控制器在线时，较本地电缆节点的已用/原生限额给 `node_at_limit` 或 `node_headroom`，这是该线缆节点（不是所选边）的本地提示；实际无本地线限额报告 `uncapped_mode`，不会打印一个假的巨大剩余额度。无控制器的共享 ad-hoc 配额、掉电、冲突与矛盾读数都不报有余。即使提示本地有余，`can_add_device` 始终为 `unknown`。AE2 分配还取决于网络路由及上游，参见 [官方频道机制](https://guide.appliedenergistics.org/1.21.1/ae2-mechanics/channels/)。
- 支持一个已加载的原装 ME 中心线缆（玻璃、覆盖、智能、对应的致密覆盖/智能），只查一个指定世界方向。不会读取或解释附属模组电缆、热切换总线设置或跨空间 P2P。在此小步中不增加放置动作或 AE2 施工蓝图。

## 授权与观察范围

用原观察器的隔离单人档、主人/伙伴/维度/距离/互动权限。另在现有 `layout_preview_plots` 添加一个互不重叠的 `{"profile":"ae2","x":100,"y":65,"z":200,"ae2_faces":["east"]}` 锚点，再在现有 `sites` 明确准许同坐标的 `{"kind":"station","block":"ae2:cable_bus","x":100,"y":65,"z":200}`。地址只是普通示例，不能拿来扩大真实权限。`ae2_faces` 必须明确列出允许查看的相邻格方向；不配置就看不到任何一面。可用 `keep_out` 禁止相邻格或视线中间格。这个 profile 仅提供读探针，调用原 `workshop.layout.preview` 时仍是「不支持几何图纸」。

权限罩固定在锚点四周 5×5×3，不逐格扫这 75 格。同时要求目标及选中相邻格在当次许可、当前在线且从伙伴眼睛到该格中心分别有无遮蔽的短视线；只查中间是否空气，任何没权限/没加载和任何非空气都视作不透明。不读取相邻格的方块状态或块实体（看锚点的射线穿过该格也直接拒绝），也不调用线缆部件动态轮廓。唯一读取的是已登记的线缆自身已经存在的块实体。若从远处或隔墙站着看不到就回未知；到暴露的近侧才有证据。不加载 chunk、不存持久结果。

## 验收状态

基础产品在 [隔离 AE2 实机 50649838691](https://github.com/rjs2333/CraftAI/actions/runs/50649838691) 通过真连、异色断、无控制器、保护、未批准和撤权六案，同档独立读回；适用的是 NeoForge 21.1.267 和 AE2 19.2.20。同一合并产品的 .268 薄档只验了实际单链接正例；不把旧六案外推到完整 .268 整合包、正式厂房、扩建或产量。见 [.268 试装与回滚](read-only-workshop-neoforge-268.zh-CN.md)。
