# ATM10 8.7：读取 Powah 充能球

Lua 使用 workshop.powah.orb(x, y, z)。只授权并看得见的、已加载且仍是 powah:energizing_orb 的机台可读。仅支持 ATM10 8.7 锁定的 Powah 6.2.10（官方包文件 ID 8011715）；适配器没有额外硬依赖，不会加载远处区块、写库存、改变配方或提供电力。

    local r = workshop.powah.orb(12, 64, -5)
    if r.status ~= "observed" then return r.status end
    return {state = r.state, remaining_fe = r.remaining_fe,
            expected = {item = r.expected_item, count = r.expected_count},
            slots = r.slots}

- matching_recipe：球自己的“存在配方”标记、当前工作的 recipe holder 与 **当前** RecipeManager 对象一致，七格库存的只读副本仍满足该原生配方，输出格 0 空闲，而且实际缓冲容量等于该配方当前缩放后的所需 FE。剩余 FE = 当前缩放阈值 − 当前缓冲；不固定成默认值，也不暗示充能棒正在输电。
- idle：没有报告配方且缓冲确实为 0。unconfirmed_recipe：原标记、已失效的配方、现有放置物、容量或能量互相不能印证。两者均不把未知阈值当 0，不把残留输出当刚刚完成。
- expected_item / expected_count 是有效配方的预期结果。slots 是真正存在的物品：0 为输出槽，1–6 为输入槽。输出槽有物品是库存事实，不证明本次产出或成功转运。组件/库存权限不扩张，也不泄露组件数据。

## 为什么先选这个

标准 ATM10 8.7 的 kubejs/server_scripts/modpack/att_items.js 把 Powah 硝基玩家发射器分配给首星组件 Nexium Emitter；正式 Powah 6.2.10 原包配方再追硝基电容到硝基水晶。其内建 energizing/nitro_crystal 配方标称 20,000,000 FE → 16 个水晶，但实际运行按 getScaledEnergy 的当前值，不能直接抄标称数。

官方 Powah 6.2.10 实现公开 currRecipe、containRecipe、getBuffer、getStored/getCapacity，下游用 getScaledEnergy 设置容量。无配方分支不会总清掉旧 holder；装入配方后读活动 ID 必须二次核当前世界及槽。原生匹配把槽 0 排除，配方候选由槽 1–6 决定。既有 MineAI 的 AE2 网络/合成接口继续复用，不在本次修改范围。

## 验收边界

已在 Java 21 / .267 锁定类路径完整构建，通过真实 MineAI 0.1.4 Lua VM 与 SDK 参数/回执往返；不同缩放、负数/过界、只剩输出、旧 holder、错误输入、容量矛盾与权限拒读等用合成环境状态验证，**不是 Powah 游戏调用通过**。下一轮只在隔离 .267 单次超平坦创造档用正式 Powah 6.2.10，验证空球、真实加料后的实时阈值/部分能量、完成后槽 0 真存量与预期字段分离、替换拒读；另核重载后旧引用不能报有效。没有验证完整 ATM10 的 .268、机器自动运行或实际首星。

薄夹具的官方依赖是 Powah 6.2.10（8011715）、Cloth Config NeoForge 15.0.140（5729127）、GuideME 21.1.22（9366366）。先只读配方和指定球，使用同一次启动完成多案；不需要 JEI、完整原包、真实模型或新的账号。
