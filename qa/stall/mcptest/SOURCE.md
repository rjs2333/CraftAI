# MCP Test · 仅用于隔离验收

上游：[GreedyCraftNirvanaMC/mcptest-1.21.1，固定提交 `9fdc123`](https://github.com/GreedyCraftNirvanaMC/mcptest-1.21.1/tree/9fdc123d115fcc2839de7c18797a5ea43e148a5a)，GCTN Team。按[元数据](https://github.com/GreedyCraftNirvanaMC/mcptest-1.21.1/blob/9fdc123d115fcc2839de7c18797a5ea43e148a5a/gradle.properties)与[构建文件](https://github.com/GreedyCraftNirvanaMC/mcptest-1.21.1/blob/9fdc123d115fcc2839de7c18797a5ea43e148a5a/build.gradle)，源码针对 Minecraft 1.21.1、NeoForge 21.1.265、Java 21。以该提交为准，不将同版本号的发布包视为相同代码。

- [GameActions.java](https://github.com/GreedyCraftNirvanaMC/mcptest-1.21.1/blob/9fdc123d115fcc2839de7c18797a5ea43e148a5a/src/main/java/com/gctn/mcptest/client/GameActions.java) → `McpGameActions.java`：改为测试包内类，保留字符输入、按键按下/释放、可见性与距离检查、使用方块、交互实体、容器点击以及所需校验和返回值。抽出文本与容器 ID 校验供无窗口检查复用。无命令直发、HTTP 服务、物理输入控制、Mixin 或模组加载入口。
- [WaitCondition.java](https://github.com/GreedyCraftNirvanaMC/mcptest-1.21.1/blob/9fdc123d115fcc2839de7c18797a5ea43e148a5a/src/main/java/com/gctn/mcptest/client/WaitCondition.java) → `WaitCondition.java`：只调整包名及归属注释。在同一个客户端世界中等输入框显示一段时间，暂停不算经过世界刻。
- 仅 `reuse` 场景编译这个目录，其他场景不加载。QA 模组只在新建的 `ourstrial` 测试实例中使用这些类。无需安装 MCP Test 或开通任何监听端口。游戏模组及桌宠不依赖这些文件。

MCP Test 源码部分按 [MIT](LICENSE) 保留 GCTN Team 版权与许可。上游另附 [NeoForged MDK 模板声明](TEMPLATE_LICENSE.txt)，只适用于模板文件。按上游打包惯例保留两份原文；制作含这些类的 QA JAR 时一同收入 `META-INF/mcptest/`。本目录的许可不替代 ourscraft 原创部分、Minecraft 或其他依赖的许可。
