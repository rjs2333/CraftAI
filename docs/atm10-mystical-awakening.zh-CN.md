# ATM10 8.7：把觉醒祭坛的配方和现场一次对上

用一条 `workshop.mystical.awakening_plan` 查出哪类材料还不够，以及周围哪个槽没看见。此前 ourscraft 能辨识已做好的觉醒合金，MineAI 能查 JEI 和任务书，但这两者都不读取同一档祭坛的中央槽、四座供台和四个精华容器。

这个能力对应真实首星链：ATM10 8.7 的符文星坛觉醒合金用觉醒 Supremium 精华和宝石，Philosopher’s Fuel 用觉醒 Supremium 锭块。也可能从原包其他已建好的系统获得材料；这里不是规定玩家唯一的获取路线。

```lua
local id = 'mysticalagriculture:awakened_supremium_block_awakening'
-- 仅查当前世界的生效配方：
local r = workshop.mystical.awakening_recipe(id)
-- 或直接把配方和已批准工作台一次读完：
return workshop.mystical.awakening_plan(4, -60, 6, id)
```

- `recipe` 来自当前逻辑服的 RecipeManager。中央材料、四个分别占槽的供台要求、四种精华的原生数量分别记录；同 ID 重载后再查。普通配方声明可读，无法精确表达的复杂组件/定制材料明确回 `unsupported_recipe`。声明产物不是实际产物，附魔或其他转移组件应在真实产出后再验证。
- `ring` 来自原生祭坛给出的八个位置。真实角色按已批准、可见方块判断，不把图示位置硬写成每种方块的必选方向。一格没看见、未批准、未加载或身份不对时为 `unobserved`（-1），不是已确认空槽（0）。一组槽位不能证实，就不清零缺口。
- `native_input_check` 说明原生配方能辨认当前输入的类型；`essence_check` / `deficits` 单独用原生精华算法比较物品组件和数量。例如四种类型都对，但空气精华只有 7、要求 10 时，类型可能匹配，实际还缺 3。先看储量数量，不要收到类型匹配就启动。
- `output` 是现物；输入匹配并不保证空间、红石触发、仪式成功或交货。工具不启动、摆料、搬货、压红石或加载区块，也不调用会更新机台缓存的 `getActiveRecipe`，或可能因邻接红石改变激活标记的 `isActive`。

本增量使用 ATM10 8.7 的 [Mystical Agriculture 8.0.30](https://www.curseforge.com/minecraft/mc-mods/mystical-agriculture/files/10120346) 与 [Cucumber 8.0.16](https://www.curseforge.com/minecraft/mc-mods/cucumber/files/8035802) 原版配对，MineAI 0.1.4、NeoForge .268。全量离线构建和真实 SDK/Lua VM 回归通过。在一次 .268 单人薄档中，实际读到空气精华 7 对要求 10，补齐后原生配方匹配但槽仍空；由试验夹具通过原装入口启动后，真实出槽 1 份觉醒 Supremium 块，撤权后不再可读。退出后独立读取同一存档的 Anvil 区块，确认原生出槽确有一件且中央原料已消耗。这里未让 Lua 启动祭坛，不是整包通关，也没有把本次未执行的数据包重载纳入实机结论。
