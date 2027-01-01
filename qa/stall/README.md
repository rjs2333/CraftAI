# ourscraft「星灯」隔离单人档验收

游戏与可选的 Ours Craft World 均为 **1.0.0-rc.1**。在 **CraftAI 仓库根目录**用 Windows PowerShell 运行 [run.py](run.py)。先选要回答的问题：

- **不接桌宠，能否玩完第一晚？** `journalfirst` 看无人买货时点灯、合账、印票；`journalvillage` 看天然雪村卖纸、制灯和验路。两场都不用输命令。`night` 另查出门前退档重约，`homecoming` 追同一位顾客的委托和感谢笺。
- **新档能看到什么，换队、重进后还算谁的？** 从 `starsbook` 开始。核对旧版七项串联用 `full`；它不包含星灯，也不代表整包 ATM10。
- **要验下载件？** 先看[双仓构建与发布条件](../../release/README.md)，用同一批 JAR 和解压后的 World 重跑选定场次。热改脚本联调、真实模型和宿主安装分别留证。

## 按目标查机台（手册）

配对并开启「一起动手」后，`workshop.studio.guide("mekanism:enriched_iron")` 只读准星所指的方块，传空字符串则不限产物。需要机器和配方权限。返回空字符串表示无法读取；成功时是 JSON。每组最多四项，`more` 表示有省略。

- `recipes` 是依现场和同伴物品推得的候选；`requirement` 是该条目的辅料提示，`supply` 是机台当前读数。没有适配器时不推断配方，未知能量为 -1。
- `observed` 是本档同类机器上仍通过版本和配方校验的批次，`source` 区分记录方式；不代表当前机器已开工，也不能从观察推断是谁操作的。`stale` 仅列失效的配方 ID，不能用于复做。
- `starslab` 和 `starsmek` 直接用测试角色的物品核验服务端数据；`starsworld` 用配套 World 验证同伴调用。新增读接口，沿用原存档字段。灌注批次在原签名的物品数据前加入灌注物注册名；缺少灌注物的旧批次需复验，不会自动改写。旧 World 仍可用原接口；回退时换回原配套版本和升级前存档副本。

## 双人相机

`starslens`：在自然生成的雪村找双人可站立位置，实拍首访、取消再合影、验证三秒与主视角，随后在布置的草地上实际跑动拾取白桦并重进。看 screenshots 中的 duo-village、portrait-zoom、running-zoom；results.txt 的 lens winner 记录实际绘制的机位，重复行包括预热、预览及最后一次曝光。

`starslensworld`：指定本批 `--world-package`，由 check-shore.mjs 导入测试档的本机 MineAI 配对。拒绝、重复请求、玩家同意、开关、侧面、远景和移动取消使用实际界面及工具。倒数途中通过手账服务端接口撤权，另验换伴、离场和村民入镜。每次中断都检查底片键集合，不以当前可见页数代替。测试在封闭小屋验证无可用机位时的行为；首次合影经工具署上手记，重拍后再进档逐字节比对原照并核对原手记。输入由脚本提供，不调用日常模型。

## 准备一次，按需选一项

需要 Python 3.11+、JDK 21（`java`、`javac` 都在 PATH）、自己的 Minecraft 1.21.1 客户端和 NeoForge 21.1.268 运行库。以下用仓库旁的 `mc-qa` 举例，换成自己的目录。启动脚本不下载依赖。

- `inputs/`：按 [dependencies.sha256](../../dependencies.sha256) 的相对路径备齐全部 SDK 输入，含 `game/mods/mineai-0.1.4-neoforge-1.21.1.jar`。脚本自行取出内嵌的 Numen API。
- `runtime/`：`versions/1.21.1/` 下的原版 JSON 和 JAR、`versions/neoforge-21.1.268/neoforge-21.1.268.json`、两份 JSON 引用的完整 `libraries/`。开游戏还需 `assets/`（含 `indexes/17.json` 和对应资源）。分开存放时在命令末尾加 `--libraries '库目录'`、`--assets '资源目录'`。

```powershell
python -B qa/stall/run.py --help
$qa = '../mc-qa'
$env:CRAFTAI_INPUTS = (Resolve-Path "$qa/inputs").Path
$jar = "$qa/preview/ourscraft-1.0.0-rc.1-mc1.21.1.jar"
$common = @(
    '--jar', (Resolve-Path $jar).Path,
    '--runtime', "$qa/runtime",
    '--out', "$qa/runs"
)
```

从源码排查时，在设置环境变量后先执行 `python -B check all`，将上面的 `$jar` 换成 `'build/worksite-observer-1.0.0-rc.1-neoforge-1.21.1.jar'` 再定义 `$common`。`check core` 不产出 JAR。`run.py` 也可用 `--inputs '输入目录'` 覆盖环境变量。

```powershell
python -B qa/stall/run.py native @common
python -B qa/stall/run.py journalfirst @common
python -B qa/stall/run.py journalvillage @common
python -B qa/stall/run.py survival @common
```

