# ATM10 8.7：读取自己包里的普通和觉醒合金块

workshop.atm.awakened_alloy() 只看当前已授权助手的主背包和快捷栏，单独计数普通、原版 8.7 觉醒、同物品 ID 其他组件三个分组，不拿历史库存算缺口。无需参数，不接受任意物品、签名或目标。与已有 workshop.bag.gap 的按 ID 统计互不改变。不会读取箱子、他人背包、重放，也不会写存档/日志、移动物品或发动工艺。

    local r = workshop.atm.awakened_alloy()
    if r.status ~= "observed" then return r.status end
    return { ordinary = r.ordinary, awakened = r.awakened, other = r.other,
             stock_target = r.stock_target, stock_shortfall = r.stock_shortfall, tick = r.tick }

## 为什么不能只读物品 ID

标准 ATM10 8.7 原包 kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js（SHA256 3b9b6a50b319a97325a7e986f40d3901f3f6ebfe8d022c77cd5dadca23692328）将普通和觉醒都登记为 allthemodium:unobtainium_vibranium_alloy_block。觉醒产物附特定样式的名称组件及 Unbreaking I；第一颗星的配方需要 2 块该输入。MA 的觉醒精华和宝石是委托给祭坛的材料，不能当成已有觉醒合金。MineAI 0.1.4 的 InvApi.Stack 只有 item/count，InvApi.items 先按 Item 聚合；CraftAI 现有背包账也只按注册 ID 聚合。

组件分组比较不认识 ATM 配方。适配层让 Minecraft ItemStack.SINGLE_ITEM_CODEC 在当前逻辑服注册表中解码原 8.7 签名，再使用 isSameItemSameComponents 比较完整物品状态。数量不参与比较；只有按原生比较完全相同才归到觉醒组。名称相似、缺附魔、等级不符、有额外组件或别的样式只算同 ID 其他。未授权/重放为 unavailable；物品或签名不能在当前世界建立为 item_unavailable 或 signature_unavailable。这些结果的测量值是 -1，不是 0。

## 与祭坛运行的区别

原 KubeJS 2101.7.2-build.381 将带组件的字符串经 IngredientWrapper.read 转为非 strict 的 DataComponentIngredient.of(false, …)。MI 2.5.14 的 MachineRecipe.ItemInput.matches 委托 Ingredient.test，按食谱要求的组件谓词匹配，额外无关组件**可能仍被机台接收**。这个查询更保守，只数精确签名，不判断祭坛能否开工；stock_target 和 stock_shortfall 是原版 8.7 参照，不会随世界重载或整合包改配方更新。它不是配方扫描，也不声称任何额外组件必被祭坛拒收。

## 验收边界与下一轮

离线运行原生 MineAI 0.1.4 Lua VM 至真实 SDK 参数和回执编码。另用 NeoForge 21.1.267 的原生 ItemStack codec 验证库存签名：只换成原版占位物品 ID，旧版名称对象被拒，修复后的名称 JSON 字符串解出完整组件；普通、仅同名、仅附魔和额外 Lore 都不等同于精确觉醒。没有启动游戏，原包产物和真实授权背包仍须实机验证。

最小真游戏验收：固定 .267、MineAI 0.1.4、Allthemodium 3.2.1；优先从已经验证的 MI/KubeJS 轻切片加载 ATM 8.7 原觉醒配方，再由 QA 直接从真实 RecipeManager 产物取得原生觉醒 ItemStack，不能按本接口常量伪造。新生存 QA 角色只装少量普通、真实觉醒、同名未附魔、附魔无名及一件额外组件各异的同 ID 实物。原生 Lua 与独立槽位读取对账，复查清空和禁用授权；确认物品、组件与记录均未被查询修改。无须跑生产、完整 .268 或真实模型。
