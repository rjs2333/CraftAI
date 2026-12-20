# 只读布线预演：最小原生游戏见证

**交付是已编译的实机验收见证，不是已跑游戏报告。** 只验 `workshop.layout.preview` 在真实世界能出图、拒绝且不会改现场，不开模型、不跑出货。产品基线 `1d3f775fa13a3b4848bd850aed30be00c00c3e48`，产品 JAR SHA-256 `385d489bd0a5ac8cd9d8158136b4a93a12e49c6d4dde8483d7e78f24fd35b9c8`。原生见证 JAR SHA-256 `31b3dde0e5b7eccc49cc8e1dee8a5870e0d485d8426ba93985a3daf8ad60d5a8`。

沿用 GitHub run 50637129651 已实跑的共同客户端主骨架，来源 `151747d20d0744cd9277f2caa0a50fc77006a655` 的 `qa/wave1-magic-shared` 八个逐文件锁定源码；保留同一真实客户端、单一 integrated Server、实际 MA UUID、原生 ToolDispatcher started/called/ended/finished/settled、同档显式保存及独立读盘。区域校验参考 Mek 50641569810，不将对方的放置/回读当成本轮证据。

## 一档验收

1. **真 Powah 空工位部分组装。** 在一次性创造超平坦世界同一已在线区块架台，放真正充能球，不接电池、棒或任何功率。真实 Lua 应并列明线 5×2/2 根/露 2 根、地沟 5×2/6 根/露 0 根，均是 `blueprint_only`，有图。支撑、地沟罩顶和双格高维护道是真的，线只是蓝图。
2. **真 Ars 两个方案。** 同一区块另一个获准锚点放真实空祭座两座，原生 RecipeManager 必须仍能读当前四座/零 Source 的 `ars_nouveau:magebloom_crop` 才出图。3×3 借道、5×3 封闭并列，走道核查面积分别 20/15 格，不假称已经装好或施过法。
3. **已知障碍。** 见证在调用间隔内放置一块真实黑曜石横在明线路径，不动地沟；下一次真实 Lua 返回 `cannot_place / cable_slot_occupied_or_wrong_tier`，明线图为空，地沟仍为可预演。每次调用都在布置/刻意造障之后做前后独立比较；不会把这次有意准备当成查询改了世界。
4. **实际撤权。** 原子关掉测试档观察配置，保持同一伙伴世界；再查 Ars 只回不可用、无图，场地不变。查询前后独立比较 100 个实际方块状态及块实体引用；真实充能球必须始终零能量/空七槽，祭座亦保持空。主骨架另比同一伙伴主背包。显式保存、客户端退出后，另一个进程复读 **100 格** Anvil 区块、三原生块实体位置及类型、唯一同档伙伴、已撤权和锁释放；没有公开原始位置、回执或存档。

夹具对自有试台直接布置支持块与已锁定的注册方块，不冒充玩家菜单或原装物品按键。这里只验证**还未铺线的两套几何图**；不证明实际 FE 传输、Rod 绑定的游戏正例、Ars 出货、工作线吞吐、完整 ATM10 或复杂地形。如连通证据需要，交给已经独立进行的 Powah 实产线，不在此套测试混做。

## 已做与后续入口

本候选只有 `qa/layout-preview-live/` 测试源码，没有新 GitHub workflow。不下载、不开游戏的编译入口：

```sh
python3 -B qa/layout-preview-live/materialize.py \
  --shared /path/to/pinned/qa/wave1-magic-shared \
  --inputs /path/to/tightly-locked-sdk-inputs \
  --product /path/to/worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar \
  --output /fresh/private/stage
python3 -B qa/layout-preview-live/test-lua.py \
  /path/to/tightly-locked-sdk-inputs /fresh/private/stage \
  /path/to/worksite-observer-0.2.1-flint-trial-neoforge-1.21.1.jar
```

材料脚本仅生成产品基线所需测试层。若之后获准跑一次，则由合适的既有 GitHub thin 客户端环境或等价授权本地 profile 配齐 Java21/25、Xvfb 和精确 6 个 [官方运行附件](official-mods.tsv)；`--runtime-mods` 只检查并物化九件 mod，不启动。新的 JVM 使用验证过的官方 .267 本地单机适配器，不伪造 GitHub 环境、登录凭据或漏装校验。传三个锁定变量（`CRAFTAI_SHARED_WITNESS=layout-preview-shared-explicit`、`CRAFTAI_SHARED_PRODUCT_SHA`、`CRAFTAI_SHARED_WITNESS_SHA`）后，仅当运营方确实获准，才调用生成的 `run-private.sh GAME RUN -- VERIFIED_ADAPTER`，其负责单进程锁、临时目录与九件 JAR 校验，且禁止带已有世界/服务器清单。退出无新正式档，只有小范围固定验收摘要。借用的 JVM 参数名由生成器提供，不迁移任何个人配置。

已运行过真正的 **MineAI Lua VM 4 个成功回执及 4 个错误回执对照**、合成 Anvil 层 2 正/10 负、锁固定编译和两次逐字节复核；**本次未运行真正客户端**。当前选择的云机无现成 Java25 / Xvfb 薄客户端启动组合，不用假启动或重复触发 GitHub 来填证据。