- **一次跑一项。** 除 `native` 外需 Python 的 `pywin32`。客户端在单独的非输入 Windows 桌面静音运行，不会切换桌面。看本场 `desktop.log` 确认窗口归属，`game/screenshots/` 看游戏直接保存的画面，`game/results.txt` 看操作结果。无法隔离时停止，不回退到当前桌面。
- **每次新建。** 看终端的 `Isolated run:`。例中写到 `../mc-qa/runs/<时间>-<场景>/`；省略 `--out` 默认写到 `build/trial/` 下。离线角色 `OursTrial` 使用独立的 `game/` 和模组目录，不读启动器的存档或模组列表。`journaltitle` 不开档；两项升级只开旧隔离档的副本。场景内的「重进」是重开同一存档，不是重新执行命令。
- **区分布景与实测。** [Trial.java](Trial.java) 和各 Stage 会给物资、调时间、移动角色、调用服务器操作或点击界面。新建的 `journal*`、`booknight`、`stars*` 单人档使用和平、无作弊生存，不预做旧版固定首单；打开原版聊天输入框即失败。这种检查能发现误开聊天框，不能证明全程只用了玩家输入。仅下文五个雪村场景开启自然结构。

## 星灯：先在普通档核对手账（P8–P14）

按 **J → 顶栏「星灯」**，依次可选 **今晚｜挑主题｜她的梦｜试机｜技能本｜脚印**。背包的「手账」也是入口。原「今晚玩什么」七个主题仍在。对照[星灯手账](../../docs/starlight.zh-CN.md)和[学机器](../../docs/starlab.zh-CN.md)，先不装 World、Patchouli 或机器模组。检查「齿轮 → 基础」里本档生效的「学习记录」；试机还需查库存、查配方和工位观察。

```powershell
python -B qa/stall/run.py starsbook @common
python -B qa/stall/run.py starspocket @common
python -B qa/stall/run.py starstravel @common
python -B qa/stall/run.py starsdream @common
python -B qa/stall/run.py starsforget @common
python -B qa/stall/run.py starslab @common
python -B qa/stall/run.py starsrepeat @common
python -B qa/stall/run.py starsline @common
python -B qa/stall/run.py starsguide @common
```

| 场景 | 应观察到什么 |
| --- | --- |
| `starsbook` / `starspocket`（P8、P10） | 中文常规窗 / 英文小窗。给 5 块木板、不给原木；换一批、换心情，翻七个主题和「一路走来」，先不透出后期目标。选船作结尾，搁置再接续，给白桦原木、登船。手账不关，新绿宝石应出现在脚印。这里抽查开局，不把 128 个预设都算成实玩。 |
| `starstravel`（P8、P10） | 和平档按经历开放下界、末地与屠龙，核对本人击杀统计，不顺带解锁工业线。跨维传送、飞龙位置由场景安排，剑击与击杀用原版逻辑。 |
| `starsdream`（P12） | 海边小屋从提起、暂缓、重进到续约。水面和屋壳是布景；缺床、缺灯时不能收尾，补齐后查命名、相册引用和拒绝后不催。 |
| `starsforget`（P12） | 静默与恢复；忘记首颗绿宝石后，再拾取两次且中间重进，记录不复生。删除第一幕不能抹掉第二幕和工作台脚印。 |
| `starslab`（P11） | 烟熏炉预览取消不扣料。七次实料中，塞旧成品、停止观察、原地换机、同 ID 改配方不记功；三次真实完工计入技能本。查换向、重进、开页改配方与恢复；同时核对手册读数中同 ID 改时长后旧成绩失效、还原后两批可用。测试档用专属标签指定牛肉，保持配方 ID 和标签名不变，重新绑定成员并重建原料：加入胡萝卜时保留两批，移除牛肉时只留失效提示。 |
| `starsrepeat`（P11） | 四炉复考：A 是旧课，B 是本幕第一炉，C 改烧玻璃不算，D 与 B 同配方、不同朝向才收尾。核对实物 3 石头、1 玻璃。 |
| `starsline`（P11） | 两座熔炉、满箱、3 块圆石。首件停在后炉，腾出一格后继续；4 次原版烧制、余 1 圆石、交 2 平滑石头，只记一幕。 |
| `starsguide` / `starspages`（P13） | 从 J 点「今晚」「试机」两处问号，翻到底、向左再向右，Esc 应恢复原页和原选项。英文无书查 4 + 5 页速查及目录下排；中文装书查 3 + 4 个跨页，再从「技能本」的帮助跳到「一起动手」看更新说明。有书命令见下文可选模组。 |

## 手账与帕秋莉（保留 0.5 路径）

以下沿用无聊天框检查。部分场景还用原生挂钩、游戏菜单和服务器数据对照操作结果；这与兼容命令回归分开看。

| 场景 | 验什么 |
| --- | --- |
| `journaltitle` | 标题页搜索 ourscraft，点 NeoForge「配置」，核对游戏内许可不可改，查看显示、帮助和原生配置，返回同一个模组列表。 |
| `journalfirst` | 无顾客、无作弊。背包进手账，改称呼、看无书速查。货箱内 27 张纸和 3 支火把，包内 1 张纸作样品。核对价格、预留和标记笔；离店点灯、回信、持信刷新、取消提前交卷、验路合账、审样和印票。纸不减少，收入为零；整张 PNG 逐像素核验。 |
| `journalsettings` / `journalcompact` | 中文 550×325 和英文 320×240 逻辑像素。进入十类设置，覆盖、取消、手输偏好码、读回、重开同一档、恢复继承。不访问系统剪贴板。 |
| `journalswitch` | 经营收窄与放宽、记忆隐藏和提起权限、媒体限额、已有店铺但没有配对。改偏好不能打开麦克风、授权开店或替本人配对。 |
| `journalguard` | 换目标、撤回、过期、重复确认、满包拒发单据、签注与撤权。 |
| `journalconsent` | 限 1 单从回执复业、取消和确认。临时静默与永久关闭分开查，使用真实报价检查指定交易行。 |
| `journalaccess` | 新档从齿轮选定自己的 MineAI 同伴；跟随与交货分别取消、确认、收回，重选同伴清除两项旧许可。只有登记货箱后才可开放本人 QQ 查停；断开后再核对查停已撤回。 |
| `journalpicker` / `journalpocket` | 中文 550×325 与英文 320×240 逻辑像素。按成品与完整配方号查原图和简表，同一物品跨行联算，空手挑普通摊位货品，预览不登记。 |
| `journalbook` / `booknight` | 背包合成、十页问号的帮助与返回。前者再经速查目录打开故事、设置和排错。后者额外传 `--optional-mods`，目录中须有 `Patchouli-1.21-88-NEOFORGE.jar`，点原生翻页箭头看完首篇五个跨页，再验证主手实体书。 |

