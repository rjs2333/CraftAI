# ourscraft「星灯」候选包维护与发布验收

**1.0.0-rc.1：游戏模组与可选的 Ours Craft World 同号。** 玩家看[首次安装](../docs/first-install.zh-CN.md)；维护者按本页构建、核对下载件，再选[隔离实机场景](../qa/stall/README.md)。开发工作树生成的候选可以定位问题；正式候选须从两仓已审查的干净提交构建，并用那一批成品验收。

## 先确定本次要跑哪一层

准备 JDK 21、Python 3.11+、Node.js 22.14+、npm 和 Git。游戏目标是 Minecraft 1.21.1、NeoForge **21.1.268**、MineAI **0.1.4**。以下 PowerShell 命令均从 **CraftAI 根目录**执行，假设 `CraftAI-World` 与 `mc-qa` 在仓库旁。按需分开运行，任何一步失败先查该步回执。

```powershell
python -B check core
python -B -m unittest discover -s release -p 'test_*.py'
npm.cmd --prefix ../CraftAI-World test
```

- `check core` 只编译和运行纯逻辑测试，不需游戏依赖，也不生成模组。发行入口的单测使用临时 npm 包检查 World 解压布局、可重复性和拒收额外文件。
- World 测试用同版源码及已备好的锁定测试依赖，按测试报告分别记通过、失败和跳过。Windows 的真实 pnpm 用例有额外环境条件。World 仓的 `scripts/mount.mjs` 隔离挂载另验扩展加载、工具和面板；这些都不能代替游戏配对或 ZIP 安装。

**从工作树排查游戏端**时，按 [dependencies.sha256](../dependencies.sha256) 从合法来源准备锁定的 SDK 输入，保留相对目录。下面第一行也用于正式构建。

```powershell
$env:CRAFTAI_INPUTS = (Resolve-Path '../mc-qa/inputs').Path
python -B check all
```

[check](../check) 默认等同 `all`，核对依赖、内嵌 API 与许可，编译模组，检查版本、资源和可选依赖，运行 `test/` 与 `test/sdk/` 的测试。成功末行是 `PASS full offline build`、摘要和 `build/worksite-observer-1.0.0-rc.1-neoforge-1.21.1.jar`。没有这条回执就不要取旧 JAR。这里不启动 Minecraft，也不跑 `native`、World 或可选模组实机。开发期拿工作树 JAR、World 源码或临时组装件做的各场回归，都要记录各自来源。

## 正式双仓候选（P15）

分别检出两仓经审查的配套提交。两次 `git status` 均应无输出，确认两个 HEAD 符合发布计划。沿用上面的 `CRAFTAI_INPUTS`；输出的**父目录须已存在，目标目录须不存在**。有旧包就改用另一个新目录，保留旧包及其清单。

```powershell
git status --porcelain
git -C ../CraftAI-World status --porcelain
python -B release/build-preview.py --world ../CraftAI-World --out ../mc-qa/preview
```

[build-preview.py](build-preview.py) 自行再做一次默认完整构建，不要求先手工跑 `check all`。它核对 JAR 回执、模组 ID 和归档内容；World 由 `npm pack --ignore-scripts` 取包，检查已跟踪文件、允许清单、入口和 Cortico World API 6，再转换成 ZIP。两仓在开始和结束时都要干净，提交不能变化。

| 输出 | 核对点 |
| --- | --- |
| `ourscraft-1.0.0-rc.1-mc1.21.1.jar` | 游戏下载件，模组 ID 沿用 `longlong_worksite_observer`。保留原配置、存档标识和命令，不内嵌第三方模组。 |
| `ourscraft-World-1.0.0-rc.1.zip` | 桌宠下载件。内层 `ourscraft-World/package.json` 的包名为 `cortico-world-craftai`，API 6，宿主扩展 ID 为 `craftai`。 |
| `首次安装.md`、`versions.json`、`SHA256SUMS.txt` | 核对安装说明、两仓提交、各自版本、文件名、依赖或 API 和两件的分发摘要。两端版本分别读取，需人工确认同为 **1.0.0-rc.1**。 |

清单中的 `built; fresh-install acceptance not implied` 表示只完成构建。脚本不发布到 GitHub，不打包 SDK、Minecraft、整合包、测试模组、存档或模型配置。`首次安装.md` 是原文副本，脚本不生成整套离线手册；若随附手册，另查首页、第一晚、星灯、学机器、图鉴、地图、章节互链和返回路径。

## 用同一批成品验收（P8–P14）

先做没有 QA 模组的全新实例试装，再按[场景、参数和判据](../qa/stall/README.md)做可重现的隔离回归。`--jar` 选上面的下载件；World 联调用 `--world-package` 指向本次 ZIP 解压后的内层目录。不要用源码加载成功替代玩家安装。

### 普通单人档与旧档

