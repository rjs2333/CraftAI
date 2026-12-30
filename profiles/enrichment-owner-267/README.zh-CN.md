# ourscraft 富集室定位与配方复查：历史 .267 只读试装

本目录只复刻**已经验收并交付的独立 .267 试装**，仍使用当时的名称 CraftAI，不改变主线 .268 构建。GitHub 实机 [50671452867](https://github.com/rjs2333/CraftAI/actions/runs/50671452867) 验证了正式原生入口、真实主人确认、5 次真实 Lua（2 次配方／3 次拒绝）、提前按 F7 撤权和正常保存。独立无 Key 实测 [50704509730](https://github.com/rjs2333/CraftAI/actions/runs/50704509730) 在同一新档中，初读、再次回查、同 ID 换料后回查各用 1 次工具调用；有换料、F7、保存证据，0 次真实模型调用，**不证明模型会自行找配方或能节省步骤**。

只适用于 Minecraft 1.21.1、NeoForge **21.1.267**、MineAI/Numen **0.1.4**、Mekanism **10.7.19.85**。不用于 ATM10 8.7 的 .268 或正式存档；不与其他版本的 ourscraft 混装（同模组 ID）。包中没有密钥、游戏文件或测试世界。

## 安装、授权和回滚

1. 新建符合上述版本的隔离单机实例和新档，备份该实例的 `mods`。用本页末尾唯一的 .267 JAR 替换同 ID 的旧 CraftAI，只留一份，保持 LAN 关闭。
2. 默认不启用。要试读，仅为该实例加 JVM 参数：

   ```text
   -Dcraftai.learning.enrichment.lua=true -Dcraftai.learning.enrichment.owner_input=true
   ```

   参数只是开放入口，不会自动授权。主人与自己拥有的唯一 MineAI 同伴都站在同一台**有电、输入输出槽均空的原生富集室**可见且眼点距方块中心 5 格内，同伴包里备一份铁矿或铁粒。主人将准星指向该机台，按 **Ctrl+Shift+F8**，在游戏原生确认框核对后选择「是」；Esc 或「否」不会授权。
3. 在正常 MineAI Lua 分次执行 `workshop.enrichment_locator.read(x,y,z)`、`workshop.enrichment_locator.recall()`。只短时记位置，每次使用当前原生配方，不开工、不投料、不改机台。条件不满足会拒读，而不是拿旧位置或旧配方凑数。
4. **Ctrl+Shift+F7** 可立即撤权；约 30 秒自动到期，离开世界、换同伴或不再满足当前许可也会失效。回滚时正常退出测试实例，删掉两个 JVM 参数，拿掉试装 JAR，恢复备份的旧 CraftAI；不要迁移这份测试世界到正式实例。

## 从 Git 源码离线复建

用完整 Git 克隆（普通克隆即可；浅克隆先 `git fetch --no-tags origin f27fabd71c34bed4b0c867e3eb8d7326d34392d5`），推荐 Linux、JDK 21 和 Python 3.12。构建抽取已合入 #9 的固定 Git 提交与固定源码树，只叠加本目录的 7 个定位核心类、2 行注册、3 个 Mek 客户端类和回归；**不读当前主分支的 `check`、`src`、`resources` 或依赖锁**。不使用临时见证、一次性工作流或存档。构建产物与普通产物分开，根目录照原样运转。

- **先准备输入（单独的可联网步骤）**：把 `/path/to/inputs` 换成一个已创建的绝对空目录，执行 `python3 profiles/enrichment-owner-267/build.py prepare-inputs /path/to/inputs`。使用 Mojang、NeoForge 和 MineAI 官方发布并检查 17 个固定编译输入；不启动游戏、不登录、不使用凭据。
- **复用测试依赖**：`--maven` 是 Maven Artifact 3.8.5；`--test-runtime` 指向正式 .267 安装后的 `mc/libraries`，由固定原生总线回归使用（Log4j、ASM、TypeTools，精确相对路径和 SHA 见 [测试依赖锁](overlay/profiles/enrichment-owner-267/build_profile.py) 中的 `TEST_RUNTIME`）。官方 NeoForge 安装器通常可一次生成这些 Maven 路径；若有缺项，按该相对路径从 Mojang `libraries.minecraft.net` 或 NeoForge 官方 Maven 补齐，**必须命中锁**，不要混用新版日志/ASM。Mek 必须使用官方 `Mekanism-1.21.1-10.7.19.85.jar`，详细哈希同样在该锁定构建脚本。
- **离线构建与回归**：替换路径，输出目录先创建、同名文件事先不存在。

  ```bash
  python3 profiles/enrichment-owner-267/build.py build \
    --inputs /path/to/inputs \
    --mek /path/to/Mekanism-1.21.1-10.7.19.85.jar \
    --maven /path/to/maven-artifact-3.8.5.jar \
    --test-runtime /path/to/inputs/mc/libraries \
    --output /path/to/output/craftai-worksite-observer-0.2.1-flint-trial-enrichment-owner-267.jar
  ```

只有普通与发布 profile 回归全通过、基础 JAR 和最终产品都与验收字节一致时，脚本才写出试装 JAR。最终 SHA-256 必须是 `c637f27e0b0fdffb6b0da6832c3c396389a78ae3e37010d147b787cefd8ab079`（与已交压缩包的 JAR 相同）。Python/zlib 版本差异可能影响压缩字节，不应放宽这道门。版权及第三方许可从固定 #9 的 `NOTICE.md` 和 `licenses/mineai/` 取用，仓库不额外存放第三方 JAR。
