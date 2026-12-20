# Mekanism 六面：最小单档真实验收候选

这是可装配的只读验收，不是实机通过报告。产品为已注册十路适配的 407a20dadd66c24d107adcce0f9cbc28f6c4b907，精确构建 SHA-256 c8eb02319997b1b12ef33f21731a3bb969d50f5e0554f4352993e9029fb9fbe1。固定官方 NeoForge 21.1.267 / Minecraft 1.21.1 / MineAI 0.1.4 + Mekanism 10.7.19.85。只装上述模组、产品和验收 JAR；没有模型、全 ATM10、重载或正式档。见证临时原生放四个测试块并用原始方块方向；没有代码写入它们的面配置。

- 新创造超平坦一次启动，一个真实主人和绑定的短名伴随者；在双方现有视距、原生授权都通过且原生实体构造后，登记恰好四站。富集朝 EAST（ITEM.LEFT→世界 SOUTH，原装 INPUT；同时对照 ENERGY）。分离朝 SOUTH（CHEMICAL 输出两路，FLUID.FRONT 进；世界 WEST/EAST 为左/右）。太阳能中子活化器原装 CHEMICAL.TOP 禁面。基础流体罐原生有流体能力但无通用配置：unsupported_machine 不返六面。关闭权限后原对象仍然存在却真实 Lua unavailable，同一伴随者。所有正例独立 typed 比对全 6×5，不写货物或配置。
- 合上客户端后共享 verifier 必须核单档、同一伙伴真实 playerdata、会话锁与最终关闭权限，再由 region_check.py 独立读取各坐标原生 block entity 的 component_config 六面整数数组与 eject，逐一比较受信服取到的初始快照。上传只报固定案名/状态；不能公开区域文件、存档、坐标或原日志。唯一保存阶段不等于物品生产，BOM 结论不升级到 .268。
- **菜单写行为没有实测且本固定只读组不触发菜单。** 官方菜单能发单面单资源操作，但正常打开/真实容器绑定/服务端票据/单控件/许可撤销与按动作回读之间的自动闭环尚未串到这个共享 profile；没有伪包、没有调 setDataType 或替换 NBT 以后称原生菜单成功。保持日常产品只读；另做真正菜单的短隔离样板，可以保持同档并先收齐本组只读证据再执行。安全所需条件见产品文档。
- 学习线版本与依赖可共享，现候选不硬耦合。若另行加入其 HostBridge，必须先收完本轮原面/方向/禁面结果，再单独阶段处理它的确切配方 reload；需另一个独立富集台和物料种子，在共同初始库存快照前受控设置。末段共享一致授权撤销，留存 native generation。若学习场景资源层或库存无法安全阶段化，单独跑，不暂停本只读组。

来源：共同魔法见证父 2c61f63c0780485088d82d171978eda1c210a643。从它的 qa/wave1-magic-shared 目录用 materialize.py 选择 --shared、--inputs（官方 SDK 安装输入）、--mek、--product、--output（全新私有目录）。仅渲染共同一次启动的 profile 配置，并按逐文件 SHA 核对；没有第二套启动器。上层沿用已验官方 .267 adapter，启动时才传 CRAFTAI_SHARED_WITNESS=mek-sides-shared-explicit 与两枚正确 JAR hash，传 run-private.sh GAME RUN -- VERIFIED_ADAPTER。合成验证可在物化目录复制本目录 test-region.py 后以同目录 Python -B 执行，无客户端，也不是线上启动测试。

## GitHub 一次性验收
这是 QA 专用源码提交，不是产品合并。唯一直接父必须是
`407a20dadd66c24d107adcce0f9cbc28f6c4b907`。先独立审查，再将候选 SHA 推到此前不存在的
`qa/mekanism-common-sides-live`（仅此一次）。不要将分支的删除/重建当作重跑手段；首推失败保留证据，先定位根因。
GitHub 不接受手动 dispatch、第二次 push 或 rerun。只读 contents 权限，无 Secrets、无 JAR/存档上传。
另从已通过的 GitHub 魔法薄客户端提交精确读出共享模板，逐文件校验后只渲染本轮用到的配置。
原装 Mekanism 下载锁定 10.7.19.85，四个 mod JAR 精确一致才运行（Mekanism、MineAI、产品、见证）。
输出只有固定阶段、产物散列、验收 case 与状态；超过收据上限或 gzip/深 JSON 损坏时固定拒绝。
一轮只开一个隔离客户端并正常保存，拒绝证明超出本版本和五个只读案。

机台摆放走现成注册物品的默认栈和原生 `BlockItem.place`。只在指定一次性单人创造档、
在线测试主人的实际视线/可触及范围内调用；朝向只在该同步调用临时设定并恢复。取物与传参不写背包。
不是客户端菜单点击，也没有直接改模式、应用私有状态或构造 NBT。摆放后从未改过的物品组件逐面核对
原生实体（含 eject），普通流体罐应没有该组件。关档后的独立 Anvil 校验另核对锁定 .85
原版默认值，避免装置初始全 NONE 时靠一致但错误的“预期+存档”蒙混过去。
这些默认值来自 [Mekanism 官方物品组件](https://github.com/mekanism/Mekanism/blob/a00109e4856fd38b9c5b3dd7f22ce4a59cd65a80/src/main/java/mekanism/common/attachments/component/AttachedSideConfig.java)；
离线合成对照不代表实际存档已跑。
