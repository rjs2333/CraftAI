# NeoForge .268 组合包：一个世界、四个真实读口

这是一条 QA 隔离首建入口，不是正式安装，也不跑 498 个模组的全 ATM10。只用**一个全新 1.21.1 / NeoForge 21.1.268 单人创造超平坦档、一个 MineAI 0.1.4 伙伴**。精确产品版本 0.2.1-flint-trial-nf268、SHA-256 a85ba37caaa7cc64f7e15f31309567b914a0202d620a25f9755706c9a4eead76；没有模型、账号凭据、多人服务器、整合包存档、产量测试、写入 API、自动施工或额外游戏轮。夹具只在初始化及不同案例之间完成必要摆放和隔离授权切换，不是被测功能。

| 顺序 | 真实 Lua | 通过标准 |
| --- | --- | --- |
| 1 | workshop.layout.preview（Powah） | 原有 5×2 明线/加盖地沟蓝图：2/6 根方案、正确暴露数量，不返回施工动作或实测吞吐。 |
| 2 | workshop.layout.preview（Ars） | 原有零 Source 四祭座配方，批准的借道 3×3 与封闭 5×3 对照，真实现场视野、原地不动。 |
| 3 | workshop.layout.ae2_link（东面） | 同色智能线实际直连、在线控制器、一个活动空驱动器；原生双向边且结算已用 1，Lua 表报同一边、不能保证加设备。待真实原生快照连续稳定才调用。 |
| 4 | workshop.mekanism_machine.sides | 实际主人用原装物品面对机台，按原生放置路径初始化东朝富集室；实际伙伴读六面×五种资源，真原生设置与 Lua 逐项对应。 |
| 5 | 撤掉整个隔离权限后，对同一富集室重读 | unavailable、零面、不泄露配置，原先整机配置、物品和朝向仍保留。 |

在任何布景前，已召出的真实伙伴先停到已加载的西/北侧平地，查脚头空、原版草地支撑、边界与实际碰撞，不占主人或富集室放置格；原装物品放置保持不变。Mek 两次读复用主人南侧近距离的同一空格，重新核准且不与主人重叠。每条仅一个 MineAI 真 Lua 调用，回执、同伙伴背包与阶段前后现场核对。客户端正常退出后，独立代码从原生保存重读 100 格布局现场、75 格 AE2（实存两根蓝线、控制器和空驱动器）、同一富集室的原装配置和方向、伙伴 UUID/背包、最终撤权和存档锁释放。没有扫描 AE2 全网。为了遵守工位每次最多两个布局锚点，布局、AE2、Mek 阶段分别原子地批准本案例规定的站点。真实运行前不能称 .268 合包已实机通过。

## 版本与首建边界

