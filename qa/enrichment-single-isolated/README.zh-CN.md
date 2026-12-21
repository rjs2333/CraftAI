# 一个自然目标，经真实的 .267 ToolDispatcher，只读隔离验收

这是一轮零 Key 的新测试入口，不是模型试验，未触碰正式存档。以 [50704509730](https://github.com/rjs2333/CraftAI/actions/runs/50704509730) 的 749141e 真游戏源码为唯一直接父；C637 四 Jar 门中只有观察见证变化。窗口、原生 owner、距离/可见/ACL、首次取消、F7 撤权、同伴 NBT 和锁释放不弱化。测试只跑一个自然目标、一个当前配方真实读取；另外有取消/F7 两次拒读。没有暖回访、配方重载、模型收费，也没有从临时 Java 控制器另行赋权。

1. GitHub 单独新分支 qa/mekanism-enrichment-single-isolated-r1，第一笔 push、attempt=1、唯一父和文件名册严格校验。没有旧 workflow、没有强制/重跑入口、没有 environment/secrets/token 注入或日志上传。运行之前只需要由送审者核对候选的新提交并推一次，部署帐户不需要变更。
2. 构建阶段先准备固定官方原件，不接触 provider。实际客户端在新非联网 PID/mount/IPC/UTS namespace 和只读 chroot 根内，使用非 root、NoNewPrivs 和零能力；内置 Xvfb 不挂宿主窗口。明确挂载包含只读 /usr、两个 JDK、来源集合、字体（存在时）、只读挂载的两个 FIFO，另有新阶段的 /work 可写、受限 tmpfs 和外层固定私有 stdout/stderr。不会挂宿主 home、checkout、/run、host X11、Docker socket 或私密值。游戏开始前，外层受信启动器在宿主 procfs 读取真实启动器后代，核对 PID/根/挂载 inode/五 namespace/UID/GID/Linux capabilities/仅私有 lo 包含 IPv6，并在同一 nonce 的 FIFO 发准入。子进程试读合成 canary 只是补充行为反控，游戏可写目录或标记不能担保证明。本机没有正式 sudo/Xvfb 环境，新 GitHub 实机边界尚未验证；若首轮失败不重复触发。tmpfs 大小和 Java 堆/超时限额不是整台容器的 CPU、总内存或磁盘 cgroup。
3. 宿主只给同一句自然目标，确定性本地 actor 选择可见 A；FIFO 只传批准别名与固定读动作。游戏见证只在真正 owner 的确认生效后触发以旧 C637 的普通 ToolDispatcher；原生 Late Ending=OK、独立真实当前 recipe/另料否证、同机台/同伴、FIFO 摘要和关闭文件独立相符都要满足。真实 Ctrl+Shift+F7 完成并证同机台同权限下 SDK 不可读，之后真实 disconnect / 停止 / 保存；宿主从启动前就钉住的游戏目录描述符下独立读取，拒绝 symlink、FIFO、硬链接、错误权限和超限的压缩 NBT。游戏线程不阻塞 FIFO；宿主不解析模型原文。
4. monotonic 时间从真正确认键进入原版 Yes 开始计算（比授权实际建立略早；不是准确 mint 纳秒），在真 SDK 完成、F7 物理收键、撤权负读三个点取读数，公开只给毫秒及净余量。旧保守 20s 测试上限和真实 30s 许可不变。报告 nominal remaining 是从更早的确认输入推导的保守下界，不是新的租约；F7 一过自然就不可读。没有重签、跨 permit 复用热定位或延长。若 20s 前不足，只保留启动成功也不能写“已经实机通过”。本次测到的是无模型开销，不能推定较慢真实调用也能在 30s 收完。

本地复核：单例 Java 见证与官方 NeoForge 21.1.267 依赖编译；四组 test_single.py 模拟正反；环境隔离机制参考原 5713ddef 的实际 JVM 合成隔离试验，这不是新 runner 真实已验。只有官方新一轮成功并且回读毫秒后，才讨论同授权端点的在线单次。旧 50708987860 token/grant 不复用，不加备用；若没有明确新批准或安全余量，继续无 Key。

## 首轮真实失败与次轮诊断
[50716750917](https://github.com/rjs2333/CraftAI/actions/runs/50716750917) 唯一公开失败是 native_close。由真实父源码可知该标签只在宿主已核验正向原生 SDK 与 F7 后拒读两条同 nonce FIFO 帧后设置；尚未进入外层独立保存验收。旧标签同时覆盖内层退出非零与宿主等候超时，内层退出也合并窗口驱动、客户端退出、输入记录和原生保存回读。无法从这份公开回执反推具体一个。R2 仅拆这些边界为固定分类，不输出原退出状态、路径、原日志或内容，且不放宽关闭/NBT/锁；唯一新首推分支为 qa/mekanism-enrichment-single-isolated-r2，不重开 R1。

## R2 实测边界，R3 只补 NBT 诊断
[R2 50718239340](https://github.com/rjs2333/CraftAI/actions/runs/50718239340) 已通过协议读/撤权、客户端正常退出和输入记录，内层停在原先的 inner_save_nbt；外层独立保存还未开始。旧输出不足以判定缺档、坏压缩、格式、元数据、意外 pack 或重查锁失败。两次历史 workflow 均无可下载存档。用精确锁版 NbtIo.writeCompressed、JDK createTempFile 和 Util.safeReplaceFile 离线写出的合成 world/player 可被相同 FD、权限、单链接、双大小门及 NBT 校验完整接受。它不是旧失败现场，不能宣布根因。R3 各阶段只输出固定码，保存确认不降级。只登记候选，不触发。

原生正控找到一个确实需要修的兼容缺口：锁定 .267 WorldDataConfiguration.CODEC 对完整缺席的 DataPacks 使用 vanilla 已启用、禁用列表空。精确默认对象真的省略该键；等价新对象可以显式写出它。两组原生写档样本都通过修正版完整闭档，旧检查会因缺键拒绝真实默认形状。修正版只对整个键缺席采用默认，出现时必须是带 Enabled/Disabled 的原生 mapping，两列表有界且元素必须合法字符串；拒绝显式覆盖包和本地同名目录/链接。诊断子阶段、原生 owner、SDK、F7 和内外两次独立存档边界均保留。这证明旧校验有确切缺口；没有 R2 现场存档，仍不指认它是 R2 首个失败条件。
