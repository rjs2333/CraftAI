# CraftAI 只读工位候选：NeoForge 21.1.268

**这是独立的 .268 离线构建候选，不是扩宽 .267 包的兼容范围，也没有在整合包中装机验收。** 游戏逻辑、工位读取、权限、Lua、旧接口和可选模组处理保持不变。只替换准确的编译依赖、加载器元数据与产物标签；版本为 `0.2.1-flint-trial-nf268`，模组 ID 仍为 `longlong_worksite_observer`。不能与 .267 试装版共存，也不要换进正式存档。

## 核对过的上游

- [官方 ATM10 8.7（CurseForge 文件 10130060）](https://www.curseforge.com/minecraft/modpacks/all-the-mods-10/files/10130060) 的已下载原始 manifest：Minecraft 1.21.1、唯一主加载器 `neoforge-21.1.268`、498 项模组（manifest SHA-256 `038d7044ca8250f4339880dd77b6e69ca51f9e019da4e2d633e7aecee8c762b0`）。它所锁的 [Powah 6.2.10](https://www.curseforge.com/minecraft/mc-mods/powah-rearchitected/files/8011715)、[Ars Nouveau 5.14.0](https://www.curseforge.com/minecraft/mc-mods/ars-nouveau/files/9924713)、[AE2 19.2.20](https://www.curseforge.com/minecraft/mc-mods/applied-energistics-2/files/9676922)、[Mekanism 10.7.19.85](https://www.curseforge.com/minecraft/mc-mods/mekanism/files/7904058)，与 .267 分项实测使用的文件一致。加载器相同和模组文件相同，不等于整合包改配方或其它模组交互已验证。
- [NeoForge 官方 Maven .268](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.268/) 安装器和 universal 均按官方 SHA-256 核实。比对 .267：两版客户端和服务器的二进制补丁相同；客户端六个安装处理器和 Minecraft 版本、NeoForm 1.21.1-20240808.144430 不变；.268 universal 的 Java 类差异只有模组列表界面 `ModListWidget` 和其 `ModEntry`，与 [官方变更记录](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.268/neoforge-21.1.268-changelog.txt) 一致；其它差异为构建身份、签名/资源等非业务类条目。
- 由 .268 官方安装器实际提取客户端补丁，按安装器公开参数用其原版处理器从锁定的 SRG 客户端重建两次，所得 `neoforge-21.1.268-client.jar` SHA-256 均为 `374997701b28d3c9374d5dd5fa8bdd96e4143a6786ccba660246b4451a0be23d`，逐字节也和 .267 一致；**不同的 .268 universal** 单独固定，不能以 .267 文件改名代替。MineAI 0.1.4 自身发布元数据声明 NeoForge `[21.1.243,)`、Minecraft `[1.21.1, 1.21.2)`，没有在元数据上排斥 .268。
- [此前的 ATM10 8.7 单人启动记录](https://github.com/rjs2333/CraftAI-Test-Lab/actions/runs/50594873034) 通过同档保存退出，但没有测试本候选 JAR。Powah/Ars、AE2 和 Mek 六面分别通过的 .267 工位测试仍是各自证据，不转写成 .268 绿色；两个 Mek 预检也依然只有离线证据。

## 离线构建及门槛

需要 Java 21，运行 `python3 -B ci/prepare-sdk-inputs.py /新建空目录` 以官方安装器准备仅用于编译的锁定依赖；或使用按相同摘要锁定的已有依赖。设置 `CRAFTAI_INPUTS` 指向该目录并执行 `./check all`。不会启动 Minecraft。生成文件 `worksite-observer-0.2.1-flint-trial-nf268-neoforge-1.21.1.jar`。候选的 NeoForge 要求精确为 `[21.1.268]`，包括可选模组仍不列为强制依赖。

没有启动新的整合包、试验客户端或正式存档。下一步如要验证游戏，只需一个独立的 .268 薄档，先看缺可选模组是否启动，再在单一创造档验证目标 Lua；不要为了兼容性直接替换日常存档。通用试装方法看 [旧 .267 隔离包的配置及回滚](read-only-workshop-trial.zh-CN.md)，其中 .267 版本/路径不能拿来替换本候选。

本轮锁定 SDK 全跑通过（22 个 SDK 套件；含缺 AE2／Mekanism／Powah／Ars 时的目录注册和既有 Lua）。新旧两个产品 JAR 的 **153 个 Java 类逐字节相同**，只差附带的模组版本与加载器元数据。.267 锁定目录被拒；把 .267 universal 改名成 .268 也被摘要门拒绝。用官方 FML 4.0.45 自身的 Maven 版本解析器，.268 候选只接受 .268，.267 候选确实拒绝 .268，MineAI 声明范围接受 .268。未把这些离线结果当成原生加载或同档实机通过。
