# ourscraft 工坊只读能力：NeoForge 21.1.268

**独立工坊 JAR 与加入同机台证据规则的合体 JAR 已分别通过 .268 薄档实机验收。** 两者同文件名、不同 SHA，分别对照各自的实际收据。工坊增加局部观察、比较布局和只读预检，不新增搭线、机器变更或生产。其他模块仍有原先的库存记录和学习功能，不能把整个 ourscraft 模组称为全只读。

| 项目 | 准确版本 |
| --- | --- |
| Minecraft / NeoForge / MineAI | 1.21.1 / **21.1.268** / 0.1.4 |
| ourscraft 模组 ID / 版本 | longlong_worksite_observer / 0.2.1-flint-trial-nf268 |
| JAR | worksite-observer-0.2.1-flint-trial-nf268-neoforge-1.21.1.jar |
| 独立工坊实机产物 SHA-256 | a85ba37caaa7cc64f7e15f31309567b914a0202d620a25f9755706c9a4eead76 |
| 独立工坊实机生产基线 | 01d15fcca134c53fcf39d279816f9a492009cecd |
| 加同机台证据规则后的合体 SHA-256 | e430892a435c20d3ffcf7e0f41dd90d363dbc4017fa3e0e97f2852232d7344a1 |
| 合体验证范围 | 锁定 .268 的 8 个核心测试类、22 个 SDK 套件与同一薄档九个真实 Lua 用例通过 |

## 已验什么

- [同一 .268 薄档 50655133127](https://github.com/rjs2333/CraftAI/actions/runs/50655133127)：Powah 6.2.10、Ars Nouveau 5.14.0 的两类布局预览，AE2 19.2.20 的单侧原生边，Mekanism 10.7.19.85 富集室六面及撤权。真实 Lua 收据、正常退出、独立存档重读。
- [同一 .268 薄档 50704362699](https://github.com/rjs2333/CraftAI/actions/runs/50704362699)：同一产品摘要，前述五案及新增三案全过。额外对照量子传送装置的原装 HEAT 六面与未绑定频道、电阻加热器有热接口却不支持这类六面查询，以及撤权拒读。原装 HEAT 模式名 INPUT_OUTPUT 与热槽实际“输入允许、输出不允许”分开读。没有验证热流、温度、频道联通、自动供料或产量。
- [合体 JAR 实机 50707500178](https://github.com/rjs2333/CraftAI/actions/runs/50707500178/job/156470271203) 使用上表合体摘要 e430892a…，在 **一个全新 .268 单人创造超平坦薄档**里核验九次真实 Lua：Powah/Ars 布局、AE2 局部边、Mek 富集室六面、原先的 Mek 结晶配方、量子 HEAT、电阻加热器不支持，以及两次针对不同 Mek 读口的统一撤权拒读。正常关档后独立重读和 session.lock 释放均通过。没有新增 Ars Source 罐读取，不测试异常退出／孤儿进程清理。
- 可选模组不是此附属模组的强制依赖；已过缺可选模组的离线 SDK 目录和回归。Mekanism 原装菜单与 ITEM 配置器的两个只读预检只经过离线测试，不是实机写入口；applied 永远为 false。已拦下的 advance_item 不在产品内。
- [同机台证据规则](learning-same-machine-evidence.zh-CN.md)在另一套 .267 脚本驱动场景有其原生证据；它不是新增 Lua 入口。合体 JAR 保持原工坊的 154 个条目逐字节不变，仅增加同机台规则的 24 个编译类；上述合体实机只验既有 Lua 读口，不验 .268 同机台规则的实际工作过程、真实模型、自主学习或完整整合包。
- 标准 [ATM10 8.7 官方 manifest](https://www.curseforge.com/minecraft/modpacks/all-the-mods-10/files/10130060) 指定 .268，不等于完整整合包的模组组合、KubeJS 配方或正式存档已经验过。不承诺其它 NeoForge 或同模组不同版本。

## 试装与回滚

1. 在新建的 **.268 单人试验实例**使用，不更换日常实例的加载器。确认实际 Minecraft、NeoForge、MineAI 版本。只安装要观察的可选模组和它自己的官方依赖。
2. 先退出试验客户端，把原 ourscraft JAR 和试验档备份到实例外。同一实例 mods 目录只留一个 ourscraft JAR；放入前按上表按各自实机记录，分别核对独立工坊版或合体版的 SHA。Windows 可用 PowerShell 的 Get-FileHash -Algorithm SHA256 核对。
3. 在试验档原有 serverconfig/worksite-observer.json 里单独授权主人、同伴、维度、半径及确切坐标。默认不扩权，不覆盖个人原配置。Mek 需要经批准的同坐标 station；Powah/Ars 还需 layout_preview_plots；AE2 同时需要实际 ae2:cable_bus 站点和明确世界方向的 ae2_faces。具体字段参见[布局预览](layout-preview.zh-CN.md)与[AE2 选面](ae2-layout-edge.zh-CN.md)。
4. 在同伴 Lua 按实际试验坐标分别调用 workshop.layout.preview、workshop.layout.ae2_link、workshop.mekanism_machine.sides。unavailable/unknown 是看不到、未获允许或事实不足，不是零，不应自动重试。Mek 两个预检不会调整设置。
5. 若不再试用，退出客户端后移出候选 JAR，仅恢复备份的旧 JAR 和原配置，或只撤回本次站点/布局；不删除或覆盖原始存档。

**.267 与 .268 不能互换，也不能混装。** FML 精确声明分别为 [21.1.267]、[21.1.268]，共享同一模组 ID。已有 .267 实例和备份不用迁移，也不撤回旧包。若要复建历史 .267 工坊，可在另一个源码目录检出 6085ff18bd74795bc8fb88015816a3960edf4174，用该 ref 自带的 .267 锁定依赖；离线复建 SHA-256 为 af88e96b5ed4f51ef18dbc6ee17268793757f9bca8eb8f3e3cc5b8f19495206c。该 .267 组合产物的离线等价不把 .268 实机结果外推到 .267。不要改元数据伪装成通用 JAR，不让两个构建输出覆盖彼此。更多见 [.267 历史试装说明](read-only-workshop-trial.zh-CN.md)。

## 可复现构建

需要 Java 21 与 Python 3.11+。用 [NeoForge .268 官方 Maven](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.268/) 安装器和 Mojang/MineAI 官方文件。运行 python3 -B ci/prepare-sdk-inputs.py /新的空目录，或选用本版本按 dependencies.sha256 核实的已有输入；设置 CRAFTAI_INPUTS 指向该目录后执行 ./check all。不会启动 Minecraft，也不需要模型凭据。生成文件在 build/。本合体源码对应上表的合体 SHA；要复建独立实机产物，用上表的独立生产基线和它的锁定依赖。不要把两份同名 JAR 或其缓存覆盖。主线普通 Java 核心和锁定 SDK 工作流可独立运行，不自动装机或发布。

锁定清单里的 .268 patched client 碰巧与 .267 同摘要；**.268 universal 不同**，仍须完整版本及摘要校验。把 .267 文件改名无法满足锁定，也不是兼容证明。仓库不新增一次性游戏工作流、游戏夹具、二进制、私人记录或存档。