## 两条独立的旧档升级（P14）

用旧版留存的**整个通过场次目录**，不要传 `game`、`saves`、玩家存档或启动器目录。把下例时间戳换成自己的。`@common` 始终指向本次候选；不要用当前 JAR 新跑一次来代替旧版来源。

```powershell
python -B qa/stall/run.py journalupgrade @common --from-trial "$qa/runs/20261229-185151-night"
python -B qa/stall/run.py starsupgrade @common --from-trial "$qa/runs/20261230-011405-journalfirst"
```

| 旧游戏 → 1.0.0-rc.1 | 来源与核对点 |
| --- | --- |
| 0.4.0-preview.1 → `journalupgrade` | `YYYYMMDD-HHMMSS-night`。读回四笔流水、三处灯位、故事、限单和配置来源，再用 J 读账。 |
| 0.5.0-preview.1 → `starsupgrade` | `YYYYMMDD-HHMMSS-journalfirst`。核对称呼、七格路、三灯、B3/B4 和逐像素相同的灯票。旧进度不冒领星灯成绩，新写一则手记进入第四幕，重进不重复。 |

仅这两项必须传 `--from-trial`。脚本查目录名、`scenario.txt`、原场次与整场通过记录、无失败行、测试模组及固定离线角色；**来源版本另对旧包清单**。它只把原 `game/saves/Trial数字` 复制成新场的 `game/saves/TrialUpgrade`（跳过 `session.lock`），带上实例的 `game/config/craftai-server.toml`；0.5 还需存档旁的 `game/ourscraft-souvenirs/ticket-0001.png`。不要用链接补缺件。两条都不验证 World 迁移，玩家副本与回退见[发布验收](../../release/README.md)。

## 远行、守店与回家验路

| 场景 | 要核对什么 |
| --- | --- |
| `night` | 无村民的生存档。跟手账高亮项点选货箱、钱箱、村路和约定。出发前退档或叫停都不应扣料；重新约好后离开 12 格，放完预置的 3 支火把，读信、回家验路、签收。没有交易或收入。 |
| `base` | 生存档，布置固定制箭师，用原生报价。查同箱和底价拒绝、加工 4/8 重进取消、新单 4/4、满钱箱和遮挡。离柜但仍加载时核对成交、制灯、留货与实地验路，再重进检查换箱不继承授权。 |
| `shift` | 生存档。手动打烊、重新开工与重新开摊，核对两种预留量，撤权后退档重进再登记。只在独立档把运行时刻调到换班前，观测换班前后计数、限单与实物；扩建缺板时工作台仍能备纸。 |
| `outpost` | 生存档，布置固定制图师。离开 512 格，核对区块确实卸载、库存未知、订单不再推进。回来核账，共箱预留取高，重进保留 9、手改才降到 6；再查门框与柜台扩建、取走火把不重复加工和破路拒验。 |
| `commission` | 村路委托：拒绝旧回执、手插的第三盏灯和换钱箱后失效的约定；恢复后再交。另查做完 96 张纸、近期流水翻页后仍能凭原单交付，不重复收款。 |
| `story` | 三幕故事：拒绝、等客失败转补货、旧单和半单不算、暂停故事不替店铺停工。遇阻改道，结局前再核实路况。 |
| `reroute` | 纸铺无人收纸，三灯已亮。手账改道备货，新纸 3/4 不算交齐；两批共做 6 张后寄信。核对满架结局、原委托及同一张验路单，基地交易收入为零。 |
| `kiln` | 先用原版熔炉跑出 31 秒个人最佳。等不到顾客，改走窑炉。旧纪录和新炉 2/3 都不算，3/3 出炉时只提醒一次，给出实际绑定的手账键。退档重进，用本轮 32 秒寄信、回村验路。 |
| `desk` / `deskcompact` | 从旧手册进入十页手账，检查标签和按钮。英文小窗还要翻完技能学习的两屏、退回原页。从背包选货、看条款、确认登记，在钱箱预览中取消。标记货箱不等于同意交易。 |

**天然雪村**：固定种子 `42814`，新建带结构的无作弊生存档。村庄、居民、就职和报价来自游戏；测试代码找村、备货、安排角色视角与时段。各场景独立建档，不接着上一项跑。

