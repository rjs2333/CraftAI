# NeoForge .268 合体 JAR：一档九案隔离验收候选

**尚未运行合体实机。** 本候选从正式 main 7f0fa142595ad145bcaf8a782b40370351c7f7d2（树 929c04bb00b1792d81c46db8a12ea341c897979e）只加入 QA，包括一项旧 Lua 只读对照。产品从这个精确 main 导出并复建，JAR SHA-256 e430892a435c20d3ffcf7e0f41dd90d363dbc4017fa3e0e97f2852232d7344a1；测试见证 e379e28f56459719d3392bd6dfcf0220a7c9b05214948cfd1bf0017760922eeb。绝不装入 .267 profile（它仍是独立路线），不使用账号、Key、模型、在线服务端或正式档。

先前 [50704362699](https://github.com/rjs2333/CraftAI/actions/runs/50704362699) 的 QA c1975911（树 0bd3a491…）已对 **另一份** a85ba37c… 独立工坊 JAR 验八案，未验证本次 e430892a… 合体。这里复用相同锁、官方八个模组依赖、一个新单人超平坦档、一个真实在线试验主人和实际 MineAI 伙伴：

1. Powah/Ars 两个只读布局预览和 AE2 真正本地线缆边。
2. Mekanism 原装富集室六面，随后只加一次旧入口 workshop.mekanism.crystallizing：同一实际 RecipeManager 从官方 .85 已装 stock 读取 antimatter pellet 原配方，直接以 BasicChemicalCrystallizerRecipe 的原生化学输入/结果 getter 对账，真实 Lua 需回 1000→1。这个是配方信息，不执行合成，不造物品、不测产量、不改全局或 datapack、不注入新站点。
3. 量子传送装置未绑定、HEAT 端面真实配置，以及真正有热能力的电阻加热器明确拒六面。
4. 唯一一次原子撤销 CraftAI 范围，富集室与 HEAT 分开零详情拒读。
5. 同一档一次正常保存/退出，外层独立复验已知布局、AE2、原富集室、HEAT、同一伙伴 NBT、已释放锁，旧查询无需额外世界写入。

八个原版锁及上游下载源不变。新版第一步核准 GitHub-hosted runner、真实 push 创建事件布尔字段、精确仓库/ID 和已锁 main 父提交；使用官方 [push schema](https://docs.github.com/en/webhooks/webhook-events-and-payloads#push) 与 [Runner variables](https://docs.github.com/en/actions/reference/workflows-and-actions/variables)。旧 qa/workshop-268-one-world-r2 和 qa/workshop-268-heat-one-world 均在三层 Bash 被直接拒绝。事件不得强推/更新/重试，main 也不会启动此 runner。首个 check-only 不许有额外检出，实际运行只允许已精确固定的共享检出，产品构建及临时证据去 RUNNER_TEMP。单运行最多 11 分钟，再给 TERM 15 秒后硬停。清理只删除自己登记的临时目录；符号链接、兄弟目录、路径替换或未经生成的身份不删除；工作树、生产档、原始证据不动。

本地复验：

- bash qa/workshop-268-live/test-entry-cutoff.sh：真 Bash 三层拒收、仅检查正例、Git file mode/未跟踪、清理边界、TERM 忽略反控；不打开游戏。
- python3 -B qa/workshop-268-live/fetch-runtime.py --self-test：不联网的固定来源、严格摘要及重定向负例。
- python3 -B qa/workshop-268-live/materialize.py --shared <精确官方共享模板> --inputs <17 项锁定 .268 SDK> --product <e430892a… 合体 JAR> --mods <八个锁定 mod 输入> --output <空位的新目录> --stage-runtime：只编译和反控。共享模板为 2c61f63c0780485088d82d171978eda1c210a643 的 qa/wave1-magic-shared 目录。

根完成独审后，首次创建 qa/workshop-268-combined-one-world ref 指向本候选即可；不重用旧 ref，不手动重跑，不启用任何配置器写权。已知边界：不测完整 ATM10、模型自主学习、热流、频道联通或同机台学习规则在游戏中的产出；第 9 案只是老接口活性对照。
