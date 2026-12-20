# owner→Lua 薄档首次失败：证据和诊断候选

官方 50658432217 / job 156315591594，真实 HEAD c7e8e53ea1823776ebeee8b70a71d4a04723e8cf。首次推送门、17 锁定依赖、resolved profile、产品、见证、dry-run 均过。从 17:45:09.517Z 启动阶段到 17:47:37.744Z 固定 FAIL，148.227 秒；官方列表无工件。旧 runner 清掉私有原日志和临时存档。此次不能证实真正进入档、窗口接收、取消、owner 绑定、首条 Lua、F7 或关闭是成功/失败。148 秒不等于独立驱动自身 270 秒无请求/部分请求上限；与约 23 秒启动加 125 秒夹具总门相容，但历史记录没给出标题时间。单次 Lua 客户端/逻辑服回执门各 15 秒；完整输入后 supervisor 等客户端退出最多 60 秒，末尾也可由 NBT/锁读回拒绝。单靠耗时不判根因。

本提交不改五个判据、不改权限和预期顺序、不改首推门，不修未知问题，完全不做旧 run 重跑。新固定行只区分：
- supervisor：预检、pin、profile、claim、启动、输入、等退出、退出码、只读关档；
- driver：接受的 0–5 个键鼠阶段、真实 window / PID / focus 原拒绝码或超时；
- game/UI：mod 就绪、请求世界、真实 integrated server、同伴设定与客户端识别、关闭/确认框、明确撤权发出与实际发生；
- binding：是否触及 opaque owner adapter、其握手成功/拒绝（不是业务授权成功报告）；Lua：五个明确 case，最后一个实际 SDK 事件，含 ended 观察与实际 OK、finished/settled 入点、回执核验以及固定期限/计数失败；
- closeout：回执顺序/计数、真锁、无旧权限文件、NBT 与不变库存的最后通过阶段。不得输出原 UUID、路径、Lua 文本、模型或异常正文。

固定阶段/动作数量只诊断不可当成功证据。五次真 ToolDispatcher Status.OK、原 owner F7 撤权、原生配方采样增量、实际双停服、同伙伴闭档锁/NBT 仍沿用原独立验收器。黑盒离线反例涵盖缺路径/错误 pin、Popen、窗口 wrapper 提前退出、SDK 不完整、坏 gzip/UUID 和伪造/重复/悬空链接日志，不登录或运行游戏；若批准追加诊断，须另配新 ref 的一次性父树门。

## 审核后的唯一诊断 R2 首推入口

真实旧失败 HEAD c7e8e53ea1823776ebeee8b70a71d4a04723e8cf、树 9bbcd1febf837f50b734be4ac851c50a86c7896c 是唯一直接父。仅全新 qa/mekanism-enrichment-owner-lua-seam-diag-r2 分支首次创建 push、attempt 1、全零 before、after 等于 HEAD、GitHub-hosted 和干净 checkout 的 11 个普通文件名册；原 scope、原 seam 工作流不动。旧 ref、更新、重跑或旧临时目录/标记不许重用，R2 的 home/arm 与前一版不同，同目录经原子 claim 只能执行一次。没有把删除重建 ref 当重复运行的机制。

运行实际只输出原固定 gate/preflight、游戏通过后的 scope 收据，或失败时一行规范化固定枚举加接受动作数 0–5，再加固定 FAIL；无私有 UUID、绝对路径、窗口详情、原始日志或存档上传。阶段 symlink、未知字段、伪造和重复诊断行均拒绝，先严格验证用原目录和一次性 arm 才读 sidecar。练习不改应用源码、普通 Lua 和所需证据，以保留五次真实 SDK OK、唯一 owner 撤权、双停服、原生关闭锁和 NBT。

## R2 已达真实取消，主动确认仍待收口

官方 50660651308 / job 156322431222，精确 HEAD cb88061128d411ac4027eefcc20612743d74cd5c。accepted=4，case=cancelled/callback=validated，fixture=client_initial_deadline。由源码可确定：客户端显示第二个原生 ConfirmScreen 并提交 Yes 点击坐标，第一份实际 Lua 已 Status.OK 正常拒绝且原生配方样本为 0；此时没有第二份 Lua、F7 或关档证据。X11 click 命令返回不是游戏按钮回调。binding=none 只界定未进入 typed attach，不能区分回调未分发、Yes 未接收、客户端主体变换或原生 owner/射线/机台门在 attach 前拒。R3 与此处使用相同的按钮中心、GUI scale 和 X11 坐标方法，R3 真过；R2 先多做一次取消后的 Lua。历史没有捕捉按钮接收，不能把错坐标或权限失败写成已经证实的根因，也不改超时。

新见证收紧游戏内确认握手：锁定 .267 的 ConfirmScreen 首先建 Yes；Screen 会按输入类型设置实际初始焦点，不能无条件 Tab（已有 Yes 可被移到 No）。若未焦到 Yes，最多一次原生 Tab。两路都只在同一个 ConfirmScreen 的真实 Yes active/visible 且正获焦才让已通过窗口 PID/焦点门的 X11 发原生 Return。Enter 的 ScreenEvent.KeyPressed.Pre 再确认相同 screen/按钮焦点；误投和重复取消，两路都不直接调用 onPress 或回调。第一个授权 Lua 需要合格原生按键观察。离线替身复现已有焦点不多发 Tab、未聚焦只一次 Tab、旧坐标点击拒绝；锁定源字节码和见证编译均核过，未实测新握手。

另有固定 approval 枚举区分客户端展示、Yes/拒绝、上下文失效、服务端 owner/伴侣/射线/机台/lease/typed attach；不授新权或代替实际验收。保持五真 Lua Status.OK、真实 F7、读取计数、NBT/双停服与同伴锁，不改窗口 PID 门或任何超时。输入现在最多 6（可无 Tab）。只冻结本地源码；旧 workflow/旧首推 gate 不改，若审核后另开实机只能接唯一新 ref。

## 只跑一次、隔离的确认 R3

唯一直接父为已经存在的真实 R2 cb88061128d411ac4027eefcc20612743d74cd5c、树 72dee2f61e774a5269c50059390d3a91decaacee。仅全新 qa/mekanism-enrichment-owner-lua-seam-confirm-r3 的首次创建 push、attempt 1、零 before、after 等于 HEAD，GitHub-hosted 签定 18 个普通文件名册；旧首推及诊断 R2 工作流保持原样。R3 用独有 home/arm/supervisor 启动标签，旧 home 与 arm 即使未领取也拒，每份新 arm 原子只领一次。公开输出只为固定枚举或固定证据，不上传档。

允许的确认仍是真原生行为：同一台 Minecraft X11 窗、PID/祖先/argv/实际焦点均通过，而且 ScreenEvent.Pre 在第二确认框 ui4–6 拦截 Space 32、主 Enter 257、小键盘 Enter 335 和坐标指针激活；唯一例外是 ui6 时原生活动窗/同屏同真实可用可见 Yes 已获焦、首次普通 Enter 257。初始 Yes 已获焦不 Tab，否则只一次 Tab；错窗、失焦、早到按键、重复均不产生受保护确认。QA 门不改生产 UI 的普通原生交互。记账 accepted=6 有效而 7 拒，五次 Lua、真实本地主人 F7、NBT 和原关档顺序不缩水。当前无推送或运行。