| 场景 | 天然行为和人为布置 |
| --- | --- |
| `village` | 不改村民职业、AI、位置或报价。放箱、主手取样、当面成交，再邀熟客走到村庄土径。到店不算付款；核对第二次成交、预留 3 和打烊后愿望引用的首单。 |
| `door` | 邀请前把已成交的村民放进制图屋，关上原门；邀请后不再移动他，观察推门、下云杉台阶、走到土径再成交。 |
| `lanternvillage` | 在制图屋布置售货窗、箱子、工位、路面和物资。等自然就职的制图师收纸，离柜后在站点仍加载时按原价成交，留 3 张纸、做 4 支火把、放 3 支，回家验七格路。 |
| `journalvillage` | 用手账在天然雪村登记纸铺、预约离店等客。出门前不扣料，出门后核对制图师实收 24 张纸、箱内留 3、钱箱多 1 颗绿宝石，制 4 支火把、插 3 支。读信、验路签收、停业。全程监测聊天框。 |
| `homecoming` | 同档同一位制图师：先划路、约定、接委托，从委托给出的草稿预约等客。在家经过两次可成交时机仍不动，离店成交、制灯、读信、回来验路。按现场情况当面交回或留在原工作台，核对感谢笺、迎客结局、灯票与已保存相册页引用同一次验收。 |

## 备料、教学、协作与留念

下表场景先在创造平台摆 6 个铁锭，给工具匠设定 **4 个铁锭换 1 颗绿宝石** 的测试报价。通过原版交易菜单实际成交，读账、重进，再开始专项。固定报价能复查扣料和回执，不能证明自然村民会给这个价。前面的 `journal*`、`booknight` 和 `stars*` 不会预先做这笔交易。另见下文 `reuse`，它在摆好工具匠后接手，首单由客户端操作完成。

| 场景 | 要核对什么 |
| --- | --- |
| `checkup` | 原版熔炉空槽、缺燃料、玻璃堵口、补料和上锁；没装 AE2 时拒绝报价。 |
| `pantry` | 当档配方图、告示牌与栅栏合算、替代材料、预留、返桶和余料的三种独立方案。检查不偷用背包、不把拆合算新增、不扣料。 |
| `coach` | 交易后只有 3 块木板。点教练给的配方图核对摆法，再补 1 块，用原版 2×2 合成格做工作台，核对旧卡失效和采石建议。 |
| `skillcard` | 在三座炉子示范、换炉实考；由命令投煤，等原版熔炼出石头，再查确认、反例、撤销和同档重新导入。 |
| `blueprint` | 创造审图、导出 JSON，转生存后重新导入、审批、手搭。查旧确认、外人代填、临时箱挡路；移箱后保留已扣的 4 格，最终逐格核对 16 格。 |
| `takeaway` | 跨档带走技能卡和门图。先后启动两个客户端，各建一档。 |
| `crew` | 村民成交、主人收款、开箱存入，分别查参与者的见闻；同职业替身、旧库存和取消不能算交接。 |
| `lookout` | 本档主动提醒：拾取新材料、聊天时延后、缺料持续才报、低血、Home 静默与恢复。掉落物和低血由测试代码设置。 |
| `album` | 从首单查来源，命名、改名、现场拍照、翻页；撤回手记和删除相册页后检查引用失效，原始首单仍可查。 |
| `souvenir` | 开张票和灯路票：放灯未验不能出票。编辑、预览、确认后导出，逐像素核对 `game/ourscraft-souvenirs/ticket-0001.png` 和 `ticket-0002.png`。 |

`takeaway` 第一档退出并确认导出后，[启动器](run.py) 才会新建第二档 `unpack`。**不要单独运行 `unpack`**，它不是命令行选项。只复制 `game/carry_skill.txt` 和 `game/ourscraft-blueprints/carry_gate.json`，不复制存档、成绩或授权。第二档从 0/2 重考后，保留旧命令导出预览，再用 J 打开「工坊助手 → 更多 → 技能学习」，实点「预览技能卡」，检查页码、规则、30 秒时限和后续按钮。界面只到预览，不复制。另需重新批准门图，落下 2/13 格不是完工。两份输出都要查。

## 旧玩法与客户端回归

| 场景 | 要核对什么 |
| --- | --- |
| `native` | 无窗口。编译并逐个执行 [test/real-mc](../../test/real-mc/README.md) 下的 `*Test.java`，使用实际 Minecraft 类与组件编解码，不建世界、不触发实机事件。 |
| `survival` | 无作弊生存平台，布置固定制箭师但不改报价。开箱取货、成交、余 3 根木棍；预览木石门，拒绝代放与撤块，按 1 + 12 格扣料跟搭，查错放、外部代填、作品存档和同坐标跨维度愿望。 |
| `full` | 固定首单与重进后，按顺序跑 `visit` → `guide` → `wish` → `skills` → `challenge` → `journey` → `relay`。最后再次重进，读回账本、愿望、技能、旅行、手记、工厂纪录和作品。 |
| `shop` | 只跑固定首单、查价不扣货、重进不重复记账和熟客识别。 |
| `reuse` | 用 [MCP Test 的客户端输入与容器操作](mcptest/SOURCE.md) 输入两种命令前缀，查回车前无动作、开箱 6→2、过期容器 ID 被拒和首单入账。仅本项编入这些类，无须另装 MCP Test。 |
| `visit` | 恢复固定熟客的 AI，查邀请时共箱预留取高、原生寻路、到店和第二单。 |
| `descent` / `divert` | 布置台阶，在熟客下落时触发导航重算。前者看临时空路径后落地续行；后者注入别的目的地，查旧预约撤销、新目标保留且未收款。 |
| `guide` / `compact` | 点击旧手册七页、两种摊位和主手取样、三种接龙与作品集；切生存看用料，接续旅行、找回已答应的愿望、收起可选愿望。核对手账表单、条款和结果页。`full` 内会跳过最后的接续和归档步骤，要查这些请单跑。 |
| `wish` / `wishes` | 前者查绿宝石展示框、十六色羊毛与拒绝蜜蜂；后者另查小屋、附近手记与删除、命名蜜蜂、矿车中断和重乘。 |
| `skills` | 换炉朝向、槽位与遮挡、反例、修订、现场冲突和遗忘。 |
| `challenge` | 原版熔炉竞速、箱子进出、堵炉恢复和个人纪录。 |
| `journey` | 传送代替走路，查沿途采样、返程、寻宝高度、手记问答、封信到期与撤销行程。 |
| `relay` | 创造接龙，查占地、旧确认、碰撞与撤回；三轮盲搭、揭晓、49 格连通和作品保存。 |

