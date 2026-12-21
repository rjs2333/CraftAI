# Ars Source 罐单档验收（候选，未启动）

用新建的 **Minecraft 1.21.1／NeoForge 21.1.268** 创造超平坦单人档、MineAI 0.1.4 与 ATM10 8.7 文件 `9924713` 的 Ars Nouveau 5.14.0（另带原依赖 Curios／GeckoLib），使用这次包含 `workshop.ars.source_storage` 的唯一产品 JAR。旧 [.268 薄档](https://github.com/rjs2333/CraftAI/actions/runs/50704362699)是环境参考，不是新接口通过记录。可以与以后同一薄档的其他只读功能合测；不要改正式档、放置自动脚本、自动注入 Source、绑定遥远物体或调用模型。这个夹具本身不摆放、不填料、不改数据。

1. 由隔离档所有者手工准备两个**原装** `ars_nouveau:source_jar` 和一个 `ars_nouveau:creative_source_jar`。原装罐经过普通放置后的原生更新再读；一罐保持空，另一罐由主人在创造模式空手正常右击三次，每次 +1000（锁定原装 `SourceJar.useWithoutItem`）。不用命令、NBT 注入、Lua 或自动点击写罐。别放 Sourcelink、Relay 或会转移 Source 的机器，以免对照过程中储量自然变化。
2. 按既有隔离策略，在本档 `serverconfig/worksite-observer.json` 显式批准这三个准确坐标，`kind:"station"`、各自准确注册 ID，保持原有主人／唯一伙伴／维度和合理半径。主人和伙伴都须在本地同一逻辑服并可互动；从伙伴眼睛到罐中心的直线须无遮挡。记好起始状态：两个原装罐 `0`、`3000`，容量 `10000`，创意罐只用于证明不支持。
3. 复用 `single-world.lua`：每次只替换首行的案例和坐标，分别通过真实 MineAI 工具执行；正例在全局撤权之前完成。推荐顺序：

| 案例 | 操作 | 预期 |
| --- | --- | --- |
| `empty` | 看着空罐 | `observed`，0 / 10000，`shared_native_source_storage`；收／出只是结构能力。 |
| `partial` | 看另一只原装罐 | `observed`，3000 / 10000；与空罐回执不同。 |
| `obscured` | 仍准许原罐，只移到已准备的遮挡后 | `unknown`，-1 / -1，空方块信息；绝不调用罐 getter。 |
| `unsupported` | 看获准的创意罐 | `unsupported_container`，-1 / -1，不把创意无限读成实存。 |
| `revoked` | 退回能看见原罐的位置，只撤销当前试验档 `enabled` | `unavailable`，-1 / -1、空方块信息，不拿旧 3000 当现状。 |

4. 每次只一次 Lua，固定输出 `ARS_SOURCE_QA|...|END`。测量前后罐和附近场景、伙伴库存不能有因查询产生的变化；在不开生产设备的条件下，一次正常保存退出后用独立 Anvil 读取核对两个原装罐相同位置的原生整型 `source` 分别仍为 0 和 3000，创意罐仍为创意罐，伙伴数据不变、会话锁释放。若处在既有共档工装，使用独立 closeout；不把人工摆放、创意填充或空罐加载时的原生初始化当成测试产品行为。

离线控制额外验证：缺 Ars 仍可注册；原生槽没初始化、块实体未实例化、已进范围但未加载、异常容量和遮挡分别不报零；真实 MineAI SDK 无伙伴调用拒绝。前置许可可用固定模板原子撤回，但不把这份计划或 Lua VM 仿真计作真实进档。没有测试真正的 Source 流量、布线施工、旁侧可达、Relay 绑定范围或完整 ATM10。

## 合档候选：新建第四层、留一条撤权

在独立夹具中，同一 chunk 地面上方 22 格搭一小座测试平台，离上次-layout层、AE2 层和已有地面 Mek/HEAT 场景互不重叠。放三只罐用真实原装 BlockItem 放置路径；不给空罐写入初始化，等已就绪的原生储槽自行出现。只在视线和触距都有效时，用真实创造玩家空手 `ServerPlayerGameMode.useItemOn` 对部分满的那只罐右击三次；比较每次原生储量恰加 1000，不调用 setter、模拟收发、/命令或产品 Lua 写入口。遮挡固定在同场正向站位后方；按造好的障碍换测试伙伴站位，查询不造墙。

- 合档源码适配 `qa/workshop-268-live/materialize.py`，新模块要求隔离标志 `-Dcraftai.live.ars_source_fixture=true`、同一临时新档 nonce、原生集成服、非 LAN 和无命令。现有启动壳和首推 ref 不在本补丁中改动；须在已确认 Linux 清理底座上另接**未建**的一次性 ref、产品父与摘要、见证摘要和整套 gate，才能启动。
- 前七个既有正向后加四个 Ars 正向，全部走同一个兼容区白名单；一次关闭 `enabled`，保留相同站点，再做两个既有 Mek 拒读、以及 Ars 拒读。最终进 Anvil 直接核对两个原生罐的 `source` 0 和 3000、旁边创意罐确实为创意罐、189 格的场地和没有多余方块实体；旧三组 closeout 与一份正常退出锁校验保留。
- `bash qa/ars-source-storage/native-getters.sh <锁定.268 SDK目录> <原装 Ars 5.14.0 JAR> <Ars FULL 产品JAR>` 只启动离线 VM，核精确 patched runtime 的公开可见 holder 方法、原装储槽纯 getter 和本档执行的五条 Lua，不开游戏，不写机台。
