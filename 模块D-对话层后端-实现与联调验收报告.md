# 模块 D 对话层后端 · 实现与联调验收报告

> 依据《模块D-对话壳B1-实现方案.md》v1.4 落地；前端已于 2026-11-04 18:42 完成，本次只做后端。
> 验收时间：2026-11-04 19:30　环境：Spring Boot 3.5.16 / Java 17 / MySQL 8.0.12(3307) / DeepSeek 真实调用

---

## 1. 交付范围

| 项 | 状态 | 说明 |
|---|---|---|
| 状态机 + 阶段处理器（11 态） | ✅ | 严格模板模式：LLM 只做受控理解，不控流程、不出话术 |
| 6 个 REST 端点 | ✅ | 复用 `plan:create` / `plan:view`，不新增权限码 |
| 会话/消息/教材三张表 + study_plan 迁移 | ✅ | 已在 3307 库执行并通过自检 |
| 提示词种子 3 条 | ✅ | 提示词不硬编码，走 `prompt_template` |
| 单测 42 例（4 个测试类） | ✅ | 全绿 |
| 全量回归 120 例 | ✅ | 120 通过 / 1 跳过（既有 `LlmBatchRunnerTest`） |
| 端到端冒烟（真实 HTTP + 真实 LLM） | ✅ | 见 §5 |
| 前端切换真实链路 | ⏳ | 置 `VITE_PLAN_CHAT_MOCK=false` 即可，组件层零改动 |

---

## 2. 代码结构（`com.timeplanner.plan.chat`，41 个文件）

```
chat/
├─ ChatSessionController.java     6 个端点，userId 一律取自 JWT
├─ PlanChatService.java           编排：建会话/文本轮/控件轮/生成/关闭/快照
├─ ChatCommitService.java         单事务原子提交（会话 CAS + 用户消息 + agent 消息）
├─ PlanChatGenerateService.java   生成幂等：uk_chat_session + attempt CAS + 20min 租约接管
├─ PlanChatStateMachine.java      前向迁移表 + status×stage 守卫
├─ ChatConfirmOps.java            9 个 opKind（SET_* / ACCEPT_DEADLINE / GOTO_SLOT）
├─ ChatSlotCodec.java             槽位编解码：_v 版本化、白名单、长度/枚举校验、必填顺序
├─ ChatDateParser.java            DEADLINE 阶段专用确定性解析（Asia/Shanghai）
├─ ChatViews.java                 阶段 → 控件闭集（与前端 FALLBACK_VIEW 同构）
├─ ChatApiException / ChatExceptionAdvice   真实 HTTP 409/404/400 + 快照 data
├─ stage/                         ChatStage / StageHandler / Registry / StageTexts / Turn
│   └─ handler/                   GoalType / GoalDetail / SubjectInfer / SubjectConfirm /
│                                 Deadline / Habit / Assess / Material / Summary
├─ llm/                           ChatLlmService + 3 个参与点 DTO
├─ dto/                           ChatSessionVO / ChatView / ChatOption / ChatPendingConfirm …
├─ entity/                        PlanChatSession / PlanChatMessage
└─ mapper/                        PlanChatSessionMapper（for update + casUpdate）/ MessageMapper
```

**分层口径**：控制器只解析请求与组装响应；`PlanChatService` 做编排但不依赖 HTTP 类型；阶段处理器只改 Turn 的槽位/阶段/话术，不碰数据库；落库统一由 `ChatCommitService` 一次事务完成。LLM 调用一律在事务外。

---

## 3. 数据库变更（`db/schema_plan_chat.sql`，幂等可重跑）

新建表：

| 表 | 用途 | 关键约束 |
|---|---|---|
| `plan_chat_session` | 会话 | `version` 乐观锁、`degrade_streak` / `degraded`、`msg_count`；`idx_user_status` |
| `plan_chat_message` | 消息（只追加） | `uk_session_client_msg(session_id, client_msg_id)` 幂等键 |
| `plan_material` | 教材（B2 预留） | 本期只建表不写入 |