常规窗口为中文 1100×650、GUI 缩放 2（逻辑 550×325）；`compact`、`deskcompact`、`journalcompact`、`journalpocket`、`starspocket`、`starsguide` 为英文 960×720、缩放 3（逻辑 320×240）。验界面还要看本场截图的折行、末页、遮挡和返回位置。

## 可选模组：两版 Mek、测试任务书和帕秋莉（P8、P11、P13）

`--mekanism` 指向**单个 JAR**；`--optional-mods` 指向**目录**，把对应行的原名文件直接放在目录下。脚本只复制所选场景点名的模组，不会导入整份目录。`checkupae` 和 `coachmix` 两个参数都要。下列各行独立运行。

```powershell
$mods = "$qa/optional-mods"
$mek14 = "$mods/Mekanism-1.21.1-10.7.14.79.jar"
$mek19 = "$mods/Mekanism-1.21.1-10.7.19.85.jar"
python -B qa/stall/run.py starsmek @common --mekanism $mek14
python -B qa/stall/run.py starsmek @common --mekanism $mek19
python -B qa/stall/run.py machines @common --mekanism $mek14
python -B qa/stall/run.py machines @common --mekanism $mek19
python -B qa/stall/run.py powerhere @common --mekanism $mek19
python -B qa/stall/run.py checkupae @common --mekanism $mek19 --optional-mods $mods
python -B qa/stall/run.py coachftb @common --optional-mods $mods
python -B qa/stall/run.py coachmix @common --mekanism $mek19 --optional-mods $mods
python -B qa/stall/run.py starsteam @common --optional-mods $mods
python -B qa/stall/run.py crewmaid @common --optional-mods $mods
python -B qa/stall/run.py booknight @common --optional-mods $mods
python -B qa/stall/run.py starspages @common --optional-mods $mods
```

**一次只装一个 Mekanism。** ATM10 样本用 10.7.14.79，另一路用 10.7.19.85，模组声明分别是 10.7.14 / 10.7.19。按场记录文件版本和实际配方、产物 ID。`mekskill` 验异版卡被拒、同版导入从 0/2 开始；两个独立新档不等于拿同一存档换版。另见[接口卡与复考](../../docs/skillcard.zh-CN.md)。

- **FTB 基础四件**：`architectury-13.0.8-neoforge.jar`、`ftb-library-neoforge-2101.1.13.jar`、`ftb-teams-neoforge-2101.1.2.jar`、`ftb-quests-neoforge-2101.1.9.jar`。
- **FTB 六件**：基础四件加 `ftb-filter-system-neoforge-21.1.0.jar`、`ftb-xmod-compat-neoforge-21.1.3.jar`。`coachftb`、`starsteam` 用六件；`coachmix` 只取基础四件，另取 AE2、GuideME 和 Mek。三项均由 [PackCoachStage](PackCoachStage.java) **写入专用测试章节**，不要与原样 ATM10 章节混用。

| 场景 | 依赖与核对点 |
| --- | --- |
| `starsmek` | 生存档两台异向冶金灌注机。煤转碳、断电恢复，把 A 的成品塞进 B 不记功。手册核对主辅料、换向证据和富集铁与钢粉的成绩隔离。另在真实化学品注册表重绑碳标签：保留碳时成绩有效，移除碳即失效，恢复后可再次复用。铁锭 → 富集铁 → 钢粉，熔炉实出两块钢，再用富集室做 1 矿 → 2 铁粉。 |
| `machines` | 同档依次跑 `mekskill` 和 `power`，可替换场景名分开跑。前者用三台标准富集室查朝向、输入、输出、停用、反例和接口卡；后者在测试工位策略下查断电恢复与一炉能耗。 |
| `powerhere` | 无预写工位策略，每轮授权眼前一台富集室。查取消、断连重连、遮挡撤权、恢复和能耗。此处「普通」指权限环境，仍有固定首单布景。 |
| `checkupae` | 另备 `appliedenergistics2-19.2.11.jar`、`guideme-21.1.9.jar`。查富集室缺电及两套独立 ME 网络的属主、缺样板、取消、换目标、缺料和 CPU。试算后 4 块圆石仍在，不应提交合成作业。 |
| `coachftb` | 任务书与前置进度由测试代码设置，用真实团队数据查 1/4、背包 2、还缺 1，过滤隐藏与锁定项，刷新后打开原生任务页。另查任选其一的前置、白桦原木过滤和工作台解锁。 |
| `coachmix` | 沿用真实双网、处理样板和任务书。修路要 4 块石头，队伍交过 1 块，背包有 2 块。从任务详情进备料单和 ME 试算。拿走 1 块石头、带上 1 块圆石，再点同一张卡，清单应列需备 2、可用 1、还差 1，每批 200 刻，热源未核。报价途中备齐须提示过期，队伍进度、库存和 CPU 均未被试算改动。 |
| `starsteam` | 手账保持打开，个人队 → 新团队 → 原个人队。核对原约定暂停、回队续约和白桦交付；团队用现成工作台打勾不算本人合成。回原队后从「脚印」选刚解锁的工作台，点「打开这页任务书」，核对 FTB 原生页面显示本队任务 `282CE3A088AE5CFB`，不能只看按钮回执。 |
| `booknight` / `starspages` | `Patchouli-1.21-88-NEOFORGE.jar`。分别与无书的 `journalbook` / `starsguide` 对照，核对原生翻页与原页返回。 |
| `crewmaid` | `[车万女仆] touhoulittlemaid-1.5.0-neoforge+mc1.21.1-release.jar`（含方括号和空格）。生存同伴在交互距离内给无主女仆喂 1 块蛋糕，查蛋糕消耗和真实归属。再查玩家名下女仆被拒、撤权、原生拾取货款 3→4，原岗位不变。测试中直接调用同伴交互，不用外部模型。 |

