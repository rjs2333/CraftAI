# Mekanism 通用机器面：先看清楚，再考虑改

`workshop.mekanism_machine.sides(x, y, z)` 读取一台在距离内、可见、已登记的站点；同一入口可读富集室、电解分离器及新增机型，只要真正实现 Mekanism 的公共 `ISideConfiguration`。不依据机器名、方块材质或某个菜单是否能打开猜测。读取位置须在当前单人同伴授权及同一维度，记录的方块 ID 必须与现场一致；同时使用 Mekanism 自己的 UUID 权限对真实主人和 MineAI 本体分别核权，不复用管理员的例外。未授权不返回方块名或六面。

每面有相对名（front/back/left/right/top/bottom）和世界方向（如 north/west/down）。先看实际朝向再找接线位置：例如面朝南时左面是西，不可把键盘上的左理解为世界西。纵向朝向仍用 Mekanism 原生规则，不用自己写近似旋转。

```lua
local r = workshop.mekanism_machine.sides(12, 64, -8)
if r.status ~= 'observed' and r.status ~= 'partial' then return r.status end
for _, f in ipairs(r.faces) do
  if f.direction == 'west' then
    for _, ch in ipairs(f.channels) do
      if ch.resource == 'item' then return f.relative, ch.mode, ch.native_side, ch.input, ch.output end
    end
  end
end
```

- item 是物品，energy 是电等能量，fluid 是流体，chemical 是化学品，heat 是热能。`mode` 是此刻的原生设置，`supported_modes` 是该机此通道能理解的模式，不是接口可以写入的权限，也不是 GUI 循环顺序。一个机器可能有 `input_1`、`output_2` 或 `energy` 这样的专用槽类型，不按标签文字猜进出。
- `native_side=enabled` 且 mode=none 表示机器允许配置，但此时没设端口；`disabled_by_machine` 是原生禁面，不可马上改。`not_configurable` 是这台机器没有该通道的侧面配置，不能推断不存在底层能力；例如有流体能力的普通罐也不一定有六面选项。`unknown` 明确不猜，对有原生模式但读不到槽接口的行也不给布线建议。
- `allowed/blocked` 对应该面该资源的原生配置及槽方向权限，不代表现场相邻线缆兼容、存在库存、能插入某个具体物品、自动输出已开或已产生/传送任何资源。原生槽是否有料不会改变结构方向，接口不读槽内容，也不试插拔、不访问正在打开的菜单或多方块其他端口。永远 `write_policy=read_only`。

官方固定文件 [Mekanism 10.7.19.85](https://modrinth.com/mod/mekanism/version/10.7.19.85)，ATM10 8.7 [CurseForge 268560/7904058](https://www.curseforge.com/minecraft/mc-mods/mekanism/files/7904058)，原装 JAR SHA-256 `004dbc9f3106f4d192aeaa1ee1190dd16ec9ca8059ed3d093b80034f4c574f43`。这个文件的 mods.toml/manifest 都是 FML 版本 `10.7.19`；代码检查这个 FML 版本和具体公有方法形状，实际验收必须另外核 .85 文件哈希。薄档固定 NeoForge .267 + MineAI 0.1.4，完整 ATM .268 未验。真正 native 类型为 `ISideConfiguration → TileComponentConfig → ConfigInfo/ISlotInfo`，原生方向用 `RelativeSide.getDirection`；不是在工具里复现 GUI 控件图，更没有通过模型模拟。

## 同一隔离档验收卡

1. 一次官方 .267 客户端，短名同伴与同 UUID 绑定，原生创造超平坦；不开 LAN、不接生产、不给能源/材料、不放相邻传输线，完全不调用模型。权限配置只登记测试站点。原生池直接比较，不读 CraftAI 的返回去构造“原生期望”。
2. 两台不同型真实机器，各只查一个实际工作面，同时记录完整 6×5 矩阵：富集室朝 EAST（左面世界 SOUTH）核 ITEM 两方向及 ENERGY；电解分离器朝 SOUTH（左面 WEST、右面 EAST）以不同朝向核 FLUID.FRONT 输入、CHEMICAL 两侧原生分路（不得把输出 1/2 合并）。每案真实 Lua dispatch/called/ended/finished/settled，逻辑服独立 typed `getConfig`、native `RelativeSide`、`ConfigInfo`、`ISlotInfo.canInput/canOutput` 对账。原生输入为空时仍可能 allowed。
3. 同档负例：真实 basic_fluid_tank 不支持通用接口，不返回六面；用原生禁 TOP 压力条件的太阳能中子活化器或另一台同版有禁面的机型证明 disabled_by_machine 不等于用户可配置的 none。另放数据库不登记、替换已登记坐标或被遮挡的机台，不应出现机型/模式；真正撤权后同一接口仍执行却返回 unavailable。外围只打印固定 case/阶段/状态，不输出私人权限或存档。
4. 一次正常保存后，从独立原生 NBT 对账相关机台的配置和同伴背包前后均未被读改过，再查 session.lock 释放。后续若追加官方授权 GUI 单面写对照：只允许真正打开且绑定同一 tile/玩家的原版 Side Config 窗口，重新验距离、视线和工作站授权。明确相对面、世界面、资源、预期旧值；只做一个菜单动作，原生读取确认目标变化且其余五面和全部其它资源全等。用原菜单恢复旧值、重新读回，区分「可以回退配置」与「已经发生的物流不能回退」。写测试必须在无电、无材料、无连接的可丢弃档，最后撤权重试不发出菜单动作。
5. 本候选不提供写 API。官方 GUI 有单面改，但普通点击可能循环或清空，不能等同于带预期旧值的设定；官方计算机侧设置另有安全校验，不能通过调用包内实现代替账户授权。等实际原生菜单身份、独立读回及撤权能力验证后，再考虑做一个“单面、单资源、旧值不符/目标身份改变立即停”的写入口。禁止重造包、绕过权限或批量改面。

现有离线回归包含真实 MineAI Lua VM，新机型的身份不在任何产品枚举；原生独立回归用固定 Mekanism Jar 的 ConfigInfo 与方向枚举，未启动 Minecraft。完整世界、实际接线、压力、多方块和生产仍未验。
