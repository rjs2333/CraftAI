# AE2：这台样板供应器有哪条处理路线？

在已获准、现场可见的原装 ME 样板供应器上，查询指定物品是否在已解码的**处理样板**中，以及它是主产物还是副产物、每一批编码了多少原料和产物。适合桌宠先核对厂房中那台 Mekanism 富集机、压印设备旁的 AE2 样板，避免只凭原本配方或手记认为产线已经配置好。

```lua
local r = workshop.ae2.processing_routes(12,64,-8,'mekanism:dust_iron')
if r.status == 'observed' and r.target_status == 'matches' then
  for _, p in ipairs(r.routes) do
    print(p.role, p.target_amount)
  end
end
```

- `target_status`：`matches` 是这台供应器有当前默认物品变体的原生声明；`variant_only` 是存在同 ID 但不同组件的产物；`none` 是当前可解读范围内没有所查物品；`unknown` 表示证据不足，不能当作没有。若 `status=partial`，已有 `routes` 仍是正面证据，但不代表列表完整。
- `primary` 是原生合并后输出列表的第一项，`byproduct` 仅证明样板声明会归回该物品，**不能据此说它能作为独立下单目标**。数量是单个样板批次声明，非真实产量、现存库存、机器配方或可交货数量。物品以个计，流体以毫桶计；`customized=true` 提示键携带组件，本入口不返回组件内容。返回的原料保留原生槽序，不会把同 ID 的不同变体合起来。
- `provider=active/inactive/booting` 只说明这一台供应器的原生节点状态；掉电不抹掉已安装样板，节点在线也不保证有原料、有空闲合成 CPU、下游能接料、能出货或回料。
- 只读逻辑服已经维护的本地 `PatternProviderLogic.getAvailablePatterns()`；锁定 AE2 19.2.20。首版只认原装整方块（包括该方块的定向形态）上的原装处理样板，不查扁平供应器、附属样板、工作台/切石/锻造样板，不遍历 ME 网络，不触发试算、投料或提交合成。已有 `workshop.layout.ae2_link` 查单侧实连，MineAI 的 `ae2.network.inspect` 查网况，`ae2.craft.request/status` 下单与查单；本入口不替代它们。

## 开启

沿用同档 `serverconfig/worksite-observer.json` 的主人、同伴、维度、半径和实际互动权限。在现有 `sites` 列表中加入唯一确切站点，例如：

```json
{"kind":"station","block":"ae2:pattern_provider","x":12,"y":64,"z":-8}
```

只接受已批准、已加载、可见且主人与同伴均有互动权限的坐标；不需要第二个布局锚点。没有此站点、撤权、遮挡或目标太远时不读样板。对坐标、模组或本地数据不能确认时，不会用第二台机器的结果补齐。

## 实机验收和边界

在一个 .268 单人测试档通过真实 MineAI 0.1.4 Lua 调用：原装供应器换上另一张样板后，主产物编码 2→3、副产物 4；移除供电后仍读到样板，另一台未授权与撤掉本站权限均拒读。正常退出后独立读回了已写入的样板。这里的数量是编码值，并非模拟或真实产量。AE2 机制可对照[样板供应器](https://guide.appliedenergistics.org/1.21.1/items-blocks-machines/pattern_provider/)与[原生处理样板](https://guide.appliedenergistics.org/1.21.1/items-blocks-machines/patterns/)。
