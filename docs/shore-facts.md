# 我们的时光画卷 · 事实覆盖表

入口：[ShoreFacts.read](../src/longlong/worksite/ShoreFacts.java) 每次从当前存档原件重建，返回 `ShoreData.Memory`，画稿为 `null`。[Shore](../src/longlong/worksite/Shore.java) 再按本档、主人、同伴（或单独的 solo 页）处理隐藏、画稿、收藏与排序。下表 Java 文件都在 [src/longlong/worksite/](../src/longlong/worksite/)。

**时间**：有原始游戏日就沿用。没有日期用 `day=0` 表示“原档无日期”，不是第 0 天、相遇前或读档当天。相册记收录日；工坊实绩记同一配方最近一次受验的日期。未定日的成就和汇总不能用来推算首获日。

| 画面种类 | 真实来源 | 只证明什么 |
| --- | --- | --- |
| meet | DesktopConnectionPreferences.Selection、StarBook.firstPairing | 本档主人在此维度登记的搭档。日期是开始记录后第一次新选中这位搭档的游戏日，旧配对无日期；不代表角色首次生成或当前在线。 |
| village | StarEvents.visit → first:village | 每 10 刻检查玩家脚下或下一格是否在 #minecraft:village 结构片内。首次采样只建基线，之后从外入内记一次。按旅行隐私过滤。 |
| log | StarEvents.pickedUp / sample → first:log | #minecraft:logs 实体拾取后实际减少，或主背包该标签总数增加；不推断砍树或合成。沿用库存授权和工坊隐私。 |
| emerald | StarEvents.sample → StarBook.firsts | 背包增加过绿宝石。不等于开张。重进时的旧背包只作采样基线。 |
| shop | ShopBook、BaseBook、AlbumSources | 手动摊位的样品、对应销量与熟客来访，已登记的守店柜台，补货、备货和扩建凭据。已关店的旧柜台仍可留有记录。 |
| sale | ShopBook.opening、BaseBook 的 trade、店铺成交幕 | 首单与托管回执是两种凭据。老账只有销量时只写成交过，不猜首单、价格或日期。 |
| lights | BaseBook.memories、CommissionBook.notes、StoryBook.DONE | 做火把、插灯、验路、交委托、三幕完结分别核对。旧档保留的道路回执也读；完结页如有日期，取对应验路单。 |
| nether / end / dragon | StarEvents.travel、fight；StarProgress.done | 跨维度、击杀分别记录。旧档可用已完成的对应原版进度补无日期记录；当前站在哪儿不算首访。 |
| steel | StarEvents.sample / made | `steel` 拿到；`steel_made` 合成或见证产出。 |
| machine | StarEvents、StarLab、FactoryChallengeBook | 灌注机入包、合成、放置各自分开；首批出料、当前配方有效的累计批次与换向复做；首次挑战过关、冲刺和能耗最佳。 |
| line | StarLine → StarEvents.first、factory.line / factory.catch | 两道工序连续交付两批才有流水线首绩。堵料本身不算交货。 |
| relay | BuildRelayBook、StarCrafts | 保留的完工作品、轮数和照图搭建量。作品号会前移，不以架上位置认作品。 |
| travel | JourneyBook、AlbumSources、StarVoyages | 当前维度最近一篇已返程游记、已确认地标手记的存在、寻宝与旅程落幕。手记只证明写过，不转述正文、信件或坐标。 |
| dream / home / garden | StarDreams、WishBook、StarTown、StarCrafts | 梦的提出、验屋取名、花园选址分开。愿望清单区分提议、约定和实现。种花、栽树等落幕可独立留下花园。 |
| star | StarEvents.sample → StarBook.firsts | 五角主星只绑定 `first:star`，即实际入包。`star_altar` 见证出料、`star_craft` 亲手合成和星辰剧情落幕分别作为故事保存。 |
| perfect | StarTrail.event → StarBook.history | 只认 `cross.home` 落幕：离开起点至少 32 格、带星归来、另收一页相册，若选了结尾还要完成结尾。拿到星或队伍任务完成不能替代。 |
| photo | AlbumBook、AlbumSources、JournalMemory | 当前维度已确认且未过期的页，非地点页还须匹配当前原件版本。现场照、地名页和回执插页分开描述；不传照片像素或题名。 |
| skill | SkillNotebookData、SkillCardEvidence、StarBook.skills | 示范、导入、实做、换向和复验按证据区分。只读当前同伴写下的技能标题；文字笔记不能抵作机器出料。 |
| story | StarBook.history、StarSerial、StarProgress、GrowthQuests | 其他落幕、工作台、铁与钻石原版进度；只记当前队伍可见、目标匹配且已完成的 ATM 任务，和个人实绩分开。 |

## 七主题与“一路走来”

[StarTrail](../src/longlong/worksite/StarTrail.java) 的八组预设各 16 幕，按 `Finish.number` 保留每次落幕，附原结尾。依据历史而非当前可抽的牌；未接、进行中、搁置和拒绝的邀约都不当成落幕。新作只读当前同伴署名且已完结的稿件。

