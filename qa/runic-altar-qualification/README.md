# 原版星坛原生成型资格试件（待审，未运行）

独立于旧三案。使用官方 ATM10 8.7 ZIP 的两个原版注册脚本和六个锁定 JAR，在 .267 新档确认原生星坛，不安装 MineAI、CraftAI 或 Lua 见证，没有模型请求。此分支不添加工作流；旧三轮失败不会重新触发。门未过前不恢复 Lua 三案。

1. 用 MI 官方工装布置模板，Forbidden Arcanus 正常摆放回调完成八座方尖碑。四个工装临时空精华罐位置改用真实普通罐 BlockItem 放置，然后对准罐用一瓶原生 Aureal Bottle 触发 UtremJarBlock 正常方块交互。要求实际消耗瓶子并读回精华罐方块、35 奥雷。35 是锁定原版默认一瓶产出，不声称把罐灌满；无直接写内部储量、强设成型或替换模板。
2. 在模板以外用真实 Essence Jar 物品另摆默认空罐；起始证实其为精华罐额度 0，再让原生服务端 tick 把它变为普通罐。不故意破坏测试本体。
3. 逐服务器 tick 记录白名单枚举、实际额度、区块是否已知、控制器是否同一实例、原生成型标志。四个正例量保持；首度成型后再次丢就失败，成功必须连续 160 刻。最后检查八座三段方尖碑与零实际端口，保存并正常退出。
4. verifier 仅公布有界数字与枚举。未运行游戏。薄切片不等于 .268 兼容、完整整合包、生产配方或 Lua 通过。

待审核后，在独立 GitHub 作业（Ubuntu 24.04、Java 21 和 25、Xvfb）设置 CRAFTAI_NATIVE_QUALIFICATION=explicit-reviewed-qualification，再调用 qa/runic-altar-qualification/run-reviewed-ci.sh。无用户存档、账号、Key 或上传原始日志；刻意不配置自动触发。
