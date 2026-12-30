# ATM10 8.7：读 EvilCraft 血液配方与机台

ATM10 的 Auto Forge 多条配方会消耗邪恶工艺的血，部分首星组件也直接用到装备中的血。此前仓库能确认星坛是否成型，不能查血液注入配方、Blood Infuser 或 Dark Tank。本改动只补 EvilCraft，不重写星坛。

固定组合是 Minecraft 1.21.1 / NeoForge **21.1.268** / MineAI 0.1.4；可选模组使用 ATM10 8.7 manifest 的 [EvilCraft 1.2.103](https://www.curseforge.com/minecraft/mc-mods/evilcraft/files/9775993) 和 [Cyclops Core 1.30.2](https://github.com/CyclopsMC/CyclopsCore/releases/tag/1.21.1-1.30.2)。原包文件号分别为 9775993 和 9626282。未安装可选依赖时其余 ourscraft 工具仍可注册。

## Lua 用法

沿用当前 ourscraft 的隔离工坊授权，从同档已授权的 MineAI 调用；坐标请换成玩家批准的、同伴能看见的本地工位。

```lua
local r = workshop.evilcraft.blood_recipe('evilcraft:blood_infuser/base/dark_power_gem')
local m = workshop.evilcraft.blood_infuser(4, -60, 6)
local t = workshop.evilcraft.dark_tank(6, -60, 6)
return { recipe = r, infuser = m, storage = t }
```

- **配方**：每次查当前逻辑服的准确配方 ID。未改动的例子声明耗血 250 mB、基础 200 刻、最低等级 0，产出 1 个 Dark Power Gem。配置或数据包改变后，以新回执为准。多个单物品/标签选项是“任选一个”，不是全部都要；缺失的物品和流体分别用 `empty_required` 表示原生匹配要求，不能理解为任意输入。仅确认固定且普通组件的输出，不把动态标签的第一项、复杂组件或未知类型猜成通用配方。
- **Blood Infuser**：读真实内部储罐（液体、单位 mB、容量）、原生等级、实际输入和输出槽、同一刻的输入槽计时器。这个计时器也可能在给容器灌注，非零不证明一定在合成指定东西；零不是卡住的证据。计时器的当前目标未知时，返回 -1，不用上一次值。配方的基础耗血和时长不包含效率/速度升级。
- **Dark Tank**：只读实际流体、容量和数量。读到水不等于有血，也不代表另一端已经收到了流体或具备运行条件。少算比把其他液体当血好。它不会接管 Auto Forge。

读不到时调用返回对应 `status`。数量 -1 表示未知；只有 `observed` 下的 0 才是当时确实为空。工具不用 GUI、缓存配方、放置方块、转移物品或修改设置；输出槽存货不自动记为本轮产物。

## 为何选这条

主线关系来自 ATM10 8.7 包内 `kubejs/server_scripts/modpack/runic_multis/recipes/auto_forge.js` 与 `kubejs/server_scripts/modpack/att_items.js`。适配依据上游同版本的 [配方类型](https://github.com/CyclopsMC/EvilCraft/blob/1.21.1-1.2.103/src/main/java/org/cyclops/evilcraft/core/recipe/type/RecipeBloodInfuser.java) 与 [原生注入器](https://github.com/CyclopsMC/EvilCraft/blob/1.21.1-1.2.103/src/main/java/org/cyclops/evilcraft/blockentity/BlockEntityBloodInfuser.java)，不是从 JEI 图或旧攻略推断。

实机验证：同一 .268 单人测试档中，原生机器用 200 刻把 1 个 Dark Gem 注入成 1 个 Dark Power Gem，真实血量 1000→750 mB；旁边的水不会被算成血。正常退出后独立读回机器与储罐。没有在这次同档验证同 ID 配方热重载或完整 ATM10。
