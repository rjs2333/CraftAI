# ATM10 8.7：Forbidden & Arcanus 原始天工炉现场读取

首星路线上的 MI Auto Forge 需要原版 Hephaestus Forge Tier 5。本读口只认原装 Forbidden Arcanus 天工炉，Tier 1 至 5 均使用同一接口。不替代 MI 符文星坛、MI Auto Forge 或 EvilCraft 血槽读口；这里的 Blood 是天工炉记账的精华，不是桶或血灌注器的液体数量。

    local f = workshop.forbidden_forge.inspect(12, 64, -8,
        {ritual_id = "forbidden_arcanus:upgrade_tier_5"})
    return {status=f.status, tier=f.tier, state=f.structure, stock=f.stored,
        capacity=f.tier_capacity, now=f.current, plan=f.requested, tick=f.tick}

- **现场**：block、tier 是实际看到的原装炉；structure 是原生 ACTIVATED 标记，不是自行重建结构图。stored 是本刻四类精华（Aureal、Souls、Blood、Experience）；tier_capacity 是该原生等级的额定四项容量。0 是确实读到 0，-1 是未知，不猜玩家个人经验。
- **当前仪式**：native manager 的 active 为 running；无 active 且已激活时，只有原生管理器报告候选才有 candidate；否则 idle。running 的 elapsed_ticks 来自原生运行计数。缺 ID / 读口不可辨则保留已证实的 running，细节为 unknown 或 -1，不用玩家请求的仪式替代。回执不输出仪式发起者 UUID、原始 NBT、材料容器或私人库存。
- **声明**：requested 是可选精确 ID 查得的本世界有效原生仪式注册项，与 current 分开。两处的 base_essences、tier/tier_rule、duration_ticks 均为原生声明；not_found 不等于库存为零。基线精华量不等于计算活跃增强器后的实际消耗，不推测点火、成品或完整条件。要求值例：原装 upgrade_tier_5 对 **Tier 4 精确匹配**，原装基础 Aureal 5000 / Souls 500 / Blood 20000 / Experience 0；结果才是 Tier 5，别把两者倒置。
- 仅同一逻辑服、非回放、已授权可见近旁原装炉可读。未安装、非固定支持版本、遮挡或撤权不返回数据；不注册任何制作、清料、起仪式或调整等级动作。

## .268 单档验收与复测

用 MC 1.21.1、NeoForge 21.1.268、MineAI 0.1.4、Forbidden Arcanus 2.6.2（ATM10 8.7 清单 309858/9308904）与 Valhelsia Core 1.1.6（416935/9616554）。在远离其他夹具的已加载区域布置一个原版炉基座，按模组 Ponder 的原装 9×9 暗石式样（模组 JAR 的 hephaestus_forge Ponder NBT；可直接引用它，不手写 ACTIVATED）。借用现成同档原生 SDK 驱动，不需要刷第二个世界。

1. **本体和空值控制**：先在备选炉位孤立放原装 Tier 1 块，工坊授权该精确 ID。读到 tier=1、not_activated，四项实际空为 0。通过同一调用附带 upgrade_tier_5，只看 requested 里精确 Tier 4、四项基线和原生 duration；当前仍 idle。
2. **已激活的 Tier 5**：另一个同档位置用真实基座和原装 Tier 5，调用原装结构确认或标准交互，不直接置 ACTIVATED。给四类不同非零观测值，例如 125／4／1500／45：正常游戏喂料，或者由验收夹具明确调用原装 setEssences 后同刻原生对账（夹具播种不是玩家进料证据）。只读结果必须区分储量和额定容量、不把 Tier 5 说成升级前 Tier 4。
3. **候选→运行**：在同一 Tier 5 炉使用原装 ferrognetic_mixture 作为短仪式。按实际注册表摆齐石台物与中心磁石，精华至少达到该原生声明。先用 World/SDK 实读 candidate，之后由宿主用原装启仪工具/原生管理器正常 startRitual，读真实 running 和原生 counter，并同时传 upgrade_tier_5 验证计划与正在运行的 ID 始终独立。fixture 若直接调用原装方法，只能记作 native 入口，不等价于玩家实点。缺真实 active 回执不判过。
4. **撤权反控**：不改任何原生容量和仪式，只撤 Tier 5 精确 station 授权。现场与计划一起变 unavailable，未知不报 0、无原先缓存 ID；最后正常保存退出与锁回读由现有同档宿主验收。

固定模组二进制 sha256 b6a37ddc…；锁定 SDK 的真实 MineAI Lua VM 回归已通过。一次 .268 单人档实测通过上述四项：Tier 1 空值、Tier 5 候选及原生运行计数、独立请求声明和撤权。关闭后独立读取同一存档的区域文件，确认原装 Tier 5 炉确实产出 1 份 ferrognetic_mixture，剩余精华为 25／2／250／45。实测试验由夹具调用原装启仪入口，不是 Lua 自动激活炉，也不是完整 ATM10 通关或 FTB 任务完成。

参考：[Forbidden Arcanus 2.6.2 分发](https://www.curseforge.com/minecraft/mc-mods/forbidden-arcanus/files/9308904)、[模组维护者的炉说明](https://github.com/ValhelsiaTeam/Valhelsia-Wiki/blob/main/external-mods/forbidden-and-arcanus/wiki/1.21.x/blocks/hephaestus-forge/README.md)、[原生仪式数据说明](https://github.com/ValhelsiaTeam/Valhelsia-Wiki/blob/main/external-mods/forbidden-and-arcanus/wiki/datapack-guide/hephaestus-forge-rituals.md)。ATM10 8.7 官方清单与包内 Forbidden 任务、Auto Forge 脚本均作过读回。当前查询不许诺对 ritual 数据进行热重载。
