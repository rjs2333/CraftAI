# 只读布局预演的一次性公开 QA 候选

**此分支只验证蓝图与只读边界，不重复跑 Powah 产量。** [Powah 实产对照 50642406038](https://github.com/rjs2333/CraftAI/actions/runs/50642406038) 的明线、地沟各做出 22 件是另一个已运行的现实结果，不是预演计算值，也不能替代本测试。

- 公开祖先：已公开的 [CraftAI PR #9](https://github.com/rjs2333/CraftAI/pull/9) 产品 `f27fabd71c34bed4b0c867e3eb8d7326d34392d5`。独立 QA 历史只加入最终审定的产品+见证源码，镜像 `0d46e0eab3635f0b8e1544e9de7300015dd26769` 与本地已审见证 `9590597ba69fdf27afcdb9a9a12c807996c14ef5` **完整 Git tree 完全相同**（`614e9a941a9cc66f6cca7531414571e8bb6aba65`），因此无需公开修复前的本地中间历史。依赖既有的 [原生共享薄客户端模板](https://github.com/rjs2333/CraftAI/commit/2c61f63c0780485088d82d171978eda1c210a643)，锁定公共 tree `cb801d9063727dab482f623a7e197bc6eaf438ee` 与八份源码散列。
- 唯一运行条件：`rjs2333/CraftAI` 的 `refs/heads/qa/layout-preview-one-world-live` **首次创建 push**，`attempt=1`、创建且非删除、before 是零、after 必须等于当前实际 checkout HEAD。YAML 先筛，脚本在安装客户端前检查真实事件文件和精确两层父提交，以及这次只新增 6 个 QA 文件。没有手动触发、第二次 push 或 rerun 通路；不删除重建绕一轮限制。
- GitHub job 仅 `contents: read`、不保存 checkout 凭据。运行只读并取回官方依赖到当次临时目录，建立一个新的单人创造超平坦档。没有模型 API、账号、正式存档、桌宠连接、密钥、局域网发布、artifact 上传、Actions 写权限或旧工作流修改。只有可信薄客户端验证，ARM/.268/完整整合包不认领。
- 公开日志只包括固定阶段、JAR SHA 和 4 个案名/状态。原始日志、内部路径、UUID、保存区域和回执不上传。以程序独立确认客户端正常关闭、同一伙伴保存、撤权、实际结构未变及锁释放为完成线。没有运行就保持「未实机验证」。

当前只生成待审源码，未推送、未启动。需要后续真实测试时，由根调度按已确认的新 ref 首次提交本 QA tip；不要更新正式分支。
