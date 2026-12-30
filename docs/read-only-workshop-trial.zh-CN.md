# ourscraft 工位只读试装候选（历史 .267）

本页记录的旧包在游戏中仍显示为 CraftAI。

**只在复制出来的单人试验档试装。不要装进正在玩的正式整合包，也不要同时留两份 ourscraft。** 本包只带一个 ourscraft 附属 JAR；不含 Minecraft、整合包、MineAI、其它模组、账号、模型密钥、运行权限、QA 主机或存档。下表的新工位入口只读；旧 ourscraft 功能未变，不代表整个模组的旧功能都只读。本包未发布或自动安装。当前默认源码目标与独立实机证据见 [.268 试装说明](read-only-workshop-neoforge-268.zh-CN.md)，两个版本不能混装。

| 你想看什么 | 已经证实 | 读数不代表什么 |
| --- | --- | --- |
| Powah 6.2.10：明线或地沟；Ars Nouveau 5.14.0：共用走道或封闭布局 | [隔离布局实机](https://github.com/rjs2333/CraftAI/actions/runs/50643810618)：两种模组、一处堵塞、一处撤权。同档退出并独立读回现场 | 图不会摆线、移机器、测产量。只支持小模板；Ars 是四祭座、零 Source 的一种有效配方。没有预开的地沟、走道不够或区域未知时不补画。 |
| AE2 19.2.20：某一侧是否真的有边，本地线缆的通道提示 | [隔离 AE2 实机](https://github.com/rjs2333/CraftAI/actions/runs/50649838691)：真连、异色断、无控制器、保护、未批准、撤权，六案同档保存验收 | 只看一个已批准世界方向的原生边；不扫整网，没控制器不能从一根线保证通道可用。 `-1` 是**未知**，不是零；`can_add_device` 始终未知。 |
| Mekanism 10.7.19.85：一台机器的六面实际设置 | [隔离 Mekanism 实机](https://github.com/rjs2333/CraftAI/actions/runs/50641569810)：富集室、电解分离器、禁用面、罐类负例和撤权 | 能读当前物品、能量、液体、化学品、热等配置，不是输送、接线或生产证明。普通罐不冒充六面机台。 |
| Mekanism 只读改法预检 | 已做授权前置、运行时安全拒绝和真 Lua VM 离线测试；**本候选未进游戏测试两个预检入口** | 只报告原菜单/原装 ITEM 配置器的下一步，不操作机器、不点击、不替人确认。成功查询不代表机器已经改好，`applied` 永远为 false。 |

前三组实机验收来自**各自**的锁定产品；本包合并后的这一份 JAR 没有重新启动游戏。已在不装上述四种可选模组的锁定 SDK 中实际构建、注册和运行测试，旧接口保持，非完整 ATM10 整包验收。

## 1. 试装

1. 退出当前测试客户端。另建隔离实例，用 **Minecraft 1.21.1、NeoForge 21.1.267、MineAI 0.1.4**，用新超平坦创造档或你自己复制的试验档。先查看版本；如果你的 ATM10 当前是 **21.1.268**，不能直接用本 JAR，加载器会按精确依赖拒绝。不替换正式实例的 NeoForge、整合包、模组。
2. 在试验实例外备份原 ourscraft JAR 以及试验档。若实例已有 ID 为 `longlong_worksite_observer` 的 JAR，把旧包移到实例外备份目录。不要把旧版与本版一起留在 `mods`。把此包 `mod/` 下**唯一的** ourscraft JAR 放进这份试验实例的 `mods`。Windows 可在 PowerShell 用 `Get-FileHash -Algorithm SHA256 .\mod\worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar` 对照本包 `SHA256SUMS` 的相同条目。
3. 只安装你实际要试的可选模组以及该模组自己的官方依赖。无需一口气安装 Powah、Ars、AE2、Mekanism；它们不是本 JAR 的必装项。不要把通过测试的版本外推到其它版本/机台。启动后先确认同一实例里只有一个 ourscraft、伙伴仍由你控制，再开新档。真正验收才打开游戏；解压、编译和 SDK 注册不等于游戏已通过。
4. 默认不加授权。若要试某个工位，用原来的主人/伙伴 UUID、维度和一个合理小半径，在该**试验档**的 `serverconfig/worksite-observer.json` 配置准确坐标。备份并在既有文件上只增本次所需条目，不用示例覆盖个人配置。根目录的 `example-worksite-observer.json` 禁用且有占位符，**不是生效配置**；不是脚本，也不包含模拟伙伴、作弊或 QA 宿主许可。只在你确认是隔离单人档后，才由你实际批准并启用所需站点。撤权时删相应条目或恢复备份；`unknown` / `unavailable` 表示证据不足或不允许读，别盲重试。

### Lua 返回值得看什么

```lua
-- 用实际试验档相应工位坐标替换；同一次只查实际已批准的那一个。
return workshop.layout.preview("powah", 100, 65, 200)
return workshop.layout.preview("ars", 110, 65, 200)
return workshop.layout.ae2_link(100, 65, 200, "east")
return workshop.mekanism_machine.sides(12, 64, -8)
return workshop.mekanism_sidecheck.preflight_side(12, 64, -8, "item", "right", "north", "output", "input_output")
return workshop.mekanism_configurator.preflight_item(12, 64, -8, "left", "west", "output_1", "output_2")
```

上面是六个**各自复制执行**的例子，不是一段 Lua 程序。布局要在 `layout_preview_plots` 逐个声明 `powah` / `ars`；Ars 不批准共用走道就不启用共享。AE2 用 `profile:"ae2"`、显式 `ae2_faces` 与 `sites` 的 `ae2:cable_bus` 同坐标；站点与相邻格两条短视线都要清楚。几何布局的机器若要读面向/绑定也要在 `sites` 精确列 ID；Mekanism 只需 `sites` 明确列目标机台。最多两个互不重叠的布局锚点；不够就另开一轮替换，不扩大读取范围。配方、出料、网络真实吞吐、扩建与施工都不是本包输出。

## 2. 回滚

1. 关掉试验实例的客户端，退出后把此包的 JAR 从它的 `mods` 移出。若之前有 ourscraft，只放回之前备份的那一个。不要删除用户存档或覆盖正式实例。
2. 恢复试验档原 `serverconfig/worksite-observer.json`，或仅撤回本次添加的站点、布局与选面。若要回到试验前的世界状态，恢复先前备份到**另一个**测试世界，不覆盖原始世界。
3. 重启隔离实例，确认没有重复的模块 ID，旧流程可用。这个候选没有添加存档迁移或写入入口；如果没有需要保存的试验进度，保留原存档即可，不必改正式档。

## 3. 源码与可复现构建

包内 `source/` 含源码、离线单测、锁定依赖清单、许可和构建入口。没有 GitHub 首推工作流、发布令牌、运行证据原档、原生游戏测试驱动或上游二进制。使用标准 Java 21，预先准备 `source/dependencies.sha256` 声明的外部依赖；在 `source` 目录运行 `CRAFTAI_INPUTS=/你的/锁定依赖目录 ./check all`。也可按项目许可证用 `python3 -B ci/prepare-sdk-inputs.py /全新/空目录` 准备官方锁定的编译输入，再执行构建；该命令不启动游戏。正式游戏仍应从合法官方来源安装。构建输出与本包 `mod/` 的摘要可对照。本轮组合测试与实机分项的证据分别列在 `BUILD-INFO.json`。
