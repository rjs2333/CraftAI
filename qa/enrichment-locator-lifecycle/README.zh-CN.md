# 可信宿主生命周期和真正的 Lua：隔离候选

本次不是 Java 试件自己调用 enableLua，也不重跑 50644873252 的脚本 2→1 对照。正式默认目录和正常游戏存档不动。启动仅在 QA 明确双开关、精确新档路径时允许。受信宿主是同包 overlay 的 LocatorNativeLifecycle，独立监听 NeoForge ServerStarted、真实 Numen 登录/退出、ServerPostTick 和 ServerStopping。真实同伴登录后，还必须由隔离宿主批准文件明确包含同一档、在线主人和实际已经登录的那个伙伴 UUID。文件在新档 serverconfig 内，非 Lua 输入；Lua 不认识开启、续期或授予路径。

可信生命周期在真实逻辑服中检查 Observer/bag 策略未变、授权主人和伙伴对象确实在线、真实 ServerLevel 匹配、资源管理器和配方管理器当前对象。每个明确世代只消费一次，旧许可重放不续租；到期按单调时钟，撤回文件/权限、换主体或世界、退出/停服均关闭。同一隔离任务中资源发布只认真实 ResourceManager/RecipeManager 对象变化；通用正式数据包 reload hook 未做。读取采用真实原生权限/Mek UUID 双门，完全不由 Lua 提供授权世代。未能建立来源时 withheld。

## 新单档的实际验收步骤（本地尚未运行）

一次创造超平坦、真实短名伙伴完成同 UUID client ACK，实际客户端 ToolDispatcher 用独立 literal Lua envelope 跑正常 read 与另一个 recall；每条都验证 started→一次指定函数→ended→finished→settled。试件只调用这些 Lua 和写宿主许可文件，不直接拿原生配方作答，不联网调用模型。宿主 Probe 独立提供真实 Bridge 采样计数。

| 案 | 通过条件 |
|---|---|
| 许可1 read、独立 recall | 2 个正常 Lua 回执、2 次新的原生采样，都是现行铁矿路线，不用任何登记。 |
| 删除许可、放回已经消费的许可1 | 两次真实 Lua 都 unavailable，采样仍是 2。Observer 来源本身仍开启，用来隔离验证 host lease 的确关闭。 |
| 合法许可2 | 空 Store 的 recall 必须拒绝且仍 2；新的正常 read 成功，累计原生采样 3。 |
| 许可2 自然到期 | 文件仍在，真实单调时钟到期，Lua unavailable，不增加采样。 |
| 许可3 故意给别的档名、再故意给错误伙伴 | 两次 Lua unavailable、generation 仍 2、读数仍 3。这是实际宿主拒绝**错误世界/伙伴的许可**，不是实际第二存档开关或身份替换。旧 Fence 的独立替身已核真实对象换绑条件。 |
| 正常退出 | 宿主许可文件已消失，独立读取真实新档 level.dat、同伙伴 NBT 库存与 session.lock；原始日志和真实 UUID 不上传。预期 9 次 Lua/3 次有数据/3 次真实采样/0 模型。 |

建议根未来用独立新 ref 首次 push 一个 keyless Actions run，单次启动 .267 原生客户端，不再跑之前自动定位的步骤量对照。当前只有固定依赖编译、宿主 permit/代次/单调计时替身、源码与闭档拒例；真实 ToolDispatcher 运行、实际登录/结束事件及新游戏都未发生，不能预报绿。物理第二个隔离存档，若需真正验证，另行单次从销毁到新建，保持不使用生产存档；本轮单档不能同时证明另一个存档曾打开。

## 怎样接正式，而不提前开启

1. 先通过上面的隔离正/反例，确认真实登录事件、ToolDispatcher 绑定、宿主安装与关闭和失败计数。先复核管理员不可越过原生 UUID 安全语义。新接口仅是富集仓限定铁粉，不外推机型。
2. 替换 QA permit：找正式本地主人显式批准来源、真实 companion ownership 与 scope manifest。当前 Observer 仅隔离策略，不能把这套测试文件信任直接推广。正式审批须有可信递增撤权世代、对版本/权限不确定时 fail closed；同一采样间未捕获的 A→B→A 不可宣称可发现。
3. 提取正式资源发布/重载确认钩子，独立验证在调度线程的排序；实际装置身份与实例须真实重建换代。用真实 lifecycle 停服、退出和实际换档的存活与无重复释放证据。任何许可到期、世界切换、身份换绑不继承旧句柄或旧 Store。
4. 外部模型、生产存档、正式桌宠先不接；对方策略明确授权，再考虑产品级开关。默认工具目录无本接口，QA 同包覆盖不属于正式发布。
