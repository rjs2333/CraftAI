# 原生主人确认 → 正常 Lua 定位：单档接缝候选

**默认关闭，未激活生产，也未启动这份夹具。** R3 50656368392 / 156309095386 证的是真实游戏确认、拒绝、A→B→A 和实际关锁；Lua、配方、模型都是 0。50646958569 证的是旧隔离文件宿主下的 Lua，不证明这条真实主人链。这里只接两者之间缺的环节，不重复两个旧案例。

- 只有本地主人真实确认框能生成逻辑服 opaque NativePermit。保留在线 owner/原伴侣、单个当前瞄准可见的装载富集室、Mekanism 双 UUID、30 秒及服务器身份/发布代次，不接控制台、授权包、生产配置、Lua 授权函数、模型或 Key。
- 官方 MineAI 的正常 ToolDispatcher read 和 recall 名称不变。默认注册表不新增工具；QA overlay 才安装 owner→typed adapter，不读取 Observer 策略或 isolated permit。旧历史 fixture 分支仍供回归，不打包到这次的宿主。
- 成功 read 只在内存记机器；recall 重新读取同机生效配方，不复用旧配方、改变机台/库存或扩大其他 workshop 工具权。Ctrl+Shift+F7 只准真实本地主人主动撤销，收据必须是 owner withdrawal=1，不能拿自然到期或退出代替。生产跨世界、多机、正式桌宠、LAN 或远程不启。

## 一档、两台原生机器、五个 Lua 调用

用同一 .267 创造超平坦、固定 .85 Mek/MineAI 0.1.4、一个新短名原生同伴。两台富集室都供电，但只准其中一台；受控自有铁矿 1。真实键鼠序列为 F8→Esc；F8→同一框实际聚焦 Yes 后原生 Enter（必要才一次 Tab）；F7。每个 Lua 收据必须是 ToolDispatcher started→唯一实际 callee→ended→finished→settled：

| Lua 调用 | 结果 | 累计真实 recipe samples | 明确撤权 |
|---|---|---:|---:|
| 关闭确认框后 recall | unavailable | 0 | 0 |
| 确认后 read 本机 | 铁矿1→铁粉2 | 1 | 0 |
| 另一次独立任务 recall | 同一现行配方 | 2 | 0 |
| 直读旁边另一个已供电富集室 | unavailable，不回退 | 2 | 0 |
| 主人 F7 撤权后 recall | unavailable | 2 | 1 |

复用 R3 真关闭顺序（ClientLevel 断开、等 integrated server、两原生停服事件、返回标题）。真闭档独立验同伙伴原生 NBT、铁矿仍1、铁粉0、锁释放、无旧两授权文件及账本；公开只有固定结果，原身份、坐标和私有日志留在隔离环境。

materialize.py 只从固定依赖和离线构建生成新目录四 JAR。run_review_display.py 是未启用的专用一次性入口：仅父临时目录下新 owner-lua-seam.XXXXXXXX、0700、四固定哈希和无 saves；需独立 xvfb-run -a -nolisten tcp，UID/PID/祖先/启动代、精确 argv 与焦点匹配才送输入。实际审核批准后，才生成同目录 0600、60 秒内的 run.private，内容为 owner-lua-seam-v1、一个空格、该次 16 位 hex nonce 与换行。需显式 CRAFTAI_OWNER_LUA_SEAM_GATE=review-single-world-v1，claim 原子锁不重用。沿用 R3 .267 HeadlessMC dry-run、临时 HMC config 和干净环境；此候选的工作流只会由新分支首次推送触发，不用普通桌面。本地只验证离线 SDK/默认目录、固定物料、模拟收据拒例和关锁/窗口控制；五个真实回执仍待单跑，不宣称跨档/模型自主学习。

## 独立首推入口（候选，不自动启动）

仅独立新分支 qa/mekanism-enrichment-owner-lua-seam-live 首次创建 push、attempt 1、before 全零、after 等于 HEAD、GitHub 正式托管 runner、唯一直接父真实 R3 f1821895297c790a16e55dd0d5d330687f8f9a14 和锁定树、20 路径名册及普通文件才允许。旧分支更新、重跑、手动、强推、符号链接和另一次旧 arm 拒绝；两个 scope 工作流与旧 Lua 常规回归 workflow 不改。新运行仅一次真实专用 Xvfb 进一个新档，分开核对 owner 确认、真实 Lua SDK Status.OK 和原生配方计数；业务 unavailable 仍必须是 Lua 正常结束。计数零表示未查询配方数据，健康 grant 下错位请求的权限门可持有管理器引用；若发布 epoch 缺失或倒退，连引用也不取。坏 NBT/gzip 仅固定失败码，不公开 traceback、存档、身份和绝对路径；不引入模型或凭据。
