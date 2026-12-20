# ATM10 8.7 原版星坛：Lua 游戏验收

本试件只下载并在临时目录使用官方标准 ATM10 8.7 ZIP 中的原字节 casing.js 和 runic_star_altar.js，以及同一 manifest 固定的六个模组文件。不会提交或上传这些原包素材。若任意输入未通过原锁定哈希，或者薄客户端没能注册真实 modern_industrialization:star_altar，整次失败；不替换为仿造的控制器或模板。

- NeoForge 21.1.267、MC 1.21.1、MI 2.5.14；真正加载原版两个注册脚本，但不等于运行完整包或验证 .268。
- 在新单人档，CI 试件用 MI 自带的工装以原本模板放置结构，不模拟控制器状态，不增加真实端口，不算自主搭建。由 MI 自行匹配成型；原生连续成型至少 160 tick 后，才通过实际 MineAI Lua 请求 11 个允许安装端口的模板格，三种角色各 11。这时已装端口数为 0。
- CI 试件移除一个不承托罐或方尖碑、非端口的原版 polished_darkstone 构件，等待同一控制器自行变成未成型；再次读取仍是 11 个模板候选格。
- 再将同坐标控制器替换为石头，等下一 tick 请求；独立检查这格确为石头且没有方块实体。目录仍授权原控制器，不可回读石头、旧内容或计数，返回不可用。
- 三次 Lua 走原生 ToolDispatcher 都需结束通知和确切函数调用记录；真实态另用服务器端 MI 对象逐 tick 用于门槛及复读，Lua 等待窗口内一旦状态反转就失败，绝不注入脚本结果。四个罐都必须依然带 35 Aureal，所需区块一直载入、真端口一直为 0。无模型、无真实账号、无设备投料和能耗验收。通过后保存退出。只公开白名单摘要，不上传原始日志、源脚本或档案。

## GitHub 一轮

经独立 QA 后，仅推送到 `rjs2333/CraftAI` 精确分支 `feature/atm-mi-qualified-lua` 触发一次作业。权限只有 `contents: read`，未配置 secrets；旧分支 `feature/atm-mainline-mi-live` 不触发这个候选。查看同提交的 **Verify original Runic Star Altar observations through MineAI Lua** 步骤：必须明确 PASS、三次回执、两个真实状态、同坐标替换拒读、实际端口 0 和关档；不以静态编译推断成功。普通分支和非 GitHub 环境不会运行夹具。失败后先读白名单证据，不重复运行冻结的旧工装。

仅审查收据校验程序时可运行 `python3 -B qa/runic-altar/test_verify.py`；它是合成的验收门负例，不启动游戏，也不能充作 Lua 验收。

## 原生摆放注意

固定 8.7 模板中有八个奥术水晶方尖碑底部，上方两格不属于星坛模板。MI 的模板工装只写默认 LOWER，不会走 Forbidden Arcanus 2.6.2 的摆放回调；方尖碑原生竖向邻块校验可能把孤立 LOWER 变成 AIR。本夹具只在这八列检查合法支撑和上方空间、调用模组原生 setPlacedBy 补 MIDDLE/UPPER，且在构造后与前两条 Lua 回执时均验证三段仍完整。测试破坏另选不支撑这些柱的普通原版构件。没有改 MI 的结构条件、原包脚本或实际通过门槛。

固定模板还要求四只真有内容的 Essence Utrem Jar。原先只用 MI 预览摆放出的四只空 Essence 罐会被模组变回普通空罐；复合试件的前三次失败保留在历史中，不覆盖。独立原生资格 [50612723021](https://github.com/rjs2333/CraftAI/actions/runs/50612723021)（无 Lua/模型）已验证用正版模组公开的真实方块放置搭普通 Utrem Jar，再用原生 Aureal Bottle 交互消耗瓶子来装入 35；四罐连续稳定，独立空对照在第 1 tick 退回普通罐。本试件复用同一摆放、装填和原生稳定门槛，不重复空罐负对照，不强设 formed。
