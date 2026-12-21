# CraftAI .268：一档十八案候选（未启动）

这份 QA 只安排 **一次** Minecraft 1.21.1 / NeoForge 21.1.268 / MineAI 0.1.4 超平坦新创造单人档。使用与 [旧九案 50707500178](https://github.com/rjs2333/CraftAI/actions/runs/50707500178) 相同的八个官方 runtime Mod 文件（四个模组及四个依赖）。旧九案已经在**旧** e430892a… 产品上实测；不能替代新 Ars 或 SkillForge 的实机。

候选唯一产品父是公开 #14 `7a3b1cae8115614d1b5ad2cce06478be24362646`，树 `af6b9b9bc21052c3c9407de12a7d32129d6438b5`，其上游 main 是 `3a191301e99adf0a9174710b6fdd67abb11f6e13`。脚本导出这个精确商品源码重建，产品 SHA-256 `7042a3522e7c2fd716b6c0c4e5e63f98150618766fbbd6a29a8b18e793bdab4f`；独立见证 SHA-256 `0e199f68b7e875c0e671ff67e42f428ece997e3c76532b4c9216a91a5effa4f6`。不同时安装旧产品或 .267 profile；不附账号、Key、模型调用、正式档、LAN、完整 ATM10 资源。

## 本次修复边界

[前一轮 50710508401](https://github.com/rjs2333/CraftAI/actions/runs/50710508401) 已真正通过前 8 案，首个 HEAT 在服务器 ARM 失败，未完成 18 案或独立闭档验收。源码可确定：集成共享许可是 Mek 3 个原装精确格加 Ars 3 个精确格，而旧 HEAT 准备器还要求独立模式的 3 格。此处只修 QA，使 HEAT 核对全部六个具体格（仍拒漏、加、重复、错误坐标和另组 Forge），并记录固定首失败与原生进度。Forge 与兼容范围仍互斥，全程只实际撤权一次。另按原版首次发书行为加固 Ars 预置：原热键槽不空时只临时选择已有空槽，保持书、库存、权限和原版三击，异常也恢复原槽；上一轮未走到这一项。产品不改，旧 ref 不重跑。

## 场景与拒绝门

1. 保留九案：Powah 和 Ars 只读布局、AE2 本地线缆、Mek 富集室六面、原生未绑定 HEAT、真热能力但不可配置的电阻加热器、旧 Mek 结晶原配方（1000→1），再加两条撤权后的原有拒读。
2. Ars 新增五案：正式原装罐空 0/10000、正常创造交互准备的部分满 3000/10000、遮挡应未知、创意罐不支持、撤权后不可用。正常填充仅是 fixture 前置，不是产品写操作。
3. SkillForge 新增四案：真实 MineAI scan 识别独立 Powah 球、依据该观察编译单次调用的 Lua 并与原生配方/剩余 FE 对账、识别原版熔炉后询问实时压力（`LIVE_BAR`），因缺这项原生能力明确拒绝（`need_native_capability`），不编压力数字；不涉及熔炉配方、全局撤权后双检查无原生读取。使用 QA-only 单次票据，不往产品 JAR 注册自编接口，不算模型自主学习或任意机型能力。球和炉的 fixture 没通电；不会生产或消耗材料。
4. Forge 三个获准案例在 AE2 后、Mek 和 Ars 正向前完成，只允许 Forge 两个固定格。随后切回旧兼容站点，唯一一次关闭权限时要求现场前后文件除 enabled 外完全同一范围。接着完成原有拒读，最后只在 **已关闭** 状态下回到那两个固定台检查 Forge。没有后续重新授权；原生复核、持久化内容、同一伙伴库存、一次正常保存及会话锁释放均需通过。
5. 复用 9b42d8f 的独立 Linux 进程组监督：包装层先退亦跟踪自己的后代；自然退出不发信号；超时 TERM→15 秒→KILL，另设确认上限。无法证明停止则保留隔离目录、不判通过；不碰外部进程。子进程、Bash 首推拒绝与清理边界都可离线复验。

## 复验

- `bash qa/workshop-268-live/test-entry-cutoff.sh`：只执行固定首建协议、三层 Bash 拒绝与真实无害进程反控。
- `python3 -B qa/workshop-268-live/materialize.py --shared <2c61f63c 的共享模板路径> --inputs <锁定17项.268 SDK> --product <7042a352…产物> --mods <锁定八码> --output <新建目录的位置> --stage-runtime`：不打开游戏，构建见证、真实 MineAI SDK 的 fixture Lua VM、关闭回执与原生 NBT 离线正反控。
- 实机授权后只首建 `qa/workshop-268-ars-skillforge-one-world-r2` 新 ref，匹配产品父、当前 HEAD、官方 GitHub-hosted、push 事件、非强推和首次尝试。不能从 main、旧 ref、再次推送或重试运行。新例必须在 GitHub 实际作业中逐条过，不能拿本 README 或离线 fixture 当作结果。
