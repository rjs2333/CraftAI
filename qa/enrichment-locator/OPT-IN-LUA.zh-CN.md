# 富集仓定位：默认关闭的正式 MineAI Lua 接缝候选

旧的同档自动记位置已经过 [50644873252](https://github.com/rjs2333/CraftAI/actions/runs/50644873252)：共享真实桥、隔离双 Store，控制 4 步／自动 3 步，真实桥 7 次采样。那轮 Lua 与模型都是 0。本候选不重跑动作省步对照；只交新 Lua 入口、默认与 lease 边界，使用本地 Java/MineAI SDK。未改正式存档、桌宠、模型 provider 或联网。

## 一次授权，之后正常查询

- 默认无启动开关时，Observer 不向 MineAI 增加新条目，旧 catalog 程序/动作与注册表逐项一致。可信本机 Hoster 在独立启动时显式设置 -Dcraftai.learning.enrichment.lua=true，才增加这个命名空间；单有开关但不到实际授权的一只伙伴，任何观测仍不可用。
- 安装者只能是本机受信 Java 路径，逻辑服线程上调用已受审 MekanismEnrichmentHostBridge.enableLua(Duration)。须确认当前原生 Observer/bag 授权及可用的真实世代，持有关闭句柄；不要把开启动作交给模型或 Lua。只接受 1 秒至 30 分钟有限租约，单调时钟过期立即拒绝，不靠下一次游戏 tick 才锁。不同 ServerLevel/实际伴侣对象、scope 变化/扩权/撤权、授权世代变化、tick 倒退或关闭均拒绝旧 lease，不自动续期。每次重新授权开一个空的 Lua Store，不能继承旧位置。
- 只读 Lua 名称为 workshop.enrichment_locator.read(x,y,z) 和 workshop.enrichment_locator.recall()。正常 read 通过现有模块成功时就顺手记实际坐标与安装实例，无独立登记/探测调用，不写配方、材料、NBT 或笔记文本。下一任务 recall 一步拿新结果，仍执行当前权限、原生块实体和配方查询。若任务明确给另一位置，就只读那里，即使失败也不会跳到记住的位置。
- 正常 Lua 只看到当前配方 ID/输入/数量/声明产物，或者固定状态和空值，不暴露坐标回显、主人/同伴 ID、登记票据、历史配方或执行许可。Lua 不可自行激活、延长、变更世代、投料或操作机台。
- 本候选只接经验证的 Mekanism 10.7.19.85 富集仓和限定铁粉用例（.267）。不外推到其它机型、配方、整合包或跨重启。生产默认包不需要 Mek 可选依赖；只有受控 QA 编译叠入同一 CraftAI artifact 的 typed 适配器才有对应桥。通用产品还未证明自动可靠的授权世代来源，缺来源即不挂接，不把当前快照或墙钟伪造为代次。

## 证据与下一次最小真机

本地 SDK 的完整不启用 RegistryTest 可核清旧目录无差异；单独启动的 SDK JVM 启用后，实际 MineAI Lua VM、真实 ApiRegistry 与参数/回执 codec 能解析两个函数。真实 SDK ServerCall 的无身体拒绝走正式处理函数；正向脚本使用同一个生产 selector，再接内存替代的原生端口。TTL、实际对象/世界身份替换、授权 scope 扩大与撤销、原生授权代次变化、tick 倒退、老 lease 不反活均有离线拒例。现有真实原生桥已独立实测，但**没有**在这次新 Lua 入口下启动 Minecraft 或调用外部模型。完整固定 .267 Java 编译、可选 Mek typed overlay 编译与 SDK/Lua VM 通过不能涂成新 Lua 实机绿。

下一次如批准只需做独立边界验收：先用同一真实 ToolDispatcher 上正常 Lua read 和一个新 Lua 回合 recall 做注册/授权后的取样，确认无第三个登记操作；再使短 lease 过期或真实撤权，及替换同伴、实际 ServerLevel 之一，保持旧会话不能越过许可。明确坐标错误不回访旧机。只核真实 SDK dispatcher 的调用生命周期与桥的原生证据，不把旧 2→1 对照重跑，也不触及普通游戏档。保留有界、无模型的 .267 fixture。不宣称真实模型主动学习。
