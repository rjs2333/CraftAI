# P0 交货接线：最小原生放货

这是受控的原生 TAKE、PUT、FEED 组件，不是自动产线。该版本不会让同伴自行寻路、开菜单或擅自连续投料；正式桌宠与真实主人绑定单列。无可信 owner host 事先建立绑定时，全部入口都回 unavailable，不能通过 Lua、桌宠提示词或 Observer 测试配置自授写权限。

## 固定 Lua 契约

入口共用六个顺序参数：64 位小写十六进制订单 ID、目标箱 x/y/z、准确物品 ID、箱内目标总量。三者都只认同一订单本来绑定的箱与物品，机器坐标和许可在可信游戏主体，不是参数。

- workshop.delivery.submit(id,x,y,z,item,target)：接受已绑定订单，不派动作。
- workshop.delivery.status(id,x,y,z,item,target)：读取实际最新库存或已经独立验过的完结回执，不派动作。
- workshop.delivery.advance(id,x,y,z,item,target,action_id)：让真实 MineAI 原生许可流程批准至多一次单槽放货。必须已 submit，原版同伴打开的目标单箱/木桶菜单仍是同一个对象。授权前后都核对真实对象，退菜单、换箱或换档不补发。action_id 是宿主为实际动作固定的 64 位小写十六进制字符串，重复使用只查询；已结算的局部交货允许同订单的新动作，未知动作不允许换 ID 盲试。

返回 id、state、item_id、quantity、remaining、companion_deposited、unattributed_known、unattributed_delta、reason。数量的 -1 是未知；未归因差量只在 unattributed_known=true 时读取，可以为负；完成回执 reason=completion_readback 表示过去已经验收，不承诺后来箱里仍有这么多。当前实际 PUT 不签发排他来源证明，因此 companion_deposited 仍未知；测试替身仅用来验证真正排他回执就绪时如何记账，不会上报桌宠自行生产。

## 从真实 owner 到一次放货

受信的原生宿主以真实 ServerPlayer、NumenPlayer、活跃 Level、精确箱/机 BlockEntity、同一命令的允许目标和可撤许可建立 MineAiDeliveryChestLane，再作包内 DeliveryOrderApi.bind。该方法不是 SDK 工具；许可只能来自用户明确批准的宿主路径，失效时先撤租约再 unbind，不能用隔离配置或假测试回执开权限。正常调用使用该真实同伴的 ServerCall；已批准的章只随这次请求存在。

锁定 MineAI 0.1.4 的普通异步 GuiItems/Transfer 记录没有在请求时保存原始菜单；执行时才取当前 containerMenu。在同菜单授权前后，候选额外核对原生 MenuOrigin、当前 ChestMenu 和同一原生单箱、空鼠标栈、真的同伴包来源、精确组件和剩余量。随后调用同一个 MineAI 自带的 ContainerOps.step；不用原生容器 setter、不伪造输入或封包，不把锁定的内部菜单单步称为通用公开 API。转移前后同刻再读库存；未证回执不自动补发。

## 同档最小用例（未做实机）

1. 在真实隔离 .268 单人档创建一只单箱和一台富集室。箱先放 2，同伴包内放目标物 6 件；台架按真实世界创建、真 owner 显式许可。先 submit/调用原生读取，剩 6。玩家真正补入 2 后只允许刷新出箱 4、剩 4；该差量不记桌宠。
2. 让真实同伴通过原版/原生交互打开目标菜单，再由可信执行器按固定契约 advance。应观察真实原生授权回调和同一原始 MenuOrigin；同刻读回箱 8、包减 4。两路回读只证明箱实际达到 8，本版故意不证明排他来源。保存退出后独立读取箱原生 NBT 和锁。
3. 同一个隔离档另开一单作负例：更换同位置的箱、不同菜单、撤回许可、空手、同名不匹配组件、箱已满/目标已达，分别显示未送或空读，任何一项不得写替身箱。重复 advance 调用不得再发 native action。不要在此轮加独立取料、投料或模型。

## 同一订单的 FEED（待实机）

workshop.delivery.feed(id,x,y,z,item,target) 只对同一已接受、带受信食谱原料配置的订单开放；材料固定为本次已授权的原版铁矿石或粗铁，目标是标准铁粉变体。逻辑服同刻核箱、同伴已有铁粉、真实机台原配方、准确输入与产物槽、原生供电与进度；空闲且箱确实仍缺一整批时才允许一次投料。仍需原生 MineAI 许可和原菜单对象/箱/机身份复核。收到 fed 要求同刻目标输入槽增加相应原料且伴包同槽减少，只能证明投料，不能写成已生产或已交货。未装机、已有待处理原料、已有可取结果、缺电、容量不足、当前配方有歧义均不写。闭档与原生产物见证交给同档 QA；默认未绑定所有操作返回 unavailable。

### 当中的 TAKE

workshop.delivery.take(id,x,y,z,item,target) 使用同单同机、真实同伴当前打开的标准富集室；原生 MOVE 之前还需要 MineAI 对准确 Action.take 的授权。产物只能整个栈放一个同伴包槽：货款缺口、此前已持有物或同一个包槽容量不足就不动作，不把余料留光标，不试图放回只出不进的槽。先接手原有输出，成功 FEED 后再可取这一批真实新输出；两个 TAKE 步骤各自只请求一次，未确认不补发。收据 taken 只说明进包，不能当成已生产或已交货。