1. **只装游戏。** 全新实例的 `mods` 只放官方 `mineai-0.1.4-neoforge-1.21.1.jar` 和本次 JAR。新建不开放局域网的单人生存档，不开作弊、外接大脑或模型。按 **J** 或背包「手账」查配方和背包，关闭一项功能、重开后复查。兼容命令另测 `/craftai recipe minecraft:crafting_table`、`/craftai bag minecraft:iron_ingot 32`、`/ourscraft desk` 和 `/ourscraft play`。
2. **两条无指令首晚。** 按[点灯之约](../docs/first-install.zh-CN.md#先走一条亮起来的小路)分档走：无人买货时用 3 支现成火把，离店点灯、回信、验路、合账、印票，收入为零；有制图师时按真实报价卖纸、制灯，核对预留、钱箱和灯路。回归分别用 `journalfirst`、`journalvillage`。正常退档，重进核对实物与记录。
3. **星灯和手册。** **J → 顶栏「星灯」→ 今晚｜挑主题｜她的梦｜试机｜技能本｜脚印**。查新档不提前揭示后期、已接故事能续、成长按本人和队伍区分。用原版炉试一批、换向复做，检查实际扣料和技能记录；再查满箱恢复、暂缓与遗忘。无书英文小窗和装 Patchouli 的中文常规窗分别从「今晚」「试机」问号翻到末页，Esc 返回。
4. **旧档分两路直升。** 游戏 `0.4.0-preview.1` 配 World `0.10.0-preview.1`，游戏 `0.5.0-preview.1` 配 World `0.10.0-preview.2`。分别从保留的 `night` 和 `journalfirst` 测试副本跑 `journalupgrade` 和 `starsupgrade`。查前者旧账与设置，后者路灯、单据、原票与新第四幕。两项只验游戏端；原 World 设置和普通实例升级另查。
5. **可选模组分开记。** Mekanism 10.7.14.79 与 10.7.19.85 各开新场。FTB 测试章节用 `starsteam` 从「脚印 → 打开这页任务书」直达本队工作台原页。ATM10 原样章节用 `starsatm` 翻本队任务；完成工作台后应能搜到预设之外的木镐。两章与全量开局分别留证。
6. **后期专场。** 开局配方注册无错不能替代祭坛复测。`starsaltar` 查前置未开；`starsgraduate` 预置 13 个直接前置，不算从零通关。MI 2.3.5 出料入仓时两项 FTB 计数均为 1，只有主线完成，自动化未完成，59 项奖励均未领。取星不重复记数。携同一颗星离开 40 格再归来，保存相册后再接日常。

### 系统配对与真实操作

1. **安装 World。** 用支持 Cortico World API 6 的独立 Coopanion 测试环境。将 ZIP 解到长期保留的新目录，按包内 `docs/windows-install.md` 保护已有定制；手动安装时选直接含 `package.json` 的内层目录。启用后核对版本。分开观察游戏未开、未选同伴、已配对、切档或退档后的状态。
2. **先只读。** 在本档开启协作交货功能、MineAI「外接大脑」。对准自己的同伴，**J → 齿轮 → 连接 → 游戏同伴 → 选择眼前同伴**；到 **Ours Craft World → 连接游戏** 从 MineAI 本机配置导入，按短号选同一位，确认只读配对并测试游戏连接。已有配对先回登记维度等原同伴加载，重选会清除跟随、交货许可。用隔离档实物核对查询，注意桌宠查同伴背包、手账查玩家背包。
3. **动作逐项授权。** 普通档默认不跟随；在游戏里允许跟随（兼容命令 `/craftai allow-follow`），检查真实位移、原生停令回执和停后不再续发。撤权或断开后旧指令必须作废，交货另行确认。专用 CraftLab 的结果不代替普通档。断开桌宠不会停店。
4. **一起动手。** 对照[本次连接的许可](../docs/permissions.zh-CN.md#让她自己试一试)。在 **J → 星灯 → 技能本 → 一起动手** 填写本档「称呼」，确认后查同伴用自身库存试做。保持手账打开，改同一份 Skill，核对「心得」和「看做法」两页当局刷新。清空称呼再保存，同伴上下文应不再提供该称呼，且与陪伴小提醒分开。
   - 同一作者用原短名修订主题，已接或搁置的幕照旧，后续读新版。成长记录当局刷新，Lua 保存后下一段调用可用，正在执行的调用不换稿。换 Java 模组要退出重启。
   - 用「收起工具」或退档撤权，核对故事仍可接续。「停下来」只停试机，End 停自动分享。
5. **分开验模型。** `run.py` 启动的 `bridge`、`together`、`starsworld`、`starsfield` 使用预设输入。独立模型自选工具、编写 Lua 和 Skill 的试验另记。真实桌宠模型须获相应授权，可能产生费用；用宿主「已连接的模型 → 测试连接」，再由 F8 或桌宠手动发目标，按实际游戏数据核对回答和动作。QQ 查停、自动陪看和免按键语音不能发起「一起动手」。

## 回退与放行

- **升级前**先在旧版核对营业安排，必要时停业并分别撤回跟随、交货；正常退档并关游戏。备份完整存档、实例配置、票根、MineAI 模块库、原加载器与模组、World 包和设置。只在副本中换包，同一模组只留一份。独立 [.267 / .268 工坊试装](../docs/read-only-workshop-neoforge-268.zh-CN.md)沿用各自的实例和回执。
- **回退**先另存新版进度，恢复旧加载器、旧模组、配置和升级前完整备份；停用新版 World，恢复原配套包与设置。旧版不要直接打开已被新版写过的世界。按[退回旧版](../docs/first-install.zh-CN.md#退回旧版)复查营业与授权。
- **通过后才标记为可试用。** 逐件核对无私有运行信息。发布说明附版本组合、实际覆盖范围、脱敏证据、已知限制与回退办法。模型、旧档、其他整合包等缺测项单列；变更成品后重验受影响项。公开发布另行确认。
