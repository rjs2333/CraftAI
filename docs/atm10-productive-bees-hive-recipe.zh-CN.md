# ATM10 8.7：辨认凋灵罗盘需要的蜂巢产物

**第一颗标准 ATM Star 的蜂线不是 Starry Bee，而是 Withered Bee。** 新接口读取当前逻辑服真正匹配的高级蜂巢配方声明，保留凋灵蜂蜂蜜脾的蜂种组件。不把普通蜂蜜脾、其他蜂的蜂蜜脾或离心副产物当成凋灵罗盘的材料。

    local r = workshop.bees.hive_recipe("productivebees:withered")
    if r.status ~= "effective_declared" then return r.status end
    for _, d in ipairs(r.declarations) do
      if d.kind == "item" and d.selector == "productivebees:configurable_honeycomb"
        and d.bee_type == "productivebees:withered" and d.max_count > 0
        and d.declared_chance > 0 then
        return {recipe = r.recipe_id, comb_declared = true, range = {d.min_count, d.max_count}}
      end
    end
    return "withered_comb_not_confirmed"

这只确认配方声明；不代表附近有蜂、有花、蜂巢在运转，或已收到物品。按原包路线，把同蜂种蜜脾留给蜂巢块合成，不要先离心成副产物。若查不到同类型蜂蜜脾，先核对当前数据包要求，不猜库存或换用另一只蜂。

## 锁定的证据

