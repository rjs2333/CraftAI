# .267 一档无密钥替身：真实 SDK 接线候选

**已完成：** 正式 C637 产品 JAR 逐字复制、不加 overlay；以锁定 .267/10.7.19.85/MineAI 0.1.4 编译独立见证；原生 SDK、私有键盘、配方重载和关闭证据接到 4d73d4f 计分核心，协议级反例和关闭替身通过。**没有启动候选，也没有真实模型请求或真实游戏回执。** 本机三个既有相关隔离模式进程均 0，已收档的旧运行和已经消费的首推不是能复用的活档。

## 一次真实启动能检验什么

- 同一全新的、不会触碰正式档的创造超平坦世界。正常原生 F8 确认和限定时窗，没有伪造授权、没有掺入临时授权文件或模型设置。脚本拿相同的一句自然目标；脚本预先拿到测试机台坐标，直接走真实 ToolDispatcher，**不是 MineAI 自主选工具**。各阶段自己新建 SDK dispatcher，正式 product Store 属当前授权。
- 先验未确认拒读，再真主人确认。冷阶段真实 read(A)，暖阶段真实 recall()。每次实际 ToolPort 启动、真正 Lua called/Ending.OK/finished/settled 后才算一次。随后夹具在逻辑服线程先核整条真实无链接世界及 datapacks 目录，才只在当前新世界新增一个一次性 datapack；调用锁定原生 reloadResources 并等待真实发布，同 ID 从铁矿改铁粒，输出和真实机台不变。用独立原生 RecipeManager、实际资源/配方对象证明代次推进和旧料不匹配，再让本地替身以真实 recall() 走正式 API。最后同一个人真 F7 撤权、正常保存与关闭；独立读选中 pack、NBT、同一伙伴原料各 1、铁粉 0、锁释放。
- 这个脚本知道坐标，三个正案本来各只一次，净省步数是 **0**。过关只能证明 SDK→真实执行→独立游戏证据→计分的线路，不证明模型自主查证、模型学习或真实效能提升。脚本改料只属于测试夹具，不是材料写入、不是模型行动。20 秒内完成真实特征校验，超过时窗即失败，不延长或重发授权。

## 如何接入原隔离运行器
1. 只有当有新的、已经在授权范围内的临时 Xvfb 运行环境时，按原正式 Profile 运行器已有的私有 HOME/只读 SDK 依赖/锁定 HeadlessMC 规则布置。构建阶段用 build_fixture.py（参数与生产观察见证一致），只复制它产出的四个精确 mods；加入原已审 options.txt。保持无 provider secrets；无外部模型/IPC，env-i 不作为凭据隔离证明。
2. 使用原来固定的 inputs/mc NeoForge .267 profile、已锁 HeadlessMC/private Xvfb 和同样 supervisor 参数顺序（HOME、profile、HeadlessMC 的 Java、16位随机 run）。适配器 run_disposable.py 只接受临时 HOME 前缀 blind-local-sdk-r1 与对应的新鲜、一次性 run.private（相同前缀与 run），入口闸为 CRAFTAI_BLIND_LOCAL_FIXTURE_GATE=review-single-world-blind-local-sdk-r1；仍绑定相同进程世代和唯一 XID、要求精确 mode 和全部 JVM key，固定真实 Ctrl+Shift+F8/Esc/F8/[Tab]/Return/F7。任何旧已有目录、旧 marker、生产凭据或未确认的桌面都不要借用。已备 GitHub Actions 一键候选，但没有被推送或触发；只有 qa/mekanism-enrichment-blind-local-sdk-r1 首推、attempt 1 且真实父 63d4195（对应过的 50671452867）可以进这一路。原 workflow 不变；旧首推既不能复用也不能重跑。
3. closeout.py 只由这个合格监督过程在真实进程退出后调用；严格读取原生 UTF-8 回执、对外不输出目标正文；不把自造 JSON 或已有快照直接给它冒充结果。无需机器之外的消息，模型请求始终 0。若用户/根后续授权建立一轮新的独立 runner，才可以确认候选动态行为。离线命令 python -B qa/enrichment-blind-local-sdk/test_contract.py 不会启动 Minecraft 或 Xvfb。
