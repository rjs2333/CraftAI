# ATM10 8.7：读当前有效的 Ars 附魔装置配方

```lua
local r = workshop.ars.apparatus_recipe("kubejs:enchanting_apparatus/unobtainium_allthemodium_alloy_block")
if r.status ~= "effective_exact" then return r.status end
return { center = r.reagent, pedestals = r.pedestals, result = r.result,
         declared_source_cost = r.source_cost, tick = r.tick }
```

每次从已授权助手所在逻辑服的当前 `RecipeManager.byKey` 读一个确切 ID；不缓存，不读站点、库存或可用 Source，不匹配、施法或合成。中心物与环座分开，环座一行一件，重复保留，不指示摆放顺序。标签不是已找到的物品；输出是声明，不是实产。只有 Ars 5.14.0 的普通固定实现、单物品/标签选择器、无附加组件的固定输出在此范围。复制底物组件、特殊配方、不支持的选择器或撤权不给数据；-1 与实际费用 0 不同。

## 原包主线依据

- 标准 ATM10 8.7 `kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js:32–47`：首星直接需要 28 块 Unobtainium–Allthemodium 合金块。`kubejs/server_scripts/modpack/atm_alloys.js:117–150,169–184` 的附魔装置注册上述 exact ID：Source Gem Block 作中心物；八个环座要求（两个 Piglich Heart Block、四种精华块、Allthemodium 和 Unobtainium 两种块标签）；90000 Source、产物一块。是原包声明，实际值要等真实配方回执。
- `config/ftbquests/quests/chapters/ars_nouveau.snbt` 的 `3D862A3D3F83CA26` 要求附魔装置与 Arcane Core，相邻任务要求八个 Arcane Pedestal。这里不是首星之后才做的 Creative Source Jar。
- 原生 `EnchantingApparatusRecipe.reagent()/pedestalItems()/sourceCost()` 给出声明材料和费用，`getResultItem(...)` 给出固定结果副本；实际 `assemble(...)` 会在 `keepNbtOfReagent()` 为真时复制组件，所以适配器保守拒绝该类。未复制、内置或重新分发原包脚本和 JAR。
- 原包来源 SHA-256：`atm_alloys.js` `c862e2afe084f3d55775a216b56deeeb06f617f8ce5c56016f2172e6bf048ca6`；`star_altar.js` `3b9b6a50b319a97325a7e986f40d3901f3f6ebfe8d022c77cd5dadca23692328`。

## 共享单档验收卡

用现成 Minecraft 1.21.1 / NeoForge `.267` / MineAI 0.1.4 同档底座。原包 manifest 的强依赖如下，不能用不同版本混搭：

| 官方锁定文件 | SHA-256 |
| --- | --- |
| [Ars Nouveau 5.14.0 / 9924713](https://www.curseforge.com/minecraft/mc-mods/ars-nouveau/files/9924713) | `24cb2ec429f830428fb7d133c6240605431d3ea6dfa0a0e5dc513a0f52b22092` |
| [Curios 9.6.1 / 9806453](https://www.curseforge.com/minecraft/mc-mods/curios/files/9806453) | `84188457b9ef22e74113f1856fca7ffeb1195445627bfdf976f2e3006f0f3f5b` |
| [GeckoLib 4.9.6 / 9939003](https://www.curseforge.com/minecraft/mc-mods/geckolib/files/9939003) | `f1d8bb6beb736d566e1ef5f9cf53ffe32d820668c79ca4599c856c61f4aed9ee` |

| 案例 | `workshop.ars.apparatus_recipe` 的参数 | 独立原生对照与通过条件 |
| --- | --- | --- |
| `ars_stock` | `ars_nouveau:ring_of_lesser_discount` | 原生 getter：中心 `ars_nouveau:ring_of_potential` ×1，环座标签 `c:gems/diamond` ×4、`c:ender_pearls` ×2、`c:gems/source` ×2，结果 `ars_nouveau:ring_of_lesser_discount` ×1，Source 0。必须读回八行、保留重复。若同档合法加载了完整原包相关配方，再测上述首星合金 exact ID；不要用自制配方冒充原包。 |
| `ars_copy_components` | `ars_nouveau:enchanters_sword` | 原生 holder 存在且 `keepNbtOfReagent=true`；Lua `unsupported_recipe`，环座空，未验证数量与费用为 -1。 |
| `ars_missing`（可选） | `craftai_qa:missing_ars_recipe` | 独立确认当前无 holder；Lua `missing_recipe`，不给数。 |
| `ars_denied` | 与 `ars_stock` 相同 | 安排在最后统一撤权；原生配方仍可由夹具读，Lua `unavailable`，不给数据。 |

每案正宗 MineAI ToolDispatcher 只调用该接口一次，要求完整 started/called/ended/finished/settled 回执。原生对照直接调用 Ars getter 与原生 tag value，不复用 ourscraft DTO。观察前后同一 UUID 的主包原生组件不变、不生成账本。一次正常关档，独立查同一伙伴 playerdata、两次锁释放；配方证据须在线取，不用 `level.dat` 冒充。业务无生产、无 Key、无模型。

本组基线只读无需全局 reload；如单独验 reload，放波次最后，用同 ID 合法测试数据变更 Source 或结果量，真正等待 reload 完成、同 ID `Holder.value()` 被替换，再由同一接口重读。离线 `./check` 只证明真实 Lua VM 接口合同、重复条目、未知边界及两次合成回复；不等于该世界真实 reload 或 ATM10 `.268` 实测。

另已用 `.267` 原生注册表与官方 Ars 5.14.0 类做离线 Java 对照：真实配方对象的 item/tag、重复环座、固定结果和零费用读出；复制组件、额外名称和多选原料均被拒。此测试仅初始化注册表，以原版物品测试真实接口，不开世界，也不冒充 RecipeManager、权限或重载实测。
