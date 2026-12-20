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
- 仅 qa/workshop-268-one-world-live 的首个创建 push、第一 attempt、事件 after 和 checkout HEAD 一致才准入；还要检查精确产品父提交、父树、.267 组合只读祖树及公开 AE2 祖先。不得删除再重建同一 ref。仓库仅 contents: read、两次 checkout 均不持久存储令牌、无 secrets，HMC 只有环境白名单。前置入口、私有运行壳、最后 launcher 各自验门；普通 push、PR、重试、删 ref 和手动提交均不运行。
- 受审候选直接父 01d15fcca134c53fcf39d279816f9a492009cecd（树 0e0d1a7ea97d4e70c828eb94f21879f2c0afe2e6），祖树 d85feb53ea3a8c91320b5fc94516b3a4518bb343、公共 AE2 祖先 9141ba7af14110e03ac5bedeff70aa0727a729fb。若从 Git Data 建同树但不同提交身份的远端产品父，须先单独调整唯一父 SHA 并复验脚本，不能无视门。
- 测试入口 bash qa/workshop-268-live/test-entry-cutoff.sh 使用实际 Bash 和替身命令，以“GitHub Actions 为假但仓库正确”为主要反控；另外拒错 ref、重试、旧创建、错 after、重复键和符号链接事件。准备脚本和关档校验均离线有反控。日志公开仅固定阶段与错误枚举，不外传原始日志、身份或存档。
