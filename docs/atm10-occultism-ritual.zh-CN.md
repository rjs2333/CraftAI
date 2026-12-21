# ATM10 8.7：读取当前 Occultism 仪式定义

一个只读入口，覆盖龙魂和脉动黑洞需要的仪式。它告诉 MineAI 配方**写了什么**，不判断当前这个祭坛**能不能做**。

```lua
local r = workshop.occultism.ritual_recipe("occultism:ritual/craft_stable_wormhole")
if r.status ~= "effective_definition" then return r.status end
return {pentacle = r.pentacle, activation = r.activation, needs = r.ingredients,
        sacrifice_tag = r.sacrifice_tag, item_use = r.item_use, extra_condition = r.extra_condition,
        primary_result = r.outcome, readiness = r.readiness}
```

只接受完整的配方 ID，不按物品名猜配方。每次在受权活体 MineAI 所在的单人逻辑服线程查询当前 `RecipeManager.byKey`，没有跨调用 recipe 缓存；拒绝重放、缺失伙伴、无权伙伴及非逻辑服调用。保存数据、仪式、碗、实体、权限和库存都不写入，也不读取附近区块。只读声明不检查摆阵、绑定书、祭品可用性、标签成员、额外条件是否通过、实体是否已捕获或仪式是否已成功。状态失败时清空定义字段；`readiness` 恒为 `not_checked`。`extra_condition` 是有效响应中额外原生条件是否存在，不是条件结果，失败响应的 `false` 不可当作无条件。

`activation` / `item_use` / `ingredients` 保留 item 和 tag 的区别。每个材料槽对应一个独立选择器，重复行不能去重。仅支持被锁定版本的普通 `craft`（无额外物品组件）和用普通展示蛋描述、单一固定实体的 `summon_tamed`。召唤结果报告主实体，不把展示蛋或仪式副产物当实际产出。命令、组合选择器、实体标签随机召唤、自定义实体数据、复杂输出和其他仪式行为均不猜。

## 原包证据