## ATM10 原样任务与真实祭坛：另备隔离实例（P8、P11、P14）

`starsatm`、`starsaltar`、`starsgraduate` 是 [Trial](Trial.java) 的场景名，**仅靠本仓 `run.py` 不能准备这三场**。它会新建目录，不会把已有实例的模组、任务、脚本带进去；`--optional-mods` 也不作整包导入。缺少专用启动环境时，用上面的 `coachftb` / `starsteam` 验任务逻辑、`starsmek` 验机器，原样章节和后期结局另列待验。

复现下列样本需在**启动前**另备全新的测试目录、独立用户与临时目录、离线网络隔离、足够的内存及同版 Trial 启动标记。离线角色本身不能拦截第三方模组联网。只选用有权使用的公开模组与内容定义，不复制个人配置、旧档或整份实例，不接桌宠。以下数量另加锁定的 MineAI、指定 ourscraft 和本次 QA 各一件。

- **原样两章（27 个公开 JAR）**：取 `config/ftbquests/quests/` 下的 `data.snbt`、`chapter_groups.snbt`、`lang/en_us.snbt`，原样保留 `chapters/` 的 `mainquestline_part_1`（36 项）和 `mekanism`（96 项），以及 `reward_tables/` 的 `common`、`uncommon`、`mekanism` 三份 SNBT。不加载 KubeJS 或 ATM 插图，不能据此判断缺席的星辰章是否正确隐藏。
  - 用上文 FTB 六件、Mekanism 10.7.14.79 及同版 Generators、Tools，另加 AllTheOres 3.1.6、AllTheTweaks 2.6.5、Crafting on a Stick、Generator Galore、Cooking for Blockheads、Balm、Potions Master。
  - 奖励表及依赖还要 AE2、GuideME、Functional Storage、Titanium、Iron Furnaces、Modular Routers、Pipez、Powah、Cloth Config、Productive Bees、Waystones，均取对应样本版本。
- **全量样本（439 个公开 JAR）**：含 Modern Industrialization 2.3.5、KubeJS 2101.7.1-build.181，CC:Tweaked 仅保留 1.115.1，不混入重复旧模组。保留原 57 章、47 张奖励表、10 份语言文件、分组和全局数据。全量启动要单独安排内存和超时，不能照搬普通场的 3 GiB 堆。
  - KubeJS：核对 16 个启动、4 个客户端、146 个服务端脚本，`kubejs/data`、`kubejs/assets`，以及 `kubejs/server_scripts/Tweaks/` 下的 `disable_biome_modifier_ids.json` 和 `disable_loot_table_ids.json`。
  - 神秘农业：在 `config/mysticalcustomization/` 下补齐 `tiers/magical.json` 和 `crops/` 中的 12 份公开定义。若出现 38 条缺精华的配方注册错误，先核对下面的文件名，再另开新场查 `game/logs/kubejs/server.log`，不要靠删配方消错。

<details>
<summary>12 份作物定义的文件名（后缀均为 .json）</summary>

`allthemodium`、`vibranium`、`unobtainium`、`kivi`、`darkstone`、`azure_silver`、`crimson_iron`、`entro`、`sky_steel`、`black_quartz`、`unexplored_wood`、`xychorium_gem`。

</details>

