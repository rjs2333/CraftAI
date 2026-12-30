# Lua 组合门禁与同档实机最小试验

## 合并前自动门禁

`ourscraft core` 工作流保留既有纯 Java `offline-core`，另跑 `offline-sdk`。后者在标准 Ubuntu 24.04 的 Java 21 上，以临时目录下载并严格校验 17 个编译/SDK 输入，然后跑标准 `./check all`。默认没有凭据、模型、游戏进程、世界、缓存或上传步骤；`contents: read`，checkout 不保留凭据。若 GitHub 要阻断合并，两个检查都应设为必需；仅线上的 core 绿灯仍不代表 Lua。

`check` 自动枚举 `test/sdk/*Test.java`，每类启动一个独立 Java 测试进程。一次成功退出才打印 `PASS sdk suite CombinedAdapterLuaTest`；SDK job 显式要求这一行，避免误删或改路径后其他测试照常通过。组合测试本身只建一次真实 MineAI 0.1.4 SDK 注册和 Lua catalog，再在一个 Lua VM 内顺序运行五个现存适配与旧背包回归；不在 RegistryTest 重复注册。回执是夹具数据，不是实机。

### 依赖来源和复跑

- [MineAI 0.1.4 官方发布](https://github.com/ailiujiarui/MineAI/releases/tag/v0.1.4-1.21.1)，JAR SHA-256 与公开 GitHub Release Asset 摘要和 `dependencies.sha256` 一致；构建还复查其中 Numen SDK 的独立固定 SHA 和许可证原件。
- Mojang 官方 1.21.1 版本 JSON、原版客户端编译输入及版本对应的 `libraries.minecraft.net` 条目全部固定 SHA-256；脚本不把该 JAR 作为运行时进程执行。
- [NeoForge 21.1.267 官方 Maven](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.267/)，安装器、作编译输入的每个库及两份安装器派生类路径 JAR 都按固定摘要验收。只执行发布方的安装器来生成派生 JAR，不执行 Minecraft 启动器、客户机、服务端、账户认证，也不触发 EULA 状态变更。保留现有锁和许可证检查，不上传这些文件。
- 手动复跑时从新空目录执行 `python3 -B ci/prepare-sdk-inputs.py "$CRAFTAI_INPUTS"`，再执行 `CRAFTAI_INPUTS="$CRAFTAI_INPUTS" ./check all`。失败阶段仅输出固定分类；若下载、安装器或派生文件不符，测试必须失败，不弱化锁。

## 预留一个压力室 + Powah 同档兼容性验收（仅设计）

**只测一个问题：两个已独立通过的适配，在同一份世界和同一个 MineAI 身上能否交错读原生结果、跨一次配方重载而不串线。** 不是验证压力室开工、全 ATM10、桌宠接入或自动通关。

- 使用一份全新隔离单人平坦夹具。沿既有实际单项证据所用 NeoForge 21.1.267、MineAI 0.1.4、Powah 6.2.10 + Cloth Config/GuideME、PneumaticCraft 8.2.24 与本次整合产物。只启动一次；普通模型可关。授权共同 MA 的世界身份和一个明确可见的 Powah 充能球，永不写正式档。正式 ATM10 8.7/.268 不由这个夹具证明。
- **交叉读一**：基线从实际 MineAI ToolDispatcher 顺序读取压力室固定配方 `pneumaticcraft:pressure_chamber/compressed_iron_ingot`→球（放入有效原料、可复现的部分能量）→同配方。每次都用同一逻辑服下原生 RecipeManager 或原生球状态独立核对，记录同一个世界/MA、短窗口内 tick、压力输入输出选择项、实际阈值/已存 FE/差值及真实槽位。压力配方基线在下游官方 8.2.24 是 2 bar、1→1；球示例曾测 10,000,000 FE 缩放阈值与 2,500,000 FE 已存，只把其作为复刻夹具对照，不能抄作本轮结果。
- **交叉读二**：只以夹具数据包覆盖同一压力配方 ID，例如 3.25 bar、2→3。确认同 save 的 reload 完成、同 ID 的 RecipeHolder 换新。依次读：更新后的压力配方→未经批准或已替换的球（应不披露 FE/槽位）→获批球（重新原生匹配后读取，不能读旧 holder；暂未匹配则正确报未知）→故意缺失的压力 ID（明确拒答）。对比所有读取前后不改库存或策略；任何由夹具造成的状态设置单列。
- **验收凭据**：允许列表形式记录两个适配调用和对应游戏 API 原始状态的相等/拒答结果、同档/同 MA/一次 reload 的匹配布尔值、正常保存关闭，独立核对组合成绩。不要上传世界、坐标、被拒目标内容、账户或原始日志。输出格物品仅为库存，不能反推自动输电或生产；如需证明真实周期则另加观察，不抬高本轮门槛。