| 组别 | 通常落在 | 另外单列 |
| --- | --- | --- |
| 合伙开店 | shop | 成交 sale、点灯委托 lights |
| 愿望清单 | dream | 花盆、野花、栽树 garden |
| 建筑接龙 | relay | 花园 garden |
| 长期技能学习 | skill | 实际产出另从工坊读 machine |
| 记忆寻宝 | travel | 栽树 garden |
| 异世界旅行社 | travel | 下界往返 nether |
| 工厂攻防战 | machine | 连续交货 line |
| 一路走来 | story | 灯、出游、机器、钢、龙、星与完美通关各用相应地标 |

## 隐藏、删除与换档

- `StarEvents.local` 要求单人私有逻辑服主人、学习记录开启。核对传入的书就是当前主人本档原件；有同伴时再核对登记 UUID 和维度。个人工坊出料等原账归主人，不把旧账归功于新同伴。队伍任务的引用按队伍隔离。
- 与同伴工具共用的事实只用 `JournalMemory.rules().mentioned()`，不借临时展开绕过隐藏。坏偏好按私密处理。安静记录不分享星灯首获、历史、梦与进度；其他原账各依原有开关。相册的自动候选设置不等于删除。
- 删除首获后，`retired` 同时阻止再次拾取和旧进度回填；删除幕次、技能或实绩后不从画稿或其他缓存重建。独立原件仍按自己的权限显示。藏起、搁置、拒绝或忘记梦均不显梦与家；另存的地点页按相册规则独立保留。
- 原页号可能复用的记录使用原件版本区分。相册页以维度和不复用的页号区分。手记删除、游记替换、愿望变更、成绩刷新后，旧引用不再命中。读取本身不清理相册、不写入第二份事实表。

## 老相册 · 存档与镜头

首获抓拍在 StarEvents.first 接受新的 village、log、steel、infuser、machine、star 时派发曝光请求。根据已有安静记录、话题自动收录、可见地点和手记授权过滤，回写前再次核对逻辑服、玩家、维度、分页身份和可见原件。无有效机位、移动过远、区块未就绪或离开现场则放弃，绝不在重进时重拍。MemoryCamera 在常规帧前用独立 Camera 取景，不切换主镜头、不写截图目录。

StarBook 格式仍为 1；新增可选 negatives 复合标签，以 first:id 引用最多六个现场（维度、位置、时刻及可选 960×540 PNG），以及 autoPhotography 字段（缺省关闭）。旧档无底片直接读手记。删除原件经 Shore.forget 清理对应底片；换搭档不重置个人首获。Studio 仍传 scene v1，memories 新增可选 note，仅当前同伴可见，原有 story 和 art 不变。TimeAlbum.Book 仅在单人游戏内使用。回退前关闭实例，恢复升级前的存档副本和成对 Journey 包，避免旧版写回丢失新字段。

## 双人镜头

相册格式仍为 1。独立拍摄使用 duo: 或 snap: 加随机页号。Shore.Page.prints 仅保存本搭档的照片页日期，底片在 negatives；scene v1 沿用 photo 类型，按地点隐私和当前搭档过滤。旧档新增字段默认为空，首次抓拍仍在 first:id 下面。切回 Album370 请先关闭客户端，恢复配套旧包和升级前的备份，旧包不认识新的分页字段。

PhotoSession 的同意票和请求状态只在本次进档中有效。合影需要本机玩家点击；搭档工具不提供批准方法。授权关闭、变更身份、离场、取消都会在保存前重新检查。只在成功时一起写入新页与底片。MemoryCamera 对 14 个候选只做几何检查，按最终 16:9 范围同时核对两人，优先避开墙和旁人。预热、预览和快门复用同一胜出机位；抓拍跟随共同移动。若同伴不在附近，自动首获仍可单人拍照。

## Journey 版本与复验

沿用 scene v1 与原 firsts / retired，无需迁移。新 kind 为 village、log，旧端不能识别新图形，推荐成对更新。回退时关闭实例，换回成对的 shore4 包与更新前的存档备份。不会把 QA 存档、演示手记或合成素材装进模组。

七境底片由四张原创生成画稿选出（见交付包「构图」）。用 qa/stall/art/PackWorlds.java 导入为 worlds.rgb565；运行时 ShoreWorlds 只负责景物与光效。ShoreArt 根据当日可见记录叠加地标并分配点击区域。营地的原木由 BayScene 单独显隐。打包由 check 逐项检查底片尺寸。

qa/stall 的 shore 使用生成结构的新生存档、真实村庄与白桦原木，按日回放并核对隐藏、退档、删除与恢复。starsworldshore 对比两个同伴的手记、工具与面板。shoreatm 在已有隔离祭坛场景中加入钢锭与灌注机掉落，核对首获不提前点亮主星。shoreold 核对旧档副本。
