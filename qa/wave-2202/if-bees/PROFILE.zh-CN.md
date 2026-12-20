# IF + Productive Bees：第二薄组

用第一薄组同一 ShareFixture 和 run-private.sh，不做第二个 launcher。materialize.py 对共享 runner、两个 witness 源和四路整合产品逐件校验后，在一个全新输出目录生成组级清单与 JAR；不会安装到任何现有游戏目录，也不会启动游戏。source-lock.json 保存精确来源和摘要。若第一组共享文件有变，先审差分再更新这里的锁，不得解锁跳过。可传原仓 export 后的源文件，无须访问原开发机路径。

## 原装运行内容

- 同一 MC 1.21.1 / NeoForge 21.1.267 的官方薄层、MineAI 0.1.4、四路整合源码 37b4e41 打包产物、共用 witness。除两项自家 JAR 和 MineAI 外，只允许 Industrial Foregoing 3.6.40、Titanium 4.0.57、Productive Bees 13.14.0 原装三 JAR。嵌入 Bees 的 Productive Lib 1.21.1-0.2.0 参与离线编译但不另放运行 mods。productivelib、IF、Titanium、PB 均须运行时实际加载，否则不开档。
- group.json 内含 ATM10 8.7 锁定项目/文件号和 SHA。此档没有 KubeJS/GeckoLib/JEI/API Key/模型/试验 datapack，绝不覆写已有正式世界。工业先锋闪耀凋灵 40 mB 不在本组；要测它另申请加入固定 Shiny 原包脚本组合。配方声明是在线只读取证，不生产流体、蜜脾或蜂巢块。
- 顺序来自 group.json，同一新创造超平坦、一个已绑定的短名伴随者：ether 10 mB → Withered 蜜脾（组件匹配；共两条声明，蜜脾 1/1/1000‰、花粉 tag 50‰）→ lava 100 mB → 本组未安装的 Ars 与旧 bag 只读护栏 → IF 非法/缺失/错型 → Bees 未知；授权仅在这之后原子关闭一次，然后仍在同一真实对象上 IF、PB 两个拒读案。共 11 次真实 Lua 调用才过全组。组装器保证 Program.call 留到客户端线程，票据/原生读仍由服务器线程承担。
- 两个组合护栏仍在原授权打开、同一伙伴和资源代次的阶段执行。共享 ReadonlyProbe 的 ARS_ABSENT 用有效 recipe ID，独立确认 Loader 没有 ars_nouveau，确收 mod_unavailable；如果只看到 unavailable 是权限/接入错误，不算缺模组通过。BAG_LOOKUP 只查历史，从开档至撤权始终明确 bag_ledger_enabled:true、不给合成历史、不用会写入的 bag.verify 或 bag.gap；很新且没有历史的档应回 unknown、quantity=-1、tick=-1。它不是无权限或当前库存为零。在线和闭档均不应出现 craftai-bag-*.bin 或 .bag 文件。
- 共同入口正常只显式保存一次。关闭真实 client 后，沿用同一独立 level.dat / 同伴 playerdata 槽位证据 / session.lock / 禁用文件检查；背包格数量以共同夹具初始快照为准，并不要求恰好 6 个非空格，普通入场赠品不自动删。若一案失败不重开同一档，也不凭合成夹具称绿。

## 预检、离线编译、运行权限

将 group.json 的三个可信发布方文件通过既有已批准下载安装通道准备，保持原文件名。四路产品候选由 source-lock 中的合并树经锁定 SDK 生成，保留精确 JAR。准备时使用 Python 3.11 及 Java 21，并传 --shared 只读源模板、--industrial-case、--bees-case、--probe-case、--inputs、--product、--industrial、--titanium、--bees、--output（全新目录）。输出包含原共用入口和一份全新 game/mods，关档测试可直接 python -B test-closeout.py。这个测试读合成真实 NBT 格式和 OS 文件锁，不是 Minecraft 已跑通。

只有经根授权的正式实测时才使用物化输出里的 run-private.sh。保持原上层已验证的 .267 启动适配器，按它的合同传 CRAFTAI_SHARED_JVM_FLAGS；显式门 CRAFTAI_SHARED_WITNESS=industrial-bees-shared-explicit，并填 CRAFTAI_SHARED_WITNESS_SHA / CRAFTAI_SHARED_PRODUCT_SHA 的真实工件摘要。不能把见证目录或已启动目录当生产安装。该脚本在看到 adapter 前核齐正好六个 JAR，发现 extras/旧档/软链就停，分组样板无法自动触发。
