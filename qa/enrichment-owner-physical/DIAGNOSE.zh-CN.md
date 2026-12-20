# 首轮 owner physical 的固定诊断：待独审，不自动重跑

官方 run 50652867925 / job 156298143513，精确提交 6155614ba90f3741b57b60eb91bbfa4e34f35491。依赖、profile、冻结产品、见证、dry run 都过。16:53:12.001Z 打出真正启动阶段，16:57:42.951Z 才给 owner_physical_window_or_input（约 270.95 秒，符合输入驱动原定等待上限）。旧公开码没有请求序号/阶段，不能据此说是 native 认证、Xvfb PID 或焦点；也不能断定 JVM 从未打开或 A1 已进。X11/PID/焦点等一旦执行到相应分支，通常会较快拒绝。若最后一个请求恰好在时限附近到达，单看全局时间仍不能严格排除此类故障。旧 runner 的私人日志按设计没有上传，退出已清理，不试图追索。

## 新增的有限证据

仅在失败或日志内留一行固定结构，例：DIAG owner_physical reason=zero_request_timeout accepted=0 child=1 phase=aim_seeded world=0。不是本轮实测回执。

- reason 区分首请求超时、部分请求后超时、wrapper 退出、私有 X11 查找状态、窗口 PID/祖先不合、焦点不符/归属变化、错误点击或协议。accepted 为已完成的本地输入调用次数 0–10，不表示 UI 已接受，不是授权次数。
- child 表示在本次启动器的有界直接/间接子进程上采样见到精确 JVM 参数；未见到不证明从未有。绝不输出 PID、参数、路径或窗口标题。
- phase 来自测试夹具的固定枚举：模组就绪、首 client tick、标题界面、请求开档、真实逻辑服、主人、建机台、原生同伴、客户端恢复、瞄准、实际焦点命中、确认框、授权与退出。world 0/1/2 仅表示 A1/B/A2。保留旧 scope 判据及旧 handle 零原生采样不变。
- 私有文本单次有界读取，拒绝重复/未知/夹带/超长/符号链接，公开只重建单行。没有下载私人日志、上传存档、传出键鼠参数。此处无正式 Lua/模型/配方。
- 原 PID/窗口唯一/焦点/归属复验及游戏退出、启动时限均不放宽。旧工作流及其分支过滤原样保留；后文 R2 使用单独新 ref 和独立启动前门，不重跑或改旧 run。

本地仅用受控替身复现无请求、部分输入、查找失败、错 PID、错焦点、焦点后归属变化、wrapper 退出；仍是未启动的见证和四固定 JAR。

## R2 的额外证据和启用范围

- R2 新 ref 只认 qa/mekanism-enrichment-owner-physical-diag-r2 的首次创建 push、attempt 1、精确父 6155614 及其树/名册；原首跑 workflow 内容不动，旧分支或旧 staging 目录/标记不被 R2 接纳。四份 JAR 每个固定 SHA 均拒绝缺失/改动，验证完后同一新 staging 只能原子领取一次；不能删除分支重建作为自动重试。
- java_exec=1 只表示本轮启动器唯一启动代、专属会话及后代树中，采样到实际 Java 21 可执行文件（inode+device）；不算游戏主类已执行，也不能代替 exact JVM argv、真实窗口 PID 或焦点门。java_exec=0 仅为未观测。旧 child 字段仍只由原 exact argv 验证。
- 同一个真实 QA mod_ready 事件先分别向 stdout 和 stderr 打印并 flush 两个不同固定 token，再写 sidecar。日志扫描只给 mod_out / mod_err 两个是否命中的布尔和 log_complete（是否扫描到私有文件的末尾），永不输出原内容；有 mod_sidecar 但未见 token 只表明未在采样流捕获，不断言 HMC 一定重定向了它。无子进程/缺 mod/仅日志未捕获与进档阶段都能分别定位。
- 外层没有收到合规 JSON 等价固定行时输出 supervisor_missing，只代表没取得可信诊断，不预先断言为何 Xvfb 死；显式 preflight、JAR digest 和 Popen 拒绝也有独立码。X11 搜索 exit=1 之后只读查询显示几何，区分健康空搜索、X11 不可达、几何不符；三者均拒绝输入，不放松任何一次 PID/focus 门。
