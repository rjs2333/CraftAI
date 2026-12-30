# 觉醒合金：背包里有几块，够不够这一炉

准备走合金路线时，先看[星辰祭坛的配方](atm10-runic-altar.zh-CN.md)。本机样本和标准 ATM10 8.7 的这条路线都要 **2 块觉醒合金**。普通合金和觉醒合金共用一个物品 ID；想确认手里是哪一种，可以核对名称样式和耐久 I 附魔。走碎片路线时，改看灌注派大星的组件。

手账按当前生效配方核对**玩家自己的背包**。同伴想按标准 8.7 的原样盘点**自己的背包**，可以用：

    local r = workshop.atm.awakened_alloy()
    if r.status ~= "observed" then return r.status end
    return { ordinary = r.ordinary, awakened = r.awakened, other = r.other,
             stock_target = r.stock_target, stock_shortfall = r.stock_shortfall, tick = r.tick }

这个查询只看已授权同伴的主背包和快捷栏。ordinary 是普通块，awakened 是组件完全相同的觉醒块，other 是同 ID 的其他变体。stock_target 固定为 2，stock_shortfall 是按这个参照还差几块。查询无需参数，不移动物品；已有的 `workshop.bag.gap` 仍按注册名统计。

## 为什么不能只读物品 ID

标准 ATM10 8.7 的 `kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js` 将普通和觉醒合金块都登记为 `allthemodium:unobtainium_vibranium_alloy_block`。从难得素-振金合金块做到觉醒合金块，还需要在祭坛加工；觉醒精华和宝石只是原料。MineAI 0.1.4 的 InvApi.Stack 只有 item/count，InvApi.items 先按 Item 聚合；ourscraft 现有背包账也只按注册 ID 聚合。

严格盘点用 Minecraft 的 `ItemStack.SINGLE_ITEM_CODEC` 在当前逻辑服注册表中解码原 8.7 签名，再用 `isSameItemSameComponents` 比较完整物品状态。数量不参与比较。名称样式不同、缺附魔、等级不符或多了组件的变体归入 other。未授权或重放时返回 unavailable；物品或签名无法建立时返回 item_unavailable 或 signature_unavailable。这些结果的测量值是 -1，不是 0。

## 为什么手账和严格盘点可能不同

这份样本的 KubeJS 2101.7.1-build.181 由 `IngredientJS.read` 建立非严格的 `DataComponentIngredient`。原 8.7 的 KubeJS 2101.7.2-build.381 经 `IngredientWrapper.read` 表达同类要求。MI 2.3.5 和 2.5.14 的 `MachineRecipe.ItemInput.matches` 委托 `Ingredient.test`。比如保留了配方要求的名称和附魔，又多了一项无关组件，祭坛可能接受，严格盘点会归入 other。

`StarAltar.read` 每次用本档配方的输入谓词和实际数量判断。配方改成需要 3 块，就按 3 块来算；若另一条路线材料已经齐全，手账也可报备齐。供电、结构和出料另看现场。

## 验收范围

已离线运行 MineAI 0.1.4 Lua VM 的参数与回执测试。早期 NeoForge 21.1.267 的原生 ItemStack codec 检查表明，名称组件需要 JSON 字符串，直接填旧版名称对象会被拒。此次在 NeoForge 21.1.268 与 MI 2.3.5 的原生类上，用铁块承载名称、耐久 I 和额外组件，对照真实 `ItemInput.matches` 和严格盘点。普通、仅同名、仅附魔和耐久 II 均不满足两项组件要求；附加修复费用的一组仍被非严格输入接受，严格盘点归入 other。

隔离游戏复测时，从当次 RecipeManager 的觉醒配方直接取真实产物，和同 ID 的普通、同名未附魔、附魔无名、额外组件变体对照。用原生 Lua 核对同伴槽位；另将同样几组样品放进主人的背包，核对手账的实时缺口。最后清空背包并撤回权限。原包产物、实际机台和玩家授权链需要在游戏里分别验收。
