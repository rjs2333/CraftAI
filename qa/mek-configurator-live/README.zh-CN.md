# Configurator：MA 身份只改富集室一面（待实际验收）

这是带独立一次性 GitHub 工作流的隔离见证，不是生产 API。已核
[原装物品代码](https://github.com/mekanism/Mekanism/blob/a00109e4856fd38b9c5b3dd7f22ce4a59cd65a80/src/main/java/mekanism/common/item/ItemConfigurator.java)
和 [官方 Configurator 文档](https://wiki.aidancbrady.com/wiki/Configurator)。Mekanism .85 注册的新原装工具就是
CONFIGURATE_ITEMS，不是 Wrench / Rotate / Empty。潜行右击支持该资源的 ISideConfiguration 时，
道具按实际命中的世界面做一次 forward，而非任意指定值或随意反向。道具内部仍执行原生授权。
未经确认的机器不点，避免走模组的通用 IConfigurable 分支。

MineAI 0.1.4 已有 numen.gear.hold 和真正身体的 numen.use.block(pos,{item='mekanism:configurator',sneak=true})，
默认按一次、能从本人的背包取工具。已查原始 JAR：UseApi.Block 只有 cell/hold/item/sneak，
没有指定世界面或切换 Configurator 模式的 Lua 参数。普通 aim 选择面，实际发力走同伴的
ServerPlayerGameMode 原生右击，不借用主人客户端。本案只用原装默认 ITEM，不写工具组件，
也不是已验证可自主换成其它资源模式。

## 单档接入合同
- 复用已通过的 .267/.85/0.1.4 超平坦单人入口，仅放原装东向富集室；目标 ITEM.RIGHT=世界 NORTH。
  房间无布线、无能量/材料。召唤后先验证空脚头、平地、无实体碰撞，再让实际伙伴稳定在机台北一格、主人保持更北一格在伙伴身后，三者同 x 列，原装超平坦地板挡下方，在机台正上方只加一块普通原版石头挡上方。
  每次派发及真实右击时，对同一实际伙伴调用未修改的 Aim.use，要求实际选择 NORTH、无软障碍；再检查其它五面的 Sight.use 均不可用。
  地形不符或其它面可用就拒绝，并预查瞄准轨迹没有可选实体。事件发生时另外从实际摄像头读原生 Crosshair，必须真命中这台机的北面；给主人复核时只读块视线与距离。不给合成命中、不修改寻路。固定布景只在一次性新档。
- 用实际 fixture 主人与伙伴绑定后，按 stageFixtureToolAndRoof 种入一个未改的原装默认栈。
  这是唯一的预置物；前后记录同一伙伴包。原版 use.block 自行拿取，移动槽与道具总量不混淆。
- 现有 SharedFixture 的 ToolDispatcher 仅接一项 ConfiguratorCase Program：
  服务端 prepare 在 policy 写好之后，客户端 call() / sink()，逻辑服 verify()。
  真 Lua 首次只读必须得到 OUTPUT，中间只调用一次原生 use.block（不传 hold），最后只读必须得到 INPUT_OUTPUT。
- 事件监听只有限幅/观测作用，不伪造、不触发包、不解除别的监听者已经施加的拒绝。
  同一原生实际伙伴针对此方块、原装默认模式、实际北面、真正潜行和主手才允许；
  复核双 UUID 原生权限、距/视线、已批准原地同一实体、旧值及全部原生配置。错面、重复、状态变化立即阻止。
  逻辑服实际服务结果必须确认那一面只走了一格、其他五面和资源、禁面、auto-eject、朝向全等。
- 保留这次唯一原生成功后，关闭 CraftAI 作用域，再发一个原装交互试验。撤权后，必须观察到一次主手失败与同一目标、同一北面的一次空副手正常回退失败。
  两个事件都在原装道具动作前真正取消，不伪造成成功、不允许额外点击；Lua 跨拒绝继续查得 unavailable，机台保持成功后的一格变化。
  这是 CraftAI/现场测试护栏撤权，不是撤除 Mekanism 独立权限。两案复用一个世界和伙伴。
- 用独立关闭验证器确认真实伙伴存档、OS 锁和 Anvil：必须只有 ITEM RIGHT 模式从 enum 4 变 7，
  不能使用旧菜单 fixture 要求恢复 stock 的断言，或把旧菜单 verifier 放宽处理两种场景。
  Configurator 单点只向前；不以重复点击冒充回退。所有操作只在新隔离档，不接正式档。
- 审核后只向此前不存在的 `qa/mekanism-configurator-companion-live` 分支推送这个 exact 源码；
  旧分支、重推、手动触发、重跑均拒。仅 contents: read，零 Secrets，不上传日志原文、JAR 或存档。
  与菜单工作流彼此独立，旧菜单可用结论不是这一轮的证明。

离线验锁定版本编译、真实 MineAI Lua VM 跨拒绝继续、单次限幅和独立闭档/坏输入反例。
真实游戏内 Lua、潜行、实际身份、原装 Mek 修改及保存尚未运行。
