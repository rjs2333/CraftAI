# 反物质配方 Lua 游戏验收

试件以标准 MineAI 客户端 ToolDispatcher 提交 Lua，不访问模型。它经真实游戏的本地单机通道执行 CraftAI 服务端函数，使用新世界 RecipeManager 和 Mekanism 编解码；由客户端程序结束通知和确切函数调用记录，与独立从服务端 Mekanism 类型对象读回的量互证。服务端读数只用于核验，不给 Lua 填入结果。测试不装全包、不往机器投料，不触碰账号、旧世界或密钥。

- 默认反物质结晶：1000 单位 → 1 颗。
- 同 ID 的本档高优先级数据包：等待真实资源重载及 recipe 对象更换，1750 单位 → 2 颗。
- 无此 ID：Lua 返回 missing_recipe，数量为未知，独立服务器也查不到该 ID。
- 三次都是通过同一个新 MineAI 实体提交的单个 Lua 调用；最后保存退出。独立 verifier 只输出脱敏固定摘要，不上传世界、原始日志或账号信息。

## 通过 GitHub 跑

工作流见 .github/workflows/mekanism-lua-live.yml。只在 rjs2333/CraftAI 的 feature/atm-mainline-mekanism-live 精确分支运行；第一次把包含工作流的提交推到该分支会自动起一轮，不需 PR、不合 main、不需 secrets。看 Actions 对应提交的 Verify actual Lua reads across a data pack reload 步骤；有完整 PASS 摘要、三个 API 调用和成功作业才算真实游戏通过。工作流若还没进默认分支，GitHub 网页不会提供 Run workflow，可以用原运行的 Re-run jobs，不要为了按钮先合主线。

依赖固定：Minecraft 1.21.1，NeoForge 21.1.267 官方客户端安装器，MineAI 0.1.4，Mekanism JAR 10.7.19.85，HeadlessMC 3.0.0-RC9 上游 CI 路线和 Xvfb；所有下载检查原锁定 SHA。使用新隔离档，只写测试数据包和授权试件配置，不包含物品生产、模型判断或 ATM10 .268 验收。