- 同 ATM10 8.7 文件编号：Powah 8011715、Ars Nouveau 9924713、AE2 9676922、Mek 7904058；Cloth Config 5729127、GuideME 9366366、Curios 9806453、GeckoLib 9939003。只下载这八个模组及固定官方 Minecraft/NeoForge 与 SDK 输入。GeckoLib 使用与官方文件 ID 对应且摘要一致的固定二进制。
- 继承 [.267 布局](https://github.com/rjs2333/CraftAI/actions/runs/50643810618)、[.267 AE2](https://github.com/rjs2333/CraftAI/actions/runs/50649838691)、[.267 Mek](https://github.com/rjs2333/CraftAI/actions/runs/50641569810) 的成熟夹具；这三条不是 .268 合包证明。这次仅调整上/下场、样例数与空间隔离；业务源码不动。
- 仅 qa/workshop-268-one-world-r2 的首个创建 push、第一 attempt、事件 after 和 checkout HEAD 一致才准入；还要检查精确产品父提交、父树、.267 组合只读祖树及公开 AE2 祖先。不得删除再重建同一 ref。仓库仅 contents: read、两次 checkout 均不持久存储令牌、无 secrets，HMC 只有环境白名单。前置入口、私有运行壳、最后 launcher 各自验门；普通 push、PR、重试、删 ref 和手动提交均不运行。
- 受审候选直接父 01d15fcca134c53fcf39d279816f9a492009cecd（树 0e0d1a7ea97d4e70c828eb94f21879f2c0afe2e6），祖树 d85feb53ea3a8c91320b5fc94516b3a4518bb343、公共 AE2 祖先 9141ba7af14110e03ac5bedeff70aa0727a729fb。若从 Git Data 建同树但不同提交身份的远端产品父，须先单独调整唯一父 SHA 并复验脚本，不能无视门。
- 测试入口 bash qa/workshop-268-live/test-entry-cutoff.sh 使用实际 Bash 和替身命令，以“GitHub Actions 为假但仓库正确”为主要反控；另外拒错 ref、重试、旧创建、错 after、重复键和符号链接事件。准备脚本和关档校验均离线有反控。日志公开仅固定阶段与错误枚举，不外传原始日志、身份或存档。

## R2：下载阶段修正，不重复游戏试验

[首跑 50653080958](https://github.com/rjs2333/CraftAI/actions/runs/50653080958) 已过 .268 锁定 SDK 和版本描述核验，停在素材下载，未启动客户端。旧公开日志只给统一失败标签，不知道哪一个下载在那次先失败。独立 HTTP 核验发现一个确定的问题：Mekanism 旧路径的分页余数写成 058，返回 403；官方同文件的正确地址余数是 58，返回 200、11,976,009 字节，与 [作者 Modrinth 发布](https://modrinth.com/mod/mekanism/version/10.7.19.85) 和原 SHA-256 完全一样。这里不更换任何模组或发行版。

| 固定文件 | 精确字节 | R2 首选；仅在传输问题时可用的已核备用 |
| --- | ---: | --- |
| HeadlessMC 3.0.0-RC9 | 35,857,974 | [官方 GitHub Release](https://github.com/headlesshq/headlessmc/releases/tag/3.0.0-RC9)；官方同一资产 API 754947390，两条都验证一次 HTTPS 重定向到 GitHub release-assets 与固定 SHA-256。 |
| Powah | 2,737,991 | 官方 CurseForge CDN，实取无重定向，锁定 SHA 通过。 |
| Cloth Config | 1,163,890 | 官方 CurseForge CDN，实取无重定向，锁定 SHA 通过。 |
| GuideME | 9,332,340 | 官方 CurseForge CDN，实取无重定向，锁定 SHA 通过。 |
| Ars Nouveau | 19,964,709 | 官方 CurseForge CDN，定向复核后实取无重定向，锁定 SHA 通过。 |
| Curios | 411,934 | [作者发布](https://modrinth.com/mod/curios/version/8lywiRts)，实取无重定向；备用从官方 CurseForge 的 mediafilez 文件端点直达，无重定向，实取也与锁定 SHA 相同。 |
| GeckoLib | 639,024 | [作者发布](https://modrinth.com/mod/geckolib/version/k7D9pAsm)，实取无重定向；保留 .267 布局实测成功用过的 CurseMaven 固定备用，不接受相似名字或其它平台文件。 |
| AE2 | 8,242,323 | 官方 CurseForge CDN，实取无重定向，锁定 SHA 通过。 |
| Mekanism | 11,976,009 | 作者发布为首选，正确的官方 CurseForge CDN 为同 SHA 备用，二者实取无重定向且字节完全一致。 |

下载器逐件输出固定的资产名和来源类别。只对已识别的解析、连接、接收、超时，或指定的 HTTP 可用性状态采用有限重试或换到经过验证的备用。证书校验失败、本地读写错误、未知 curl 码、不允许的 HTTP 状态、大小或摘要错误直接失败，不换源、不发布文件。不向未经批准的重定向主机发请求，不输出跳转 URL、签名参数、响应体或原始错误，所有 JAR 仍过同一 digest 门。R2 的 ref 不复用首跑 ref；只有完成独审后方可考虑创建。

## 新试件：同一 .268 档检查 Mekanism HEAT

这份新分支单提交直接继承已经实际通过的 QA a2c5482（Actions 50655133127），产品仍是 01d15fcca / a85ba37c…，官方八个运行模组及其它依赖不改。旧五案保留：Powah/Ars 布线预览、AE2 标准链路、富集室六面、富集室撤权。追加未绑定量子传送装置（HEAT）、电阻加热器有原生热接口却拒绝六面以及 HEAT 撤权三个用例。同一真实伙伴，六个正向授权阶段在前，单次关闭 CraftAI 授权后两个拒读；在整段 Mek 案共享三个精确机位。既有布局/AE2/富集室的独立 Anvil 查验不改，追加六面原装热配置和无绑定、实际加热器实体、两张新 scope 记录。未测试真实热流、温度、联通或产品写入。不会带入 .267 学习测试。

仅根审核后在 GitHub **首次创建** qa/workshop-268-heat-one-world ref，提交必须是 a2c5482 的直接子提交，产品文件指纹不改。旧 qa/workshop-268-one-world-r2 不动；手动 dispatch、非首次 push、重试、错误 commit/repo/ref 都拒绝。Actions 只读权限，没有 secrets 或自动发布。见证版本、首推和验收回执分开留档。本地可先执行对应合档 materialize.py（只编译）和 test-entry-cutoff.sh（合成首推事件，只触发 check-only），不能直接运行 launcher。

首推防误跑同时核 [GitHub push 事件官方形状](https://docs.github.com/en/webhooks/webhook-events-and-payloads#push)（created=true、deleted=false、forced=false、事件仓库 full_name 与数字 ID）和官方 Runner 类型。[Contexts](https://docs.github.com/en/actions/reference/workflows-and-actions/contexts#context-availability) 未在 job-if 提供 runner，因此固定 ubuntu-24.04，在 checkout 前第一步硬拒非 GitHub-hosted；所有 Bash/Python 门再读取官方 [RUNNER_ENVIRONMENT](https://docs.github.com/en/actions/reference/workflows-and-actions/variables) 和精确仓库。事件正控来自官方文档/公开仓库元数据，不是假称保留了历史私有 event.json。

验收门逐项检查 Git 变更名、A/M、旧/新文件模式、实际常规文件及所有未跟踪（含 ignored）文件。首个 check-only 时不允许任何额外目录；共享模板 checkout 后只允许固定 SHA/树的干净 .shared-workshop-qa；产品构建从冻结 commit 导出到 RUNNER_TEMP，不污染候选。真实单启动 11 分钟先 TERM、再等至多 15 秒 KILL，无自动重试。独审复跑：在新提交的干净 Git 工作树执行 bash qa/workshop-268-live/test-entry-cutoff.sh。它只生成本地合成事件和 Git fixture，验证拒绝、checkout、恰一 check-only 及 TERM 不响应后硬停，不调用实际 launcher。
