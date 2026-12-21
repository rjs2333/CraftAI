# 工业先锋：读取流体激光配方，不猜产量

`workshop.industrial.fluid_laser_recipe(recipeId)` 查看当前授权伙伴所在逻辑服务器的 **有效配方**，不是维基、JEI 缓存、目标流体搜索或设备传感器。客户端重放、未授权、模组/版本或配方不对、字段无法准确描述时不返回配方材料。重新调用会重新看当前 RecipeManager；不存档、不改机器、配方、背包或接线，不扫描实体或区块。

## 为什么先做这项

ATM10 标准 8.7 原始星坛首星配方（`kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js`）要求 Wither’s Compass；`att_items.js` 的罗盘配方要求 Wither Builder。锁定的工业先锋配方再要求至尊机器框架，框架消耗 **135 mB 以太气**（工业先锋 JAR 中 `wither_builder.json`、`dissolution_chamber/supreme_machine_frame.json`）。原包工业先锋任务表也将以太气排在至尊框架之前。另一个首星组件 Pulsating Black Hole 确实需要爆炸菌丝发电机，但其原模组配方仅要高级框架，不是选择以太气的理由。上述是配方路径，不宣称战利品、交易或其他获得方式被排除。

原包 `mods/Indusrial Foregoing/Laser Drill.js` 加入闪耀凋灵版本，并未删除普通凋灵版本。两条 recipe ID 的交叉检查比按同一产物猜配方有效：

| 当前配方 ID | 原始加载数据的宣称产量 | 镜片 / 实体 | 声明深度 / 权重 |
|---|---:|---|---|
| `industrialforegoing:laser_drill_fluid/ether` | `industrialforegoing:ether_gas` 10 mB | 紫色镜片 / `minecraft:wither` | -64 到 256（含端点）/ 8 |
| `allthemods:industrialforegoing/laser_drill_fluid/ether_gas` | 同流体 40 mB | 紫色镜片 / `shiny:shiny_wither` | -64 到 256（含端点）/ 3 |

这不是一张写死的结果表。换了脚本或整合包，应该实际问当前服务器。版本固定是源码接口边界，不代表包配方不能变。

```lua
local recipe = workshop.industrial.fluid_laser_recipe(
  'allthemods:industrialforegoing/laser_drill_fluid/ether_gas')
if recipe.status == 'effective_exact' then
  return recipe.fluid, recipe.amount_mb, recipe.lens, recipe.entity
end
return recipe.status
```

可读结果保留配方所有受支持的条件行和顺序。生物群系筛选用 tag，维度筛选用 **维度类型**，不是世界 ID；原生比较非空允许名单时取允许名单，否则才用禁止名单。权重是相对抽取权重，不是中签率。实际钻探深度、同类配方竞争、场地生物、产出和库存都未测。支持单一无定制组件的输出流体，单一物品或 tag 镜片，无实体/普通实体类型/普通实体 tag；含额外实体 NBT、特殊选择或组合流体时返回 `unsupported_recipe`，不把未知当任何实体或零产量。

## 一档验收卡（适配候选，不是绿灯）

- 固定 MC 1.21.1 / NeoForge 21.1.267 / MineAI 0.1.4；ATM10 8.7 清单工业先锋 [266515/9917947](https://www.curseforge.com/minecraft/mc-mods/industrial-foregoing/files/9917947)，SHA-256 `cc1295e726fab8bc532e9e0a67c3c81b4d573f942158e723bc814114564f4f66`；Titanium [287342/9917135](https://www.curseforge.com/minecraft/mc-mods/titanium/files/9917135)，SHA-256 `8a0ef19c0e1aac80dc7628f60e8fa699fd859ef04e7e9e7890d66bb078a50a6c`。验收不能靠新装全包，也不声称兼容 .268。工业先锋只读 JAR 原生配方，无额外 JEI 需要；额外闪耀凋灵案须同时有锁定的 Shiny [552172/8262268](https://www.curseforge.com/minecraft/mc-mods/shiny/files/8262268)（1.3.0，SHA-256 `895681e3d9eb2a3a586fe2ca98c74fd982a0985160563b1150fdbc67525c4f1c`，JAR 声明仅 Minecraft 和 NeoForge 硬依赖）、同档锁定 KubeJS/Rhino 与 8.7 原脚本，若未进同档则单独标注“原生普通凋灵通过、ATM 闪耀路径未验”。
- 闪耀案额外锁：KubeJS 238086/9396059（SHA-256 `e4539156a6e93badf140d050306d2b4d7975037541b3c51f746cf78bf6fe14a2`），Rhino 416294/8463898（SHA-256 `1d53d962aa4dac54bcbb4f998c1845980cf194318f1d6b1580ea6ac15cce5ef3`）；从官方 8.7 ZIP 取原 Laser Drill.js，SHA-256 `5821b179d162b49a2db289fb6f194c80f162e90483df17072cdbb32c3890707f`，不随本仓发布脚本。
- 同一隔离超平坦档，真实同伴短名并确认客户端绑定；合档先走 **无 reload、无全局配方修改** 的第一批。正一：原生产气 `industrialforegoing:laser_drill_fluid/ether`，期待 10 mB／紫镜／普通凋灵／两类空过滤；正二：原生 `industrialforegoing:laser_drill_fluid/lava`，期待 100 mB／橙镜／无实体／维度类型单筛 `minecraft:the_nether`、深度 5～20。若原包配方具备依赖，在同档另跑表中闪耀 40 mB。所有数据由新档真实 RecipeManager 取原生 Holder，QA 使用独立的 public native `output.amount/getFluids`、`catalyst.test`、`entityData.getEntity`、`rarity` typed getters，禁止复用本适配的 codec/投影作独立比较。
- 拒读/负例：非法 ID `bad id` → `invalid_id`，有效但未注册 `industrialforegoing:laser_drill_fluid/missing_qa` → `missing_recipe`，原生现存 `minecraft:crafting_table` → `wrong_recipe_type`，最后撤权后读仍存在的 ether → `unavailable`；全部无 ID/流体/镜片/实体/规则和数量（-1）。正二的无实体也应与声明需求明确分开。复杂实体和组合流体在离线原生回归；不要给合档改配方制造复杂负例。
- 一案一次实际 SDK started/called/ended/finished/settled，核精确 API 和案号及服务器 tick；授权撤销由共同夹具执行，不算产品写入。无放置机器、生成凋灵、模型请求或产出。在线前后比同一伙伴库存及选中槽、权限文件和无账本，并在正常退出后按私有同伴 UUID 独立读同一 `playerdata` 的原槽数据，确认世界锁已释放且无账本；配方声明本身是在线证据，不把存档回执冒充第二次配方读。仅发布固定 case/stage/失败码（如 `if_native_holder_missing`、`if_receipt_mismatch`、`if_denial_leaked`、`if_save_invalid`）。
- 离线：`./check all` 含实际 MineAI Lua VM 的契约和回执编码，输入为受控声明夹具；`qa/industrial-fluid-laser/NativeFluidLaserCodecCheck.java` 可另用固定 IF、Titanium、NeoForge 已安装 JAR 原生 codec 运行，原版替代物只用于不启动世界的回归。正式注册单行见同目录文本差分。
