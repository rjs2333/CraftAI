# ATM10 8.7 原版星坛：Lua 游戏验收

本试件只下载并在临时目录使用官方标准 ATM10 8.7 ZIP 中的原字节 casing.js 和 runic_star_altar.js，以及同一 manifest 固定的六个模组文件。不会提交或上传这些原包素材。若任意输入未通过原锁定哈希，或者薄客户端没能注册真实 modern_industrialization:star_altar，整次失败；不替换为仿造的控制器或模板。

- NeoForge 21.1.267、MC 1.21.1、MI 2.5.14；真正加载原版两个注册脚本，但不等于运行完整包或验证 .268。
- 在新单人档，CI 试件用 MI 自带的工装以原本模板放置结构，不模拟控制器状态，不增加真实端口，不算自主搭建。由 MI 自行匹配成型；控制器成型后真实 MineAI Lua 读到 11 个允许安装端口的模板格，三种角色各 11。这时已装端口数为 0。
- CI 试件移除一个明确的非端口构件，等待同一控制器自行变成未成型；再次读取仍是 11 个模板候选格。
- 再将同坐标控制器替换为石头，等下一 tick 请求。目录仍授权原控制器，不可回读石头、旧内容或计数，返回不可用。
- 三次 Lua 走原生 ToolDispatcher 都需结束通知和确切函数调用记录；真实态另用服务器端 MI 对象独立复读，绝不注入脚本结果。无模型、无真实账号、无设备投料和能耗验收。通过后保存退出。只公开白名单摘要，不上传原始日志、源脚本或档案。

## GitHub 一轮

推送到 rjs2333/CraftAI 精确分支 feature/atm-mainline-mi-live 自动运行一次，权限只有 contents: read，无 secrets。查看同提交的 Verify original Runic Star Altar observations through MineAI Lua 步骤：必须明确 PASS、三次回执、两个真实状态及未装端口，不以静态编译推断成功。未进入默认分支时不用 Run workflow 按钮，也不用先合 main；需要重复时查看原运行后使用 Re-run jobs。若薄客户端缺确实需要的真实组件，先定位；若不可复现而再跑全包 .268，必须先单列 CraftAI / MineAI 版本兼容验证。
