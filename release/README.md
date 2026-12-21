# CraftAI 预览包维护

玩家只需要阅读发布包中的《首次安装》。这里的命令供项目维护者使用。

准备 Java 21、Python 3.11+、Node 22.14+、npm 和 Git。通过官方依赖准备路径生成本仓 `dependencies.sha256` 锁定的 SDK 输入。分别检出已审查的 CraftAI 和 CraftAI-World 提交，保持两个工作树干净。在 CraftAI 仓库根目录执行：

```sh
python -m unittest discover -s release -p 'test_*.py'
CRAFTAI_INPUTS=/path/to/locked-sdk python release/build-preview.py \
  --world /path/to/CraftAI-World --out /path/to/new-preview-directory
```

输出两个下载件（游戏 JAR、桌宠目录 ZIP）、中文安装说明和版本清单。不发布到 GitHub，不打包 SDK、Minecraft、整合包、存档、令牌或模型配置。World ZIP 建立在 npm 的安装包上；用户解压后，宿主应选择含 `package.json` 的目录。先用成品做验收，不用源码 checkout 冒充玩家安装。

## 通过后才标记为可试用

1. **只装游戏。** 新实例仅加入官方 MineAI 和下载的 CraftAI JAR。新建单人档，不配模型，运行说明中的配方和背包命令；关闭一项功能、重新开启，再核对结果。正常存档退出。
2. **加装 World。** 使用兼容的 Coopanion 宿主，从 ZIP 解压后的目录安装。游戏未开、同伴未选择和连接成功要能看出区别。配对后用实际游戏的数据核对一次桌宠回答；切档或退出再检查不能误认成仍连着旧档。
3. **可选动作。** 在普通档检查默认不跟随。通过游戏内 `/craftai allow-follow` 后再让桌宠跟随，核对真实位移、原生停令回执和停后不再续发；断开旧连接并验证旧指令作废。不得把专用 CraftLab 的通过当成普通存档可动。模型连接用宿主的真实测试入口单独验收。
4. 公共发布前核查 JAR 及 World 文件没有私有运行信息，发布说明附实测环境、证据和回退办法。模型未连、旧档升级或其他整合包未测，应单列。
