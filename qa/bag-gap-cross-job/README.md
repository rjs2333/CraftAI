# 三个 GitHub runner：备料交接 mock 验收

**本候选从不运行 Minecraft、真正的模型、受保护环境或供应商凭据。** 不重跑已完成的无 Key 真游戏 [50606199683](https://github.com/rjs2333/CraftAI/actions/runs/50606199683)，不取它的原始收据冒充这次工件。新 job 只验三台标准宿主 runner 跨作业交接的边界；不是进程内实时对话。

1. **first** 在自己的 runner 内生成随机的假 Key，并只对本地 mock 主用步骤可见。替身第一轮只产出白名单工具：workshop.bag.gap、minecraft:iron_ingot、目标 32、一个新 opaque call ID。它不接触真实余额或库存。
2. **middle** 全新标准 Ubuntu runner；进程用空白环境启动，不允许任何模型 Key 或假 Key 变量。它用同一次 workflow 的上游作业摘要校验工件，并核 run / attempt / repo / commit / 工具 / 参数，再产生有明确 synthetic-fixture-only 标记的新合成数量。只转必要字段：工具 ID、原调用摘要、observed、数量、目标、缺口。不得传原提示、模型原回复、Key 或存档，不从历史实机日志取数据。
3. **last** 第三个 runner；自己的随机假 Key 仅限本地 mock。先核同 run、同 call ID、两份摘要以及组合语义，再从接收到的 tool 回执计算答案。任何失配、未知、备用标记、非第 1 次 run attempt、重放、非法参数或额外字段，都失败停止。此处不存在任何 HTTP 模型客户端和 fallback 分支。

每个角色产物只写一次，输出只上传精确 JSON；使用同工作流的 job output 与 GitHub 当前 run 的 artifact 名绑定，裸摘要不是来自未经验证来源的认证。三台 runner 的同 run 伪名 boot marker 必须两两不同，不公开宿主原始身份，也不声称这就证明了任何同机容器隔离。

## 运行命令

本地（真实三个隔离环境变量的子进程，只是模拟角色而不是三台 VM）：

    python3 -B qa/bag-gap-cross-job/test_protocol.py

宿主验证：把候选仅推到 feature/bag-gap-cross-job-mock，随后读取这次 push 的 CraftAI bag-gap three-runner MOCK rehearsal 状态和三个 job 输出。工作流只给 contents: read，不引用 secrets 或 environment；不要部署到 mineai-test。工作流在默认分支尚不可被手动派发时，用上述限定分支的单次 push，不要合并主线或启用其他触发器。若该工作流已可手动派发，使用：

    gh workflow run craftai-bag-gap-cross-job-mock.yml       --repo rjs2333/CraftAI --ref feature/bag-gap-cross-job-mock

在同一权威运行中二选一，不重复点 push / run。所有无 Key 历史游戏任务保持关闭。GitHub-hosted runner 和 artifact 使用官方支持：
- https://docs.github.com/en/actions/how-tos/write-workflows/choose-where-workflows-run/choose-the-runner-for-a-job
- https://docs.github.com/en/actions/tutorials/store-and-share-data

## 主持人核两次主用短请求成本（现在只算，不打 API）

1. 用既有主用模型的当前费率与授权范围，确认真模型两次短请求已获准，核账单、卡额度、比例换算和以人民币计的剩余**可用额度与用户预算孰低**。已通过一次历史主用探针不代表现在仍够两次；不要发额外 API 请求探测，也不应读取秘密值来核账。
2. 取两轮硬上限：第一轮的指令、结构化 schema 和问题；第二轮还包含真工具调用及脱敏观察。输入上限按该模型 tokenizer 或可审上界计算；输出 cap 应涵盖全部可计费 token，包括适用的推理 token，禁备用和自动重试。若有固定最低费、每请求舍入、换算及额外费用，用保守上界。模型或代理不能执行实质 token/费用上限、价格不明、或授权额度不清，留在 mock。
3. 以下为**合成价格例子，不是现行收费**。在受保护工作流外做纯计算，不触碰 Key。不了解参数就不要使用例子数字：

    python3 -B qa/bag-gap-cross-job/protocol.py budget --remaining 0.01       --input-cny-per-million 1 --output-cny-per-million 2       --turn1-input-max 1100 --turn2-input-max 1300 --output-max-each 96       --per-request-minimum 0.001 --billing-quantum 0.001

每次费用上限 = max（最低费用，每百万输入价 × 输入上限 + 每百万输出价 × 输出上限，再除以一百万），分别向上按结算粒度舍入再合计；示例为 0.004 元。超额退出 2；缺失/非法参数拒绝。该命令从不发网络请求，也不能替主持人批准额度。未来接真人模型/真游戏需作单独的已审核变更，不能通过开关把这个 mock 候选变真。
