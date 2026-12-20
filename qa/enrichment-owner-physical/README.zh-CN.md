# 真实主人输入的新两档隔离验收，待触发

本夹具只核**实际本地键盘与确认→逻辑服窄 scope→真实退出切档**，不做旧隔离文件的 9 案，不包括 Lua、配方或真实模型。verify_scope.py 固定新 schema craftai-owner-physical-scope/v2，不可填充另一条 Lua 实机验收门。

- 仅 .267 原生客户端、.85 Mekanism 和原 MineAI。新增物料脚本只在全新私有路径生成 4 JAR；正式 product 不注册入口，隔离 overlay 才接真实键盘事件，夹具不直接调用 approve 或确认回调，不用授权文件、LAN 或游戏命令。
- A1 实际 Ctrl+Shift+F8 后 Esc、第二次明确取消，皆须零 scope。随后从同一真实窗口确认真正瞄准的双富集中唯一一台。逻辑服单独核主人、同伴、可见性、真实 Mekanism 权限及该对象。正常退出前保留仍有效的原始 handle；真实 ServerStopping 后须失效。
- A1 解锁后将该**全新**存档复制为 B，保留身份以强化反控；打开真实 B 后旧 handle 和无新授权均拒绝，经同一真实窗口重新授权才准许。再实际重开原 A，保持同一存档/主人/同伴 UUID，仍然需要新授权；A2 新批准前后同时检查 A1、B 两个真实旧句柄均拒绝，不能让后一档租约覆盖前一档证据。对每个旧 Access 的实际资源供给计数要保持不变，夹具不拿它代替任何配方读证明。B/A2 若真实 MineAI 原角色没有从持久化出现，一律失败，不能召唤替代品。独立终态脚本复核 A、B 两份真实存档锁与没有 fixture 授权文件。
- 驱动只允许运行在本轮专用 Xvfb 临时显示，必须显式 CRAFTAI_OWNER_PHYSICAL_ONE_SHOT=approved_local_xvfb。通过服务器早期验证后，仅对唯一 Minecraft 窗口发送真键鼠。辅助脚本只输出可归类结果，不打印原输入与路径。后续执行沿用 50646958569 的一份固定 .267 HeadlessMC、依赖和私有日志；切换启动模式为 enrichment_owner_physical，加 -Dcraftai.live.owner_physical.explicit=true -Dcraftai.learning.enrichment.owner_input=true -Dcraftai.learning.enrichment.lua=true，去掉旧 locator.lifecycle.qa；在同一独占 Xvfb 中并发隔离驱动，闭档后独立校验。没有活跃 workflow。
- 已编译，未启动游戏、未发送键鼠、未取得真实 scope。首轮不确定点是窗口定位与 Esc 行为、实际 MineAI 原伴侣保存且重入、停服事件顺序。如失败，保留实际阶段，不能降低门槛或当成绿。