[ATM10 8.7 客户端分发文件 10130060](https://www.curseforge.com/minecraft/modpacks/all-the-mods-10/files/10130060) 的 manifest 锁定 [Occultism 文件 10080419](https://www.curseforge.com/minecraft/mc-mods/occultism/files/10080419)。配方链由包内 `kubejs/server_scripts/modpack/att_items.js` 与 `config/ftbquests/quests/chapters/chapter_2_the_star.snbt` 交叉确认：

- Dragon Soul 需要 Soul Gem，以及含 `occultism:dragon_familiar` 的 Just Dire Things 捕捉器或对应刷怪蛋。角色召唤获得龙实体；对应任务另有刷怪蛋奖励，奖励与仪式原生产出是两件事。
- Pulsating Black Hole 需要 Stable Wormhole。原包另有 Ancient Eldritch Miner 仪式覆盖，那不是这两条配方的必需工序，不能拿它当主线对照。

| 精确配方 ID | 锁定原版声明 |
|---|---|
| `occultism:ritual/craft_stable_wormhole` | `craft_foliot` 阵、Bound Foliot 书；Otherstone Frame、末影珍珠标签各一行，石英标签和金锭标签各两行；普通 Stable Wormhole ×1。 |
| `occultism:ritual/craft_soul_gem` | `craft_djinni` 阵、Bound Djinni 书；钻石、铜、银、金标签各一行，Fragile Soul Gem 一行，灵魂火底座标签三行；普通 Soul Gem ×1。 |
| `occultism:ritual/familiar_dragon` | `possess_djinni` 阵、Bound Djinni 书，八行材料含两行黑曜石，祭品声明为 `c:horses`；主结果是龙随从实体 ×1，不是刷怪蛋。 |

锁定 JAR 中三条原生定义均在 `data/occultism/recipe/ritual/`。原包未覆盖这些确切 ID；在别的整合包或发生 reload 时，以正运行的逻辑服持有对象为准。本地证据可以用 `python3 test/occultism-pins.py /path/to/All-the-Mods-10-8.7.zip /path/to/occultism-1.21.1-neoforge-1.228.0.jar` 校验；不包含原包、第三方 JAR 或整份外部配方。

## 独立联测卡

使用统一的 `.267` Java 21 薄客户端，MineAI/Numen 0.1.4 以及如下 Occultism 强依赖。3 个配方均是原装资源，不必扩展到完整 8.7 或添加 KubeJS、Just Dire Things 和召唤夹具；并非实际通关。

| 模组 | CurseForge 文件 | SHA-256 |
|---|---:|---|
| Occultism 1.228.0 | 10080419 | `0cc4497dee91a3371230247f54b016034d29bae1be1ccfb8800cf4af0e9221d8` |
| Modonomicon 1.123.3 | 10095804 | `5017f648dae2af191d1495bb0dda91d55141c28beebcbd667a71967bbea23507` |
| Curios 9.6.1+1.21.1 | 9806453 | `84188457b9ef22e74113f1856fca7ffeb1195445627bfdf976f2e3006f0f3f5b` |
| GeckoLib 4.9.6 | 9939003 | `f1d8bb6beb736d566e1ef5f9cf53ffe32d820668c79ca4599c856c61f4aed9ee` |
| SmartBrainLib 1.16.11 | 7055149 | `68036561cc5511766d54cc0deabc3fc3a5e68f9e3db2478f2574ec82b494374b` |

1. **`occultism.wormhole` / `occultism.soul_gem` / `occultism.dragon`：** 同一真 MineAI、一个授权单人档，无祭坛、无布料；每案仅一次真 ToolDispatcher 调用上述 Lua，started → 单工具 → ended → finished → settled。逻辑服对照用 **测试端直接编译**的 Occultism `RitualRecipe` 与原装固定数据，独立核对 `getRitualType`、`getPentacleId`、`getActivationItem`、`getIngredients`、`requiresSacrifice/getEntityToSacrifice`。原生材料用 `Ingredient.getValues()` 区分 ItemValue/TagValue，或以代表性合法/非法栈与标签成员核对，不复用产品 JSON 解码。普通结果比对 `getResultItem`；龙则独立比较 `getEntityToSummon` 并确认原生展示结果和实体不同。每项都要求 `readiness=not_checked`，成功不依赖工作区内有无物料。
2. **`occultism.unsupported` / `occultism.wrong_type` / `occultism.missing`：** 查询实际原装 `occultism:ritual/misc_miner_ancient_eldritch`（原生 `craft_miner_spirit`）、`minecraft:crafting_table`、预检不存在的 `occultism:ritual/__craftai_absent`。原生确认前两者真实存在且行为/类型不同，依次返回 `unsupported_recipe`、`wrong_recipe_type`、`missing_recipe`，拒答无材料、结果或 tick。
3. **`occultism.scope_revoked`：** 放在所有读取案例之后，暂时撤销同一伙伴授权，复用 wormhole ID，实际 Lua 返回 `unavailable` 且无数据，原生持有对象仍在。若共测，使用全局撤权的案例结束前恢复夹具或统一排末尾。
4. 上述三个原装正例与拒答**不用全局 reload**。若同一批本就有受控 reload，可追加一个同 ID 仅变化 wormhole 输出计数的后置案；原生先确认换成新 holder/value，再经相同 Lua 验证 1→2，不能用回显夹具 JSON 替代。原版正例不要为了这一项等待其他场景，未跑只记未测。
5. 取观察前后主机持有物和伙伴背包摘要，要求完全不变；一次正常关档、单 `level.dat` 且会话锁释放。闭档可独立核对测试伙伴的 `playerdata` 或其原生持久文件库存摘要（若不持久化此 MineAI 内容则只提交主玩家快照并把伙伴比较列为在线证据）。如有 reload，另外核已选测试数据包。未布置仪式，不要求或声称有祭坛 NBT、物品生产、捕捉成功。

`./check all` 用 17 项锁定依赖与真实 MineAI Lua VM 通过专用契约测试：3 个原版定义投影、同 ID 替身变化、无 body 真实入口拒答及不支持字段。原包校验是文件级，真实配方对象、真实 reload 与生产尚未由这些离线测试验证。
