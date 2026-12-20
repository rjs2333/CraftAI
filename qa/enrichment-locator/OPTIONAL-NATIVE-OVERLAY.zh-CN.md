# 富集仓定位：可选 .267 原生 HostBridge 与同档验收模块

本次只落 QA 源码、固定依赖编译入口，不公开注册 Lua、无额外 NeoForge @Mod、无启动器、无配方写入/持久化。原工作台产品树不变；将两份 QA Java 源仅在隔离见证构建时下沉到 CraftAI 的同一个 mod/JAR 与 worksite 包中，不能作为另一份 mod JAR 与 Observer 分包装。其它工作流不安装。

- 编译 exact MC1.21.1 / NeoForge 21.1.267 / MineAI 0.1.4 / Mekanism 文件 10.7.19.85 （SHA-256 004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43）。Mek manifest 的运行时版本字段实际是 10.7.19，所以家族版本检查单独不够，宿主必须固定 .85 文件 SHA。Maven artifact 3.8.5 仅来自已解析 NeoForge .267 运行库，用于 javac 读 FML version 类型，不另下载 mod。
- compile_native_overlay.py 的入参为 --craftai（当前候选完整离线构建 JAR）、--locked（依赖清单目录）、--mek（固定 Mek 完整 JAR）、--maven-artifact（上项 NeoForge 依赖）、--out（新 class 目录）。先验证 Mesa 或用户端以外不需要 GPU、网络、Java 启动 Minecraft 均非编译前提。本脚本不运行游戏，也不安装或打包任何 artifact。
- 每次调用重新要求同真实 ServerLevel、当前在线主人/伙伴、逻辑服线程、Observer scoped 授权＋bag 明确开通；实际坐标还须真实可见、范围内、批准格、原生 mayInteract、已加载、同原生富集仓类型，并用 Mek IBlockSecurityUtils 的 UUID 五参重载分别核主人和伙伴，绝不走 Player 重载的 OP 例外。没有授权不读位置内容/槽或配方，不增加样本。独立 comparator 的首个 baseline holder 和后续 recipe 比对也经过同一机台权限门；撤权负例的回调若有机会接触 holder 会直接失败。编译脚本附带纯替身验证这两处门，不启动 Minecraft。
- 首次从实际活 BlockEntity 对象绑定弱引用安装令牌，替换、卸载或换实际 ServerLevel 不会继续把旧令牌用作许可。Bridge 打开时另外绑定一个非持久世界代次，只涵盖同一活逻辑服，不承诺跨重启或保留安装标识。
- NativeRead 从实际 ENRICHING RecipeManager 的当前 typed holder 和伙伴主背包 ItemStack 做 bounded current read；本试件只比较铁矿和铁粒两种，多个不同实际 ItemStack 组分或多个可行产出都不猜。根据 native 电量、原生槽真实空位和当前库存才报有效路线；从不从配方声明猜机台活跃、物品已经产出或向槽写入。
- 可信宿主必须提供可核实的授权世代和真实资源发布代次。缺任一由 Bridge 暴露 AUTHORITY_EPOCH_UNKNOWN / RELOAD_EPOCH_UNKNOWN，并停止。配方代次只有当前 ResourceManager 或 RecipeManager 真实身份切换与宿主代次前进一致时接纳；成功包含 native RecipeManager 查询后才分配新序号。未观测的隐藏授权切换不是已知事件；正式通用授权监听尚未证明。试件只对其控制且实际验证过的状态变更负责。

## 在 Mek 六面的一次创造单人档上选加

仅当六面已验证所有原读阶段、扰动只在其结果冻结后发生、固定 .267/Mek .85/MineAI 相同才合；否则保留为独立模块，不强行另起一次。新增一个已批准、距离内、无遮挡的真实富集仓，空输入/输出、已供能。共用同一短名伙伴，在隔离试件按原生方法准备主背包恰好 1 铁矿＋1 铁粒＋0 铁粉（已有默认入场物品不算未知库存）。授权文件用现有 Observer，且 bag 权限明确开启。

协调者在逻辑服 Post Tick、同样 body 与真实位置传给 new EnrichmentLocatorNativeCheck(body, at)，在不同真实 tick 依次调用：
1. coldAndExplicitRegister：从真实原生只读结果登记，不自动保存；未知授权/配方代次另检查且不查询。
2. warm：从临时札记重新读当前原生配方，独立 comparator 核仍是铁矿。
3. 使用既有 fixture 的 datapack/reloadResources 路径，仅将已验证的 mekanism:processing/iron/dust/from_ore 有效配方改为铁粒，等待实际 reload future，才调用 afterConfirmedReload。验证原 alive 机台未换、ResourceManager 和实际 holder 均已换、同 ID 实际只接受新料。
4. 可选 afterSameCellReplacement：外层确实在原格重建且再供能，证明实际实例不同；旧定位零查，只有显式重新查才可登记。没有做则不能在总结果声称实测过重建。
5. 外层实际撤销本案 Observer 授权，在下一服务端 tick 调 revoked；原机台、owner、伙伴仍存在。先前计数 3（加重建再读则 4）保持不变。完成后用现有一次闭档、0退出、原生 NBT 与 session.lock 独立核库存未变化，不发坐标/UUID/原始日志。主机的 accepted/current 值不等于写入许可。

该模块不独自驱动真实 Lua，也不是模型主动登记或独立迁移的证据。若新增真实 Lua 验证，应由随后单独受审的适配把现有 MineAI ServerCall（反 replay）接入；本轮未注册。

## 背包与配方证据边界

| 位置 | 读法或预期 |
|---|---|
| 冷档首尾、暖档收尾、reload 收尾、可选重建收尾 | 每次进入同一 withApprovedTile 重新确认在线同伴、Observer bag 授权、当前格可见/已加载、实际实例与主人/同伴双 UUID。只有门内访问该同伴当前的那个原生背包；不继承构造器或上一 tick 的许可，不向其他库存找证据。 |
| 首个 holder 与后续独立配方对照 | 同一门内访问当前 RecipeManager；非应用原生回执序号与见证者独立配方计数分开。 |
| 实际撤权（待实机） | 分别尝试独立比较器、库存读取及两条产品只读路径，均拒绝。比较回调若执行会立即判失败；查询样本、见证库存读取计数、见证配方读取计数都必须与撤权前持平。负例不拿旧库存值当新取证；正常闭档后的 NBT 对照由独立收尾做，不归因给撤权后的 Lua。 |
| 本轮证据 | 固定依赖编译和本地替身反控通过。替身证明同一门从允许变为拒绝时两个回调都不跑，正常控制读同一同伴背包。尚无游戏运行、原生运行时、Lua 或模型新证据。 |