| 场景 | 核对办法与界限 |
| --- | --- |
| [`starsatm`](StarAtmStage.java)（两章或全量） | 按需翻本队可开始、未完成的任务，每页至多 12 项，逐项对照快照。`#minecraft:logs` 接受白桦原木、拒绝白桦木板；持有白桦原木后，已完成的原木任务不再列出，工作台任务开放。工作台完成后，搜 `Wooden_Pick` 应命中十个预设里程碑以外的木镐 `7975C7145572C438`，查 `PASS ATM10 browse`。 |
| `starsatm` 续查 | 粗锇 → 锇锭 → 冶金灌注机 → `alltheores:steel_ingot`。物品由场景供给，FTB 判持有，不算亲手制作。另用 `starsmek` 对照两章环境与单 Mek 的实际出料；`mekanism:ingot_steel` 同标签、不同 ID。两章到钢为止；全量另查 `PASS ATM10 AE2`：箱子解锁充能器，持有充能器后同一任务转为 `started`、下一项是 `ae2:inscriber`。 |
| [`starsaltar`](StarAltarStage.java)（全量、未开前置） | 预布 MI 多方块、材料和供电，按活跃配方分两炉查断电、复电、耗料、能耗和成品。样本为 13 类 55 件和 9 类 9 件，每炉 409,600 EU、各一颗星。第一颗仅取出记获得；第二颗先观察完工再取，记亲历，不记工作台合成。星辰和自动化任务各有 13 / 10 个未满足的前置，结局应隐藏。 |
| [`starsgraduate`](StarGraduateStage.java)（全量、后期专场） | [预置](StarGraduateFtb.java)只完成主线 `05850541675B2493` 的 13 个直接前置。按 `cross.materials` → `cross.ignite` → `cross.home` 查备料、见证一炉、携同一颗星在主世界往返。场景安排离开 40 格（门槛 32 格）再回原位，实拍并保存永久相册 H1，第三幕完成后接日常 `trip.walk`。这是预置后期，不是从零通关。 |

**先核对背包和备料页。** `starsgraduate` 在单人档打开背包，实点「手账 → 星灯」。看 `graduate-00-bag.png` 和 `star J bindings`：整合包里有与手账共用 J 的按键，按键相同不等于同时触发。开局通知退出后，`MATERIAL NAMES` 对照原生配方的 22 行材料；`MATERIAL INK` 查排版后的正文，`colored=0` 时使用手账的墨色。实看 01 和 01b 两张图，确认碎片 #1–5、两种特名和下界之星块的数量可读。

**分开看出料和取星。** MI 2.3.5 在出料入仓时就向 FTB 报告。`last-pulse` 两项计数均为 0；下一刻 `native-output` 应为仓内 1、背包 0、`tasks=1/1`、`taskDone=true/false`：主线完成，自动化 `5436157FDFC9633E` 前置未齐、未完成。取星前手账只记见证；取出后才记首获，计数不再增加，不记亲手合成。核对 59 项奖励均未领取。

## 时光画卷

先在普通单人档验构图和交互，集中跑一次整包。另用 `starsdream` 比较实际命名前、命名后、回放到昨天的海岸，实点小屋并核对同伴入画。测试布置地形、屋壳、时钟和同伴站位，验屋、命名和选择同伴走真实游戏规则。普通 `shore` 场还会保存一个仅第三帧点亮的三帧动画，默认每帧 100 ms；重进前后都要在实际画布看到亮和灭，不能只验预览。

- `shore`：从背包点手账、星灯、画卷。第二天放下绿宝石掉落物，实际拾取触发首获和心愿。日期、群系和天气由测试布置，画卷在同一屏刷新；本地写画只查存档校验，跨端另见 `starsworldshore`。
- `shoreold`：与 `starsupgrade` 一样传 `--from-trial` 指向成功的 `journalfirst` 场次。只加载副本，核对原灯路、纸张库存、票据和零成交，不能补出首获。
- `shoreatm`：使用上述 ATM10 整包隔离环境。先跑 `starsgraduate` 的预布前置、实机祭坛和归家，再进画卷核对出星、首获、结局与照片。

三场都拖动时间轴、回放、点击画中物件、收藏并隐藏一条回忆，重进后恢复，最后比对导出 PNG 与当帧画布的 10 倍放大图。普通场还切换八幅画境，检查重进后的选择，切换到 960×720 和 1280×720，最后删除首获并再次拾取。`game/results.txt` 中每条 `PERF` 取 100 个连续渲染帧间隔，比较同场星灯首页与画卷；注意帧率上限和前台状态。

## World 配对、一起动手、私聊与陪看（P9、P11、P14）

`bridge`、`together`、`starsworld`、`starsworldshore`、`starsfield` 会由 `run.py` 同时启动 Node。需要 Node.js 22.14+ 和同版 World 源码，默认 `../CraftAI-World/`，在别处可加 `--world '源码目录'`。

- **开发联调**：只传 `@common` 和本场必需的可选模组参数，默认检查源码。下例首行用于对照。
- **测成品**：把 `ourscraft-World-1.0.0-rc.1.zip` 解压到 `$qa` 下的空目录 `world-rc1`。`--world-package` 指向直接含 `package.json` 的内层 `ourscraft-World`，只更换被测扩展。检查脚本仍来自 World 源码的 `scripts/`。
- **`starsfield`** 还需 `$mods` 目录中的 `ironfurnaces-neoforge-1.21.1-4.3.0.jar`。**`together`** 还需 Coopanion 的 `resources/app/build/cortico/src/core/blobs.ts` 及依赖，非默认位置先设 `$env:COOPANION_APP_ROOT` 指向 `resources/app`。该场检查真实焦点；后台不满足条件时暂停，不能用模拟焦点代替。

```powershell
python -B qa/stall/run.py bridge @common
$worldPackage = "$qa/world-rc1/ourscraft-World"
$mods = "$qa/optional-mods"
python -B qa/stall/run.py bridge @common --world-package $worldPackage
python -B qa/stall/run.py together @common --world-package $worldPackage
python -B qa/stall/run.py starsworld @common --world-package $worldPackage
python -B qa/stall/run.py starsworldshore @common --world-package $worldPackage
python -B qa/stall/run.py starsfield @common --world-package $worldPackage --optional-mods $mods
```

