# Ars Nouveau：附近 Source 罐与共享储槽

旧 `workshop.ars.apparatus_recipe` 读的是配方**需要多少** Source；新的 `workshop.ars.source_storage` 读的是一个已批准罐**实际存多少**。两者没有重复。[锁定发布：Ars Nouveau 5.14.0，CurseForge 9924713](https://www.curseforge.com/minecraft/mc-mods/ars-nouveau/files/9924713)，是 ATM10 8.7 指定文件；无需安装 Ars 就能加载 ourscraft。

```lua
local s = workshop.ars.source_storage(12, 65, -8)
return {state=s.status, current=s.stored_source, limit=s.capacity_source, port=s.port_model}
```

- 第一版只支持原装有限 Source Jar（`ars_nouveau:source_jar`）。读到的 `0` 才是真的空；`-1` 是没证据。 `capacity_source` 是这个罐的真实上限，不是整个工位库存。经验值、施法者 Mana、Relay／魔力连接器、创意罐和附属模组罐不混读。
- `shared_native_source_storage` 表示原生共享的储槽，不为六个方向各编造一个端口。`receive` / `provide` 表示原生储槽是否支持收／出，不代表此时还有空间或库存，更不代表已经连通。`connection` 永远为 `unknown`；不搜索其它罐，不判断线、绑定、距离、速率或配方能否生产。
- 沿用已有隔离单人档、主人、伙伴、正确维度和 `sites` 精确批准，把实际罐登记为 `kind:"station"`。遵循 vanilla 的世界边界和原生互动许可（包括适用的出生区保护），不承诺 FTB Claims 或第三方权限扩展。目标与空气线途经格都必须在半径内、以可见 holder 已完成的 FULL 区块实时证明，不读取初载缓存、不发 ticket、不等待加载。只查伙伴视线经过的空气，不读旁边机器、形状回调或未获原生许可格。没授权或目标换了不暴露；半径内被挡、区块未知、原生储槽未建立或快照异常则返回未知。
- 原版的注册能力代理调用 `getSourceStorage()`，在储槽为空时会创建它并使能力缓存失效。为了真正只读，只取原装罐已存在的原生槽，再读 `ISourceCap` 的四个纯 getter；不触发初始化、不运行模拟收发、不修改游戏、物品、存档或桌宠。

`CRAFTAI_INPUTS=/锁定依赖 ./check all` 验证真实 MineAI Lua VM，覆盖 0 与非 0、未知、权限拒绝、替换、已批准但不支持、无伙伴等。[精确 `.268` 单档验收](https://github.com/rjs2333/CraftAI/actions/runs/50712129579/job/156484787988) 已在 `7042a352…` 产品上实测新入口：原装罐确实空（0）与原生预置 3000、遮挡未知、创意罐不支持、撤权拒读，以及正常保存、独立读回储量和锁释放。不验收导管连通、实际输送或完整整合包，也未调用模型。独立 QA 夹具不进入产品或主线。
