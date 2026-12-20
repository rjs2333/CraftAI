# 觉醒合金的真实 MineAI Lua 库存验收

仅供隔离 GitHub runner。使用标准 ATM10 8.7 ZIP 的 SHA 固定原文件；按官方 manifest 安装 10 个确切第三方 JAR，提取两个原注册脚本和原星坛脚本第一条完整觉醒配方。第一条配方正文原字节不改；其余未测试配方不装。见证从真正逻辑服 RecipeManager 的 MI 配方产物拿 ItemStack，不读 CraftAI 候选常量或仿造正例。见证不搭机台，也不产合金。

新建隔离超平坦单人生存档和临时 MineAI 身体，真实调用三次 workshop.atm.awakened_alloy()：
1. 普通 7、确切觉醒 1、同 ID 不同组件 9（同名无附魔 2，附魔无名 3，原样加 Lore 4），非合金 32 不算。原版参照 2，缺口 1。
2. 空主背包和快捷栏，三类均为真 0，缺口 2。
3. 把混合库存恢复但关闭观测授权；只回 unavailable，无泄漏（计数和时刻为 -1）。

逐份核对实际 MineAI ToolDispatcher 的 Lua 开始/单函数调用/结束/回执，再独立复查主背包每格计数和真实组件无变化、授权文件不变、未生成库存历史。正常退出后再用独立解析器按私下记录的同一新助手 UUID 读取实际 playerdata NBT，核对六个槽及普通、觉醒与三个反例的组件关系；两次检查 session.lock 已释放。level.dat 单独存在不够。上传量仅为固定白名单收据，不发布存档、原始日志、凭据、第三方 JAR、脚本或真实模型调用。

根确认后，只在 rjs2333/CraftAI 的 feature/atm-awakened-alloy-live-codec 分支推一次，精确过滤的工作流自动启动，无需合进 main；只读权限，不配置 secrets 或可手动触发入口。发生错误时公开只输出固定阶段和错误码，原始日志留在临时 runner。任何原配方/固定依赖、游戏端回执或正常保存失败都不能称通过。只验 .267 薄切片；不代表完整 8.7/.268、生产、配方修改或带额外组件能否投料。


## 旧启动超时后的定向恢复

旧验收 50627058813（job 156217246888）完成原包与固定版本预检、产品构建和夹具编译；真实 launcher 5 分钟后以 124 结束。没有阶段收据，不能推断游戏、原配方或 Lua 走到了哪里。

新候选对照 Test-Lab 50621265994 的游戏中间 job：保持 .267 official version-file、HeadlessMC RC9、Java 25 外层 / Java 21 游戏、3G、Xvfb 与 5 分钟上限。复用成功入口的最小 env -i 白名单、显式 JVM 模式，并补齐 Xvfb 相关的 xauth / Mesa Vulkan 依赖。改用无需城镇或寻路的超平坦，仍只打开一次并按原顺序跑同样三案。没有新的账号、Key 或模型。

本地验收器只打印阶段常量：是否进夹具构造、启动参数收齐、首客户端 tick、标题页、请求开档、首内置服 tick、原配方与助手、三次真实 Lua 和保存/关档各阶段。阶段检测来自已过的 Test-Lab read_bridge_diagnostics.py 方法，限制日志读取且不分享路径、UUID 或原始行。缺省枚举不等同于任何阶段已成功。首次失败只按可见的阶段归因，不盲目延时或复跑相同提交。

## 首个 Lua 调用的绑定修复

第二次 run 50628325264（job 156221231419）已达到真实配方产物、召唤助手和 mixed_armed；旧代码没有实际 dispatch 的日志，也是在发布给客户端前打印 armed，因此不能说请求已发。同期 Powah 50628367426（job 156221347470）使用同样的原生 ToolDispatcher，但首个调用前助手是空背包，五案全部正常。此差异是具体修复方向，不等于已证明超时根因。

这里复用 Powah 的居中召唤方式，先等客户端按同一个 UUID 从真实游戏跟踪到刚登录的助手，再由服务端填入原有六格测试物品。使用空选中槽 8，锚定同一个伙伴，不让首次绑定与设备更新交错。任务先发布后标 armed；只有真实 ToolDispatcher sink.started 回执才标 dispatched。中间门即时检查，不固定等候；如果客户端无法绑定则限时明确失败。游戏启动上限、原觉醒配方、三案、回执断言和退出后的独立 NBT 校验都不放宽。


## 第三次试件拒绝：MI 首登手册

官方 50629965883（job 156226293130）已达到游戏、原包有效产物和助手召唤，但旧试件自身的空背包先决断言错误拒绝了刚加入的助手；无 Lua 调用，正常关客户端不计测试通过。

确切依赖中的调用链：MineAI 0.1.4 内置 SDK CompanionFactory.java:58–59 通过 PlayerList.placeNewPlayer 创建真实登录玩家；NeoForge 21.1.267 PlayerList.placeNewPlayer 字节码 1006 调 firePlayerLoggedIn；Modern Industrialization 2.5.14 的 MIServerConfig.java:63–66 默认 spawnWithGuideBook=true，GuidebookEvents.java:38–43 给首次登录 UUID 调 Inventory.add(MIItem.GUIDE_BOOK)，没有过滤 NumenPlayer。其 MIItem 注册名为 modern_industrialization:guidebook。Powah 薄切片未装 MI，且从未断言启动库存为空。旧回执只证明非空，没有逐项数字；新入口只有亲眼见到这个确切默认物才输出固定枚举 initial_mi_guidebook_seen，不公开原始库存。

绑定前允许任意启动库存；有空快捷栏就只调整测试伙伴的选中槽，满栏时不动。真实客户端同一伙伴 ACK 之后，才由一次性夹具准备三案的既定槽位。关闭之后的独立六槽、组件、身份和锁检查原样保留。


## 客户端绑定超时的协议比对

50631033801 / job 156229626537 真的看见 MI 手册，但仍卡在客户端绑定，没有 Lua。旧夹具给 GameProfile 的名字 AwakenedAlloyLuaQA 有 18 个 ASCII 字符；已通过的 Powah 名字只有 13 个。锁定 Minecraft 1.21.1 PlayerInfo 通知 ADD_PLAYER（ClientboundPlayerInfoUpdatePacket.Action 源码 93、99 行）的编解码两端使用 16 上限；MineAI 不缩写 GameProfile 名，客户端跟踪只接受已经加载的实体。旧日志没有直接记录编码异常，不断言运行已修好。新候选仅使用 12 字符的 AwakeAlloyQA 并在夹具入口验证长度；等待门、初始手册、官方配方、三案和存档门不动。


## 真实 Lua 已绑定后的签名修复

50631873248 / job 156232280570 已绑定同一伙伴并执行首个 Lua，返回 `signature_unavailable`，这是签名未解码，不是观测节拍陈旧。原始 ATM10 8.7 名称的内部样式结构保持不变，外层 `minecraft:custom_name` 改用 1.21.1 ItemStack `FLAT_CODEC` 所需的 JSON 字符串。

`test/NativeAlloyCodecCheck.java` 可在 Java 21 以已装 .267 客户端的原生运行库和 CraftAI JAR 编译、运行 `longlong.worksite.NativeAlloyCodecCheck`（不启动客户端）。它用原版占位 ID 验证旧格式拒绝、新格式的整套原生组件等同性及四个反例；不代替原包同档三案和独立存档检查。