- [ATM10 8.7 标准版官方文件 10130060](https://www.curseforge.com/minecraft/modpacks/all-the-mods-10/files/10130060)，MC 1.21.1 / NeoForge 21.1.268；实读 ZIP SHA-256 `3eaae2c40ba2305f6892761f01ea66866fdd193edc4611c187514e26b2d41cce`。`manifest.json` 固定 Productive Bees 项目 377897、文件 8987967。
- 原包 `overrides/config/ftbquests/quests/chapters/chapter_2_the_star.snbt` 中，Withered Comb Block `750B6316267CF574` 要 1 个 `productivebees:configurable_comb`，且 `productivebees:bee_type=productivebees:withered`，奖励 1 个凋灵骷髅头；此任务是 Wither's Compass `39B4F361EF611927` 的依赖，后者又是 ATM Star `05850541675B2493` 的依赖。
- 制作要求独立吻合：`overrides/kubejs/server_scripts/modpack/att_items.js` 的 `allthemods:allthetweaks/withers_compass` 直接消耗带该组件的蜂巢块；`overrides/kubejs/server_scripts/modpack/runic_multis/recipes/star_altar.js` 的常规 ATM Star 配方消耗 Wither's Compass。不是只看任务图标、章节归类或以奖励代替输入。
- 原装 Withered Bee：`productivebees:bee_conversion/withered_bee` 以凋灵玫瑰将 Skeletal Bee 转为 Withered Bee；蜂种数据的花源为块标签 `productivebees:flowers/wither`，原装标签成员是 `minecraft:wither_rose`。`productivebees:bee_produce/withered_bee` 原声明为 1 个带凋灵蜂种组件的 `productivebees:configurable_honeycomb`（chance 1），另有 `c:pollens` 标签输出行（chance 0.05）。原装 `productivebees:comb_block/configurable_comb_block` 要 4 个相同蜂种组件的蜜脾并保留组件。花源、转化和合成数字是上游静态基线，不属于本接口的当前世界读数。离心凋灵蜜脾原声明给凋灵头颅碎片标签（chance 0.3）和蜡，不是直接给凋灵头颅或下界之星。
- Starry Bee 是已有星后的复制路线。原包 `achapter_2r_6the_atm_star.snbt` 的 Patrick Bee `6C16670D16113DE9` 给带钓鱼相关附魔的书及经验，而非星或蜂种，Starry Bee `405D2571E61694FD` 的任务物为 ATM Star Block。原装的 `productivebees:bee_conversion/atm/starry_bee` 要 Patrick Bee 和 ATM Star Block，Starry Bee 的花源同样是 ATM Star Block；其蜜脾离心配方声明星屑 chance 0.05。第一颗所需的 Patrick Star 有整合包建好的非蜜蜂路线，例如 `overrides/kubejs/server_scripts/modpack/atm_star.js` 的 Create 机械合成。

[Productive Bees 13.14.0 官方 JAR](https://www.curseforge.com/minecraft/mc-mods/productivebees/files/8987967) SHA-256 `2a7ecbcebb8bb91eca141261addfcdbc112f0be160b618ed47960c3b20ff0bf4`。其内嵌 Productive Lib 1.21.1-0.2.0（`META-INF/jarjar/productivelib-1.21.1-0.2.0.jar`）SHA-256 `6671c8aa783d5fc3056b5a24b041edcf51b9c774b68fd85a790ae3346e4550e7`。以上文件和原包内容均不重新分发。

## 读取边界

- [同版上游 BeeHelper](https://github.com/JDKDigital/productive-bees/blob/656641c1054dde8aa8690a10e6bb07ff1e75da41/src/main/java/cy/jdkdigital/productivebees/util/BeeHelper.java#L305-L340) 从当前 RecipeManager 读取高级蜂巢类型，选原生顺序里最后匹配的 holder，再按修正系数、概率、数量与升级产生实际物品。接口只重用匹配过程；不调用产出方法，不消耗随机数，也不创建实体、读取容器或改库存。
- [同版上游 AdvancedBeehiveRecipe](https://github.com/JDKDigital/productive-bees/blob/656641c1054dde8aa8690a10e6bb07ff1e75da41/src/main/java/cy/jdkdigital/productivebees/common/recipe/AdvancedBeehiveRecipe.java#L30-L98) 的 `matches` 使用原生 `IdentifierInventory` 匹配蜂种。接口只读原生 Productive Lib `itemOutput` 的 `ingredient/min/max/chance`；不调用会缓存并解析 tag 成员或设置蜂种组件的 `getRecipeOutputs`。声明概率是单次掷骰参数，不是每分钟产量或到手保证。标签可能没有成员（原装 `c:pollens` 即定义了空标签）；不解析、不把 tag 当成实际物品。
- 仅支持普通 item/tag 和明确单个、蜂种组件一致的 Productive Bees 蜜脾/蜂巢块。复杂原生实例、复合选择器、其他组件、身份冲突或无法安全读出的内容拒答。最多检查 4,096 个同类型 native holder、16 行输出。缺原生配方（包括只靠动态蜂种机制）、无权、重放、错误版本或其他失败均以状态码返回；空列表和 `tick=-1` 不是零库存。每次重新读服端 holder，无 ourscraft 缓存。其他版本不猜兼容。
- ourscraft 仍可在没装 Productive Bees 时加载；具体读取要求本体 1.21.1-13.14.0 和内嵌库 1.21.1-0.2.0、已有获授权的同维度单人伴随者和服务器线程。没有世界/放置蜂巢、生产动作或外部联网依赖。

## 一次薄档验收卡

1. **依赖与布置。** 复用组合薄档的 Minecraft 1.21.1 / NeoForge 21.1.267、MineAI 0.1.4 和 ourscraft 固定离线构建。只额外放入上述校验过的 Productive Bees JAR，其内嵌库由 loader 加载，不重复安装。该模组声明最低 NeoForge 21.1.214；.267 锁定 FML loader 4.0.45 的 `VersionSupportMatrix` 在 MC 1.21.1 支持 1.21 的依赖声明，不必改原装 mod 元数据。无需 AllTheTweaks、KubeJS、JEI、FTB Quests、模型或蜂巢布置；这不是运行 ATM10 全包。
2. **`pb_withered_declared`。** 依 QA 共用真实单人主机与同一伴随者确定 ticket，只派发一次 `return workshop.bees.hive_recipe("productivebees:withered")`。同一逻辑服独立按类型 `ModRecipeTypes.ADVANCED_BEEHIVE_TYPE` 直接用原生 `IdentifierInventory` 与 `AdvancedBeehiveRecipe.matches` 选原生顺序最后一个 holder。预期确切 ID `productivebees:bee_produce/withered_bee`；原生 `ingredient.get().getBeeType()` 为凋灵蜂。直接对账原生 `itemOutput` 两行属性。固定蜜脾行原生 `ingredient().getItems()` 获单一带 `ModDataComponents.BEE_TYPE` 的栈，逐字段比较 ID、蜂种、min、max、chance；标签行可用 `Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.parse("c:pollens")))` 与原生选择器比较身份，不调用 tag 的 `getItems`、不假定标签有货。概率比较容差 `1e-6`；Lua 无实际产出、库存字段。每案只接受一次目标回调。
3. **`pb_missing_bee`。** 查询 `craftai_fixture:no_such_bee`，原生同法匹配为无，Lua 应为 `missing_recipe` 且不返回 ID、蜂种、物品行或观测 tick。若识别形态不受支持留 `unsupported_recipe`，不能改用原装静态数据让它变绿。**`pb_scope_denied`** 把授权负例放在共用档最后；保持原装配方存在但去掉当前伴随者的有效授权，真实 Lua 返回 `unavailable` 且同样无证据字段。
4. **闭档与边界。** 正常保存后单次退出，读取实际主机 playerdata，前后对比夹具留出的固定背包观察标记/原生槽，及共同使用的 `level.dat` 数据包选择，独立证实正确世界中没给料、没造蜂巢、没加数据包；真实配方声明只可在线对账，不能宣称它存入 NBT。默认这路不 reload、不改全局和库存；同档其他路线要改全局时先跑本组或拆组，PB 版本/原装数据不兼容时不硬拼。

`./check all` 用 Java 21、锁定的 MineAI 0.1.4/NeoForge .267 依赖做全构建。新增测试跑真实 MineAI Lua VM、SDK 契约并用真实 SDK dispatcher 验证无伴随者时拒答；成功回复是替身，验证带组件同 ID 不同声明、边界、最后匹配和信息不泄露。这不证明原生档内桥接、reload、蜂巢真实产量或正式部署已验收。
