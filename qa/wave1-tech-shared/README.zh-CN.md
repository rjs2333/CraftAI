# IF + Productive Bees：GitHub 单次实机门

第二组使用 PR #9 相同产品源 f27fabd71c34bed4b0c867e3eb8d7326d34392d5（精确 JAR de1ce41d71b9d62d73b4275307c62a2f159ff10eb4203fc5ac0421849b0c9442），并以已冻结的 Ars+Occultism CI 2c61f63c0780485088d82d171978eda1c210a643 为唯一直接父提交。魔法组入口仍受原独立分支约束；第二组不复跑魔法组。

root 明确选择实测时，仅将候选提交第一次推到新分支 qa/wave1-tech-shared-live。仅信任 rjs2333/CraftAI 内该分支的创建事件、attempt 1、精确父链和允许清单的同一 HEAD。普通 push、re-run、旧分支或手动 dispatch 都不会进游戏。工作流竞态不会另启动一个相同 group，且沿用共同单开档锁。不要为追求绿灯重用已启动的世界目录。

只要 GitHub Actions checkout 源码即可，无 Dot 私有路径、账号 Secret、第三方 JAR、存档或 pack 或额外 launcher。stage-ci.py 校验已冻结共同 runner 的逐文件摘要与 IF/Bees/Probe 源哈希、产品父链、add-only 文件名集合，然后在 runner 私有临时目录物化第二组。它调用已有脚本的原有 Java 21/25、官方 MC/NeoForge 21.1.267、MineAI 和 HeadlessMC RC9 流程，只渲染本组分支 gate、依赖和案例表。工作流不上传原日志或存档；官方 SDK/HMC 的 raw 作业输出仅保留在临时目录。上线前既有的 Minecraft EULA 授权只用于此前指定测试；本组只开此前采用的非 LAN 集成创作档，不启动公开服务。

三个官方 CurseForge 文件是 Industrial Foregoing（266515/9917947）、Titanium（287342/9917135）、Productive Bees（377897/8987967），由 group.json 校验 sha256，再核 Productive Lib 原嵌入 JAR。运行目录恰好六个 JAR（产品、见证、MineAI + 上述三项），不装 Ars、Occultism 或其他扩展。没有 KubeJS、闪耀凋灵、配方重载、机器/蜂生产、网络模型。release-lock.json 固定本组 witness 工件。脚本预编译和合成闭档门不是本组真实实机通过。

11 案、同一照看伙伴与档、一次撤权和一次正常关闭，细节见 qa/wave-2202/if-bees/PROFILE.zh-CN.md。测试必须收齐普通 ether、lava、Withered 等真实 Lua 和原生声明、通用缺模组/旧 bag 护栏、撤权后的双拒读与独立闭档证据；任何失败不推定产量、全 ATM10 或 .268 兼容性。
