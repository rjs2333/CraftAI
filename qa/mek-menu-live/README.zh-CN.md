# Mekanism 原装菜单：仅隔离验收，尚未实机

从真实只读验收 [50641569810](https://github.com/rjs2333/CraftAI/actions/runs/50641569810) 和父提交
`362f4c7198bc3f638c237b8aa08682b4e355a6b4` 出发。产品 `407a20d…`、围栏和原只读 workflow 不改；
本目录有独立的一次性 GitHub 工作流，只有新的指定分支首次推送才可开始。此见证不增加生产写 API，不证实其它机器写入或 .268。

同一个 .267 超平坦创造单人档，仅原装富集室的真 Lua 基线通过后、撤权前运行一次：
1. 原装富集室朝东，ITEM 相对 RIGHT 对应世界 NORTH。真实单人测试主人空手；
   客户端实际可见/可触及的射线命中原装块，用正常 `MultiPlayerGameMode.useItemOn` 打开原装菜单。
2. 服务端确认同一原生机台、同一实际容器、用户和伙伴仍在场并有原生 UUID 权限，试验授权文件未变。
   客户端用原装屏幕点击真实侧面配置 tab，观察当前选中的 ITEM tab；禁止 Shift/Ctrl/Alt。
3. 只对真实 RIGHT 控件正常左键一次：原生 OUTPUT → INPUT_OUTPUT，原生服务端读取全部模式、
   禁面、朝向及自动弹出开关，其他五面和其他资源必须全等。等原生客户端状态同步后右键一次回到 OUTPUT。
4. 关闭原生容器后再进行原测试撤权，保持一次正常保存。独立验收器对同一伙伴 NBT、一台原生块实体 Anvil
   的 stock 配置/eject、撤权世代和 OS 世界锁重新对账。观察异常时不继续点击，不触碰正式档。

不构造包、不调用模式 setter、不修改 NBT、不开放远程写入。正常菜单点击可能由原生模组自行发消息，
不会把“客户端回执”当作模式成功，两段都必须真实服务端读取匹配。这是测试程序调用原装屏幕事件，
不是人工鼠标操作。末尾撤权验证的是 CraftAI 只读权限，不宣称移除原装 Mekanism 菜单权限。
离线合成与真游戏证据分开。

## 只编译
```bash
python3 -B qa/mek-menu-live/materialize-menu.py \
  --shared "$LOCKED_SHARED_TEMPLATES" --inputs "$LOCKED_267_INPUTS" \
  --mek "$PINNED_MEK85_JAR" --product "$EXACT_PRODUCT_JAR" --output "$FRESH_STAGE"
PYTHONPATH="$FRESH_STAGE" python3 -B qa/mek-menu-live/test-menu-closeout.py "$FRESH_STAGE/verify-shared.py"
```

JVM 装配沿用以往隔离入口，见证要求显式 `mek-single-menu-explicit`，生成的 GitHub adapter
只接受独立新 ref `qa/mekanism-common-menu-focused-live`。先审核，再推 exact 提交到此前不存在的指定分支
（不支持更改分支后重跑、Actions rerun 或手动触发；也不应通过删除再创建来绕过）。不要复用已消费的只读分支。
工作流只申请 GitHub contents: read，不上传 JAR、存档、原始日志或运行状态。无需模型、Secrets、凭据、
服务器或第二客户端。

锁定源码依据：[侧面配置窗口](https://github.com/mekanism/Mekanism/blob/a00109e4856fd38b9c5b3dd7f22ce4a59cd65a80/src/main/java/mekanism/client/gui/element/window/GuiSideConfiguration.java)、
[原装 SideDataButton](https://github.com/mekanism/Mekanism/blob/a00109e4856fd38b9c5b3dd7f22ce4a59cd65a80/src/main/java/mekanism/client/gui/element/button/SideDataButton.java)、
[正反模式循环](https://github.com/mekanism/Mekanism/blob/a00109e4856fd38b9c5b3dd7f22ce4a59cd65a80/src/main/java/mekanism/common/tile/component/config/ConfigInfo.java)。

上一轮 [50642908290](https://github.com/rjs2333/CraftAI/actions/runs/50642908290) 在第三个旧只读案
`mek_sides_disabled_top` 失败。挂接严格要求四个旧案都完成，因此尚未构建菜单状态机，不能提供任何菜单证据。
公开收据只给到阶段，不能区分机台、可见性、时效或回执；该失败不是已经排除，也没有重新标为通过。
将独立已验的禁顶/分离机/普通流体罐移出本条菜单实验，避免把无关前提变成实机菜单的门槛。
只为本场保留富集室、首次 Lua、只改一面/完整原生对账、恢复、关闭、撤权和独立闭档，并新增固定故障分类。
