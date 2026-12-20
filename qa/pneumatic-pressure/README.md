# PneumaticCraft 压力室：同一档真实 Lua / 重载验收

只在 rjs2333/CraftAI 的 feature/atm-pneumatic-pressure-live 精确分支首次推送触发。官方 PneumaticCraft 8.2.24 文件 9363728、MineAI 0.1.4、CraftAI 和 NeoForge 21.1.267；不装完整 ATM10、Patchouli、JEI、额外创世插件。一次隔离超平坦创造档和 13 字符的测试伙伴，先确认客户端按同一 UUID 真跟踪到伙伴再发脚本，不依赖登录时背包为空。

1. 原生压缩铁配方 2.0 bar／铁锭标签 1／压缩铁 1。
2. 在当前档放一份测试 datapack，以相同 ID 改为 3.25 bar／输入 2／输出 3；真实等待 reload 成功，独立证明资源管理器与配方对象更换、测试包生效，再走同一 Lua 接口。
3. 三个拒答：不存在的 ID、现有非压力室配方、现有同类型但动态附魔的压力室配方。动态必须 unsupported_recipe，不能被误认为普通定压配方。
4. 撤销授权后再读刚验证的新配方。内侧仍能读到它，Lua 不得返回任何输入产物或数字。

对照原生 PressureChamberRecipe 的压力/输入/输出及原生 tag，不复用 CraftAI 的结果序列化。真实 MineAI SDK Lua 一次调用须有 started/called/ended/finished/settled；查询前后主背包不变。关闭后从独立持久文件检查同一个伙伴、reloaded datapack 已保存、存档锁释放。无模型、不装阀/机台、不供压力，也不生产任何物品。数值仅为配方声明，不是实际压力。此版明确不支持零压、负压/真空与动态模式，不把声明产物当实产。

本地只验证编译和验收器，实际 Lua/重载记录以 GitHub 本次新档为准。公开日志只输出固定阶段与错误码，不上传档案、UUID、原始日志或密钥。不代表完整 ATM10/.268。
