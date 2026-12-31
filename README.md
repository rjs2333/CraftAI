# Ours Craft（原 CraftAI）

在 Minecraft 单人档里打开手账，查一张配方、和同伴约好点一盏灯，或者把第一间小店交给她照看。**先玩手账和星灯，不需要桌宠、模型或外接大脑。**

这里是 **游戏模组 `1.0.0-rc.1` 的候选源码**。模组列表里显示为 `ourscraft`，模组 ID 沿用 `longlong_worksite_observer`。桌宠扩展是另一个项目 Ours Craft World，单独安装。

[第一次安装](docs/first-install.zh-CN.md) · [星灯手账](docs/starlight.zh-CN.md) · [我们的时光画卷](docs/time-shore.zh-CN.md) · [学一台机器](docs/starlab.zh-CN.md) · [22 个玩法场景](docs/roadmap.zh-CN.md#22-个场景从眼前这件事开始) · [七个共玩主题](docs/roadmap.zh-CN.md#原来的七个共玩主题)

## 进游戏，试试第一张配方

1. 用独立实例，选 **Minecraft 1.21.1、NeoForge 21.1.268、Java 21**。先用新档；旧档请先看下面的升级步骤。
2. 在实例的 `mods/` 里放两份 JAR，不解压：
   - [MineAI 0.1.4 的 NeoForge 版](https://github.com/ailiujiarui/MineAI/releases/tag/v0.1.4-1.21.1)：`mineai-0.1.4-neoforge-1.21.1.jar`，内含同版 `numen_api`。
   - 本页下方构建的 `worksite-observer-1.0.0-rc.1-neoforge-1.21.1.jar`，或配套候选包的 `ourscraft-1.0.0-rc.1-mc1.21.1.jar`。**两者选一，旧 CraftAI 也要移出 `mods/`。**
3. 以档主进入未向局域网开放的单人生存档。按 **J**，或按 **E → 手账**。按钮在合成格下方；窗口较小时先收起配方书。键位冲突可在「控制 → 按键绑定」搜索 `ourscraft`。
4. 点 **材料和配方 → 看配方图**，选工作台，点「查配方图」。再试试「更多 → 背包里还差多少」，选铁锭、填 32。它只数你主背包和快捷栏里的铁锭，不动箱子里的货。

想拿着手账走？一本书加一根羽毛就能合成。拿着它对空右击回到手账，对准目标右击看眼前能做什么。点 **？** 有随身速查；选装 Patchouli 后，还能读[《我们的世界》](docs/world-guide.zh-CN.md)。

## 今晚做什么

星灯有 8 组、共 128 个预设，手账会按当前进度筛选。第一次玩，可以从这三件事里挑一件：

- **给家门口留盏灯。** 在工作台旁打开 [星灯](docs/starlight.zh-CN.md) → 挑主题 → 一路走来 → 在门口等你。先点「一起去」，再亲手合成普通火把、插在地上，回「脚印」看记录。
- **开一家小店。** 先[亲手卖出第一单](docs/shop.zh-CN.md)，再试[离店守摊和灯路](docs/base.zh-CN.md)。托管会使用真实库存。先核对货箱、钱箱、预留和交易上限；合账或断开桌宠不会停业。
- **找出机器为什么没动。** 从[机器体检](docs/checkup.zh-CN.md)看输入、供能和产出，再决定是否[试做一批](docs/starlab.zh-CN.md)。试机会消耗材料。[进度教练](docs/coach.zh-CN.md)和机器适配取决于实际安装的模组及版本，先在「齿轮 → 兼容」核对。

喜欢用命令？`/ourscraft desk` 打开手账，`/ourscraft play` 打开共玩主题。旧的 `/craftai` 命令仍可用：`/craftai recipe minecraft:crafting_table` 查配方，`/craftai bag minecraft:iron_ingot 32` 算缺口。更多例子见[第一次进游戏](docs/in-game-first-use.zh-CN.md)。

## 可选：让桌宠一起玩

使用支持 Cortico World API 6 的 Coopanion。把同版 `ourscraft-World-1.0.0-rc.1.zip` 解压到单独目录，在宿主里选择直接含 `package.json` 的文件夹安装，**不要放进游戏的 `mods/`**。按[安装与配对](docs/first-install.zh-CN.md#加入桌宠可选)启用 MineAI 外接大脑，在手账和 World 选中同一位同伴，先测只读连接。游戏设置、连接配置和录音请留在本机。

- **F8** 打开私聊。按住 **F9** 说话，松开后交给本机 World 转写，核对草稿再发送。
- [陪看和免按键语音](docs/game-chat.zh-CN.md)另行确认。陪看可分享所选游戏区域，免按键模式会自动提交识别出的语句。按 **End** 停止这两项分享；**Home** 只让本局的小提醒安静。发消息或图片可能消耗宿主所配模型的额度。
- 跟随、交货和「一起动手」分别授权。「一起动手」允许操作机台和消耗材料，收回时去 **星灯 → 技能本 → 一起动手 → 收起工具**，或退出世界。End 不会撤销操作许可。详见[连接与权限](docs/permissions.zh-CN.md)。

## 设置、升级和退回

在[设置中心](docs/settings.zh-CN.md)看「本档生效」。只想影响当前世界，选「基础 → 仅本档」。基础版用于查配方和库存；默认陪玩版提供更多功能，仍需按项授权。

1. **先收工。** 在原档「齿轮 → 权限 → 营业」先选「一起打烊」，再按需撤销托管许可。在「连接 → 游戏同伴」撤回不用的跟随和交货。存档副本也会带着已保存的许可。
2. **退出游戏，备份整个实例，再用副本升级。** 保留加载器、模组、配置、完整存档（含 `data/`、`serverconfig/`）。若单独迁移，别漏掉实例里的 `ourscraft-blueprints/`、`ourscraft-souvenirs/` 和 `config/numen/lua/`。使用 World 的另存原包和配置。
3. **先核对，再开工。** 在副本确认设置、账本、同伴和营业状态。要退回，关游戏、另存新进度，用原实例打开升级前备份；World 也切回对应版本与配置。不要用旧 JAR 直接打开升级后的唯一存档。

## 从源码构建

准备 **JDK 21** 和 **Python 3.11+**。以下 PowerShell 命令在仓库根目录运行，每步成功后再继续：

```powershell
python -X utf8 check core
```

这一步只编译并运行纯 Java 测试，不生成模组。完整构建需要 [17 项锁定依赖](dependencies.sha256)。已有输入时把 `CRAFTAI_INPUTS` 指向含 `game/` 和 `mc/` 的目录，直接运行最后一行。首次准备需要联网、curl 和足够的临时空间；脚本会下载依赖并在新目录运行 NeoForge 安装器，不要指向日常游戏实例。

```powershell
$env:CRAFTAI_INPUTS = (New-Item -ItemType Directory -Path (Join-Path $env:TEMP ([guid]::NewGuid().ToString()))).FullName
python -X utf8 -B ci/prepare-sdk-inputs.py $env:CRAFTAI_INPUTS
python -X utf8 check all
```

以本次 `PASS full offline build` 给出的 `build/` 路径为准。完整构建检查依赖、编译、打包并运行纯 Java 与 SDK 测试；[原版运行库测试](test/real-mc/README.md)、可选模组测试和 [Windows 隔离游戏场景](qa/stall/README.md) 分开运行。不要把测试模组装进玩家实例。

[双仓打包](release/README.md)需要干净的游戏仓和 World 仓；它只生成候选文件，不执行发布或新装验收。发布前请在 `versions.json` 核对游戏模组和桌宠扩展的版本均为 `1.0.0-rc.1`。

### 改了手账里的操作？

先从[玩法手册](docs/roadmap.zh-CN.md)选一个受影响的场景，对照[手账操作](src/longlong/worksite/JournalAction.java)和[隔离场景](qa/stall/README.md)。入口、消耗、许可或失败结果变化时，同一 PR 改场景和对应指南；首次操作还要核对[游戏内引导](docs/in-game-first-use.zh-CN.md)。审查时写明用哪个档、操作前后看见了什么，区分源码测试与实际游玩。出包时再对照同批版本，未实现的玩法留在[设想](docs/future-play.zh-CN.md)里。

## 来源与许可

原创附属源码声明 **All Rights Reserved**。第三方代码和素材各有许可，见 [NOTICE](NOTICE.md) 和 [MineAI 许可文件](licenses/mineai/)。玩家 JAR 不捆绑 Minecraft、MineAI、可选模组或测试代码。[MCP Test 的改编代码](qa/stall/mcptest/SOURCE.md)仅用于隔离测试，其 MIT 许可不适用于整个仓库。