这些场景使用真实 MineAI 同伴、独立授权的本机回环 MCP 和临时端口。脚本自己配对，使用隔离事件宿主和预设输入，不需要启动日常桌宠、填写账号或调用付费模型。`bridge` 和 `together` 先走固定首单；星灯场景从生存档开始。

- **`starsworldshore`** 的驱动是本目录的 `check-shore.mjs`，被测包须含画卷工具。冻结昼夜以逐字段比对 World 面板、`craftai_scroll` 和游戏 GUI；先用 `craftai_paint` 画旗，再两次保存并调用同名 Lua 模块，核对同一画面、选中故事和实际像素。另召同伴换绑，拒绝旧画卷写入；传送玩家进下界，核对旧配对失效，回主世界重配原同伴再读。证据见 `bridge.log`、`game/starsworld.*.json` 和 `game/screenshots/shore-world-*.png`。

- **`starsworld`** 与 `starsfield` 共用 `check-star-studio.mjs`。`starsworld` 先查只读配对拒绝 Lua。在「技能本 → 一起动手 → 称呼」填入并保存，核对 `workshop.studio.context()` 返回 `callMe`；改稿后清空称呼再保存，下次读取应省略该字段。此称呼独立于「陪伴」的小提醒。
- **同局修订**：确认「一起动手」后，同伴用自己的料烤出马铃薯。技能本保持打开，同短名 Skill 改稿后即读到新心得；点「看做法」核对新版模块调用，点「回到心得」确认正文不混代码。另查 Lua 模块 v1 → v2、成长记录和整套主题修订。原三页续七页，拒绝冲突版次，保留已接开场；一条分支未选，收起工具并断开 MCP 后仍能走完第 2–9 幕。
- **`starsfield`** 用两台异向铁炉查陌生菜单、实物和笔记。首炉后重进原档，核对原同伴、剩料、模块与 Skill 仍在，工具已关闭。重新配对、确认后复用原 Lua，不重写模块；两炉各留 1 石头，共花 2 圆石、2 煤。
- **另验模型自主性。** 上述文本和程序由检查脚本提供，能验证工具、权限和实际出料。真实模型另开授权的隔离会话，只给游戏目标、现场和可用工具，由模型选择观察、写程序和重试方法。分别记录它写的 Lua、Skill、实物与重进后的复用；不把固定回复、宿主挂载或模型连通当作自主完成。普通档的系统配对见[成品验收](../../release/README.md)。

- **`bridge`** 调用 `check-game-activities.mjs`。核对真实游戏查询、查价与首单、旅行取消后找回已答应的愿望、私聊回执、工坊建议和断连。查主动建议默认关闭、忙时保留额度、冷却和重配对失效。QQ 本人私聊、群聊与重放是**合成事件**；查进度和叫停作用于真实测试档，不代表真实 QQ 收发。
- **`together`** 调用 `check-together.mjs`。检查未配对禁用、选择页按 End 清空待选、F8 预览不发、单次与持续分享，以及 End 后拒收迟到回复。墙是布景，画面来自真实游戏渲染并经 Cortico 附件库读回。对照 `game/screenshots/together-*.png` 与 `game/together-crop-1.png` 到 `together-crop-3.png`：局部不应有按钮或准星，第 2、3 张来自同一次持续分享，实际间隔至少 30 秒，中央从金块变为钻石块。
- **陪看中断**：接着在 F8 将 6 幕改为 2 幕，保存、重开。分两次确认持续分享方块，每次第一幕后还应余 1 幕。打开背包应立即全停，关闭后连续 20 个客户端刻不恢复。另一次通过游戏的失焦回调复现，须在同一刻结束前全停。World 分别关闭两条待答消息，不能产生回复。此处只触发测试客户端的失焦回调，不切换系统窗口。
- **语音另测。** `together` 不打开麦克风，也不验收免按键识别。World 仓库的 `test/together-wire.mjs` 用合成样音验证本机 SenseVoice 识别链路，不等同于物理麦克风实测。

## 判断本次运行结果

1. **游戏场景**：命令退出码为 0，本次 `game/results.txt` 包含 `PASS trial complete`，人工复核无 `FAIL` 行。单个阶段的 `PASS` 不够，结束标记后可能还有打烊消息。对照 `game/screenshots/`、实物、统计与对应场景的断言。
2. **World 联调**：还要核对 Node 进程成功退出和输出根目录的 `bridge.log`（四场共用这个文件名）。`native` 只看终端逐项输出和退出码，没有游戏回执。
3. **失败时**：先找 `game/results.txt` 的首条 `FAIL` 和最后一条 `starting`，再查本次输出根目录的 `console.log`。没有回执时先看终端的依赖、编译错误或客户端启动日志；联调另查 `bridge.log`。游戏已进入 Trial 时可在该场 `game/` 下创建空 `quit.flag` 请求退出，提前退出不算通过。普通启动器等客户端 540 秒，超时写标记再等 120 秒；加载阶段若还没进入 Trial，就不会读该标记。
4. **留证（P15）**：每场注明实际候选、来源版本、场景、选装件、布景和观察结果。构建、单机、原样两章、全量、脚本联调、独立模型和正式宿主分别记；未跑的场次写明缺什么，不从旧候选推断新包通过。

`ourscraft-trial.jar` 依赖启动器传入的专用标记，只用于以上新建的测试环境和升级副本。**不要装进自己的实例，也不要上传整份输出目录**；其中有存档、第三方依赖和本次回环连接的本地配置。对外只附脱敏摘要和检查过的截图。