`study_plan` 迁移（存储过程 + `information_schema` 预检，冲突直接 `SIGNAL` 中止）：

- `chat_session_id` BIGINT NULL + `uk_chat_session` UNIQUE（MySQL 唯一索引允许多个 NULL，表单通道零影响）
- `generation_attempt` INT NOT NULL DEFAULT 0（死任务接管 CAS 令牌）
- `generation_lease_until` DATETIME NULL（租约到期 20 分钟）

> ⚠️ 踩坑记录：唯一键的**重复值预检必须放在加列之后**。列不存在时 `SELECT ... WHERE chat_session_id IS NOT NULL` 会直接抛 1054，`IF NOT EXISTS` 分支救不了。脚本已按此顺序修正。

提示词种子：`CHAT_GOAL_DETAIL`(CHAT_EXTRACT) / `CHAT_SUBJECT_INFER`(CHAT_INFER) / `CHAT_HOURS_EXTRACT`(CHAT_EXTRACT)，均 `is_active=1`。

---

## 4. 接口契约（与前端 `planChat.js` 完全对齐）

| 方法 | 路径 | 关键行为 |
|---|---|---|
| POST | `/api/plan-chat/sessions` | OPEN 会话达 3 个 → **409** + 未结束会话列表 |
| GET | `/api/plan-chat/sessions/{id}` | 全量消息 + stage/slots/version/planId/**planStatus（联查实时）** |
| POST | `/api/plan-chat/sessions/{id}/messages` | `{content, clientMsgId}`；clientMsgId 重放直接返回当前快照 |
| POST | `/api/plan-chat/sessions/{id}/confirm` | `{opKind, payload, expectVersion}`；版本不符 → **409** + 快照 |
| POST | `/api/plan-chat/sessions/{id}/generate` | 幂等：同一会话永远同一个 planId，FAILED 可重试复用 |
| DELETE | `/api/plan-chat/sessions/{id}` | 置 CLOSED，数据不删；生成中允许 |

错误体统一 `{code, message, data}`，`data` 对 409 场景携带完整快照，前端 `error.response.status` 可直接判分支。

**前端待对齐的 P0/P1 项已全部闭环**：view 控件闭集（CHIPS / CHOICE_LIST / SUBJECT_EDITOR / DATE_PICKER / NUMBER / TEXTAREA / SUMMARY / NONE）、pendingConfirm、messages 恒返全量、`planStatus` 字段名、409 响应体结构。

> 说明：`view.opKind` 后端不下发。前端 `pickChip` 在 GOAL_TYPE 走 `SET_GOAL_TYPE`、`pickChoice` 在 ASSESS 走 `SET_BASE_LEVEL`，其余控件各自硬编码 opKind，故不依赖该字段；`multi=true` 的 CHIPS 后端从不产生，前端 `SET_MULTI_CHOICE` 为死路径。

---

## 5. 端到端冒烟记录（真实服务 + 真实 DeepSeek）

`_chat_smoke.py`：注册 → 登录 → 9 阶段收集 → 生成 → 恢复，全程真实 HTTP。

| # | 动作 | 结果 |
|---|---|---|
| 0 | `GET /api/auth/ping` | 200 `pong, time-planner is alive` |
| 1 | 注册 + 登录 | 10 个权限码，含 `plan:create` |
| 2 | 建会话 | `stage=GOAL_TYPE`，`view.control=CHIPS`，4 个选项 + placeholder |
| 3 | 发「我想考研」 | 关键词命中 EXAM → `GOAL_DETAIL`，`msgCount=1` |
| 4 | 同 `clientMsgId` 重放 | `msgCount` 仍为 1（幂等生效） |
| 5 | 发「华南师范大学学科教学（数学），目标 380 分，跨考」 | LLM 抽取：`title=升学 · 华南师大数学跨考380分`；→ `SUBJECT_CONFIRM` |
| 6 | `SET_SUBJECTS` 4 科 | → `DEADLINE` |
| 7 | 发「2027年6月20日」 | 确定性解析命中 → `pendingConfirm=DEADLINE`（卡「我理解为 2027年6月20日，请确认」） |
| 8 | `ACCEPT_DEADLINE` | → `HABIT`，回显「考试日期记为 2027年6月20日」 |
| 9 | 发「每天 2 小时左右」 | 换算为「每周 14 小时」→ `ASSESS` |
| 10 | `SET_BASE_LEVEL=BASIC` | → `MATERIAL`，回显「入门基础」 |
| 11 | `SKIP_MATERIAL` | → `SUMMARY_CONFIRM`，缺失项为空 |
| 12 | 用旧 version 再提交一次 | **HTTP 409** + 快照 `version=9`（CAS 契约生效） |
| 13 | `generate` | `planId=170`，`planStatus=GENERATING` |
| 14 | 轮询恢复 | `planStatus=DRAFT`，`generator=LLM`，**4 个阶段 / 75 个任务** |
| 15 | 重复 `generate` | 仍为 `planId=170`（未新建计划） |
| 16 | 连开 4 个会话 | `[200, 200, 200, 409]`（会话上限 3 生效） |
| 17 | `DELETE` 关闭 | `status=CLOSED` |

`llm_call_log` 落库核对：`CHAT_EXTRACT ×2`（目标详情、每周投入）、`CHAT_INFER ×1`（科目推断）、`EXAM ×1`（计划生成）。

---

## 6. 测试

| 测试类 | 用例 | 覆盖点 |
|---|---|---|
| `StageHandlerTest` | 16 | 日期全规则（含年末临界、无年份顺延、必须晚于今天）、每周投入换算与不静默 clamp、目标类型/基础水平映射、slots 版本化校验、科目清洗、内部标记不外泄 |
| `PlanChatStateMachineTest` | 4 | 前向路径、同阶段重试与摘要编辑、非法迁移拒绝、合法组合矩阵 |
| `ChatLlmServiceTest` | 6 | 参与点①② 降级链路与 JSON 解析（不联网） |
| `ChatSessionConcurrencyTest` | 16 | clientMsgId 幂等重放、CAS 冲突、生成分支矩阵（含 DRAFT 幂等、FAILED 重试、租约丢失、缺槽位、日期过期、新建带 attempt/租约） |

`mvn test` 全量：**120 通过 / 1 跳过 / 0 失败**，无回归。

---

## 7. 切换到真实链路

```bash
# time-planner-web/.env.local
VITE_PLAN_CHAT_MOCK=false
```

后端启动（本机 JAVA_HOME 已失效，用 IDEA 自带 JBR）：

```powershell
java -jar target\time-planner-0.0.1-SNAPSHOT.jar --server.port=8080
```

> 本机坑：宿主环境会注入端口变量，Spring 会绑到 WorkBuddy 自己占用的 46864 直接启动失败，**必须显式 `--server.port=8080`**。

首次部署先执行 `db/schema_plan_chat.sql`（幂等，可重复跑）。

---

## 8. 遗留与建议

1. **`ChatLlmService` 提示词走库**：三条种子已入库，但服务读取是否命中缓存未做观测；建议在 30 例基线里补一条「模板变更后下一轮生效」的验证。
2. **生成线程池满**：当前 `TaskRejectedException` 直接置 FAILED，用户端看到的是「可重试」。压测前建议补一个队列长度指标写入 `llm_call_log`，便于论文第 5 章给数据。
3. **degraded 标记只置位不展示**：连续 2 轮 LLM 降级置 1，前端已有字段但未做角标；答辩演示时建议加一行提示，避免「抽取质量下降但用户无感」。
4. **`plan_material` 空表**：B2（PDF 解析）若砍掉，表可保留作为设计余地，论文里写成「为后续教材解析预留」。
5. 冒烟脚本 `_chat_smoke.py` 可复用于每次改动后的回归，注意它会注册随机账号，测试库需定期清理。
