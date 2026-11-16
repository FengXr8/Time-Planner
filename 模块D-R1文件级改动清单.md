# 模块 D - R1 文件级改动清单

> 状态：**等用户过目**。过目后按此清单落地代码（遵守"AI 不直接写业务代码"口径，仅产出代码片段与接入点）。
> 依据：设计方案 v2.4（§13 全部 10 项已确认）。
> 编写日期：2026-11-13。

---

## 0. 改动总览

| 类别 | 新增文件 | 修改文件 | 备注 |
|------|---------|---------|------|
| DDL & 种子 | 4 | 0 | 纯新增 SQL |
| Java 后端 | 7 | 9 | 新代码全在 `com.timeplanner.plan.chat.*` |
| 前端 Vue | 4 | 4 | 新卡片 + 适配 |
| 测试 | 7 | 0 | ≥ 14 用例 |
| **合计** | **22** | **13** | |

**不在 R1 做的文件**（移至 R3）：
- AssessBySubjectCard.vue
- CHAT_ASSESS_PARSED 提示词
- baseLevel JSON schema 改动
- bySubject/weakness/passedExams 相关全部代码

---

## 1. DDL & 种子（纯新增，接入点白名单单独提交）

### 1.1 新增 `schema_exam_type_config.sql`
路径：`time-planner/src/main/resources/db/schema_exam_type_config.sql`

内容：建 `exam_type_config` 表（字段定义见方案 §4.1），字段含 `subject_suggestion`（非 `subject_template`）。

### 1.2 新增 `seed_exam_type_config.sql`
路径：`time-planner/src/main/resources/db/seed_exam_type_config.sql`

11 条种子：POSTGRAD_DEFAULT / CIVIL_NATIONAL / CIVIL_PROVINCIAL / CIVIL_SELECTION / CERT_TEACHER / CET_4 / CET_6 / PSC / NCRE_2 / SOFT_TESTER / LEGAL_EXAM。

所有 `subject_suggestion` 内容附"仅供参考，请以官方公告为准"标注。

### 1.3 新增 `seed_prompt_chat_route_v2.sql`
路径：`time-planner/src/main/resources/db/seed_prompt_chat_route_v2.sql`

3 条新提示词（v2.4 收缩后，CHAT_ASSESS_PARSED 移至 R3）：
- `CHAT_GOAL_TYPE_SUGGEST`（自由文本 fallback 分类建议）
- `CHAT_GOAL_DETAIL_V2`（仅抽详情，不推断科目；version=2）
- `CHAT_EXAM_PROFILE_ASK`（字段追问）

### 1.4 新增 `migrate_plan_chat_session_add_exam_profile.sql`
路径：`time-planner/src/main/resources/db/migrate_plan_chat_session_add_exam_profile.sql`

```sql
ALTER TABLE plan_chat_session
  ADD COLUMN exam_profile_json JSON COMMENT 'EXAM_PROFILE 收集结果';
```

**不加 goal_type 字段**——已有 slot `goalType` 在 slots JSON 内。

---

## 2. Java 后端（新增 7 文件 + 修改 9 文件）

### 2.1 新增 Java 文件

#### `GoalType.java`
路径：`com/timeplanner/plan/chat/enums/GoalType.java`

枚举：POSTGRAD / CIVIL / CERT / OTHER + 旧值 EXAM / SKILL 兼容读取。
方法：
- `toPlanGoalType()`：唯一转换函数，POSTGRAD/CIVIL/CERT → EXAM，OTHER → SKILL，旧值 EXAM/SKILL 直通。
- `parse(String)`：未知值拒绝（返回 null 或抛 400）。

#### `ExamProfile.java`
路径：`com/timeplanner/plan/chat/dto/ExamProfile.java`

DTO：fields Map + subjects List + sourceSummary。

#### `ExamSubject.java`
路径：`com/timeplanner/plan/chat/dto/ExamSubject.java`

DTO：code / name / sourceUrl / sourceTitle / queriedAt / sourceStatus / accepted。

#### `ExamTypeService.java`
路径：`com/timeplanner/plan/chat/service/ExamTypeService.java`

读 exam_type_config、教资学段→科目映射、字段定义查询。

#### `ExamProfileService.java`
路径：`com/timeplanner/plan/chat/service/ExamProfileService.java`

写入/读取 exam_profile_json、按目标类型路由字段收集、subjects 投影到 slots。

#### `GoalTypeSuggestService.java`
路径：`com/timeplanner/plan/chat/service/GoalTypeSuggestService.java`

自由文本 fallback 时的 LLM 调用（调 CHAT_GOAL_TYPE_SUGGEST 提示词）。

#### `ExamProfileHandler.java`
路径：`com/timeplanner/plan/chat/stage/handler/ExamProfileHandler.java`

implements StageHandler，stage() 返回 ChatStage.EXAM_PROFILE。
按 goalType 分支：POSTGRAD 走字段收集 + 手动输入科目；CIVIL/CERT 走 exam_type_config 提示 + 手动确认；OTHER 不进此阶段。

### 2.2 修改 Java 文件

#### `ChatStage.java`
加枚举值 `EXAM_PROFILE`（在 SUBJECT_INFER 和 SUBJECT_CONFIRM 之间）。

#### `PlanChatStateMachine.java`
改两行 FORWARD：
```java
FORWARD.put(GOAL_DETAIL, EnumSet.of(ChatStage.EXAM_PROFILE, ChatStage.SUBJECT_CONFIRM));
FORWARD.put(EXAM_PROFILE, EnumSet.of(ChatStage.SUBJECT_CONFIRM));
```
其余行不动。

#### `GoalTypeHandler.java`
替换 RULES 为四类关键词（POSTGRAD/CIVIL/CERT/OTHER）；加否定/并列升级逻辑；关键词命中走识别确认卡不直接落库；`putGoalType` 删除"非 SKILL 即 EXAM"静默归一。

#### `GoalDetailHandler.java`
加 goalType 分流：OTHER 走旧 `inferSubjects` 路径；POSTGRAD/CIVIL/CERT 改 `turn.stage(ChatStage.EXAM_PROFILE)`。editing 分支保留。

#### `AssessHandler.java`
**v2.4 收缩**：仅加"跳过"分支（用户输入含"不确定/跳过/skip/不清楚" → slots.baseLevel 保持 null，流转 MATERIAL）。不做 BY_SUBJECT。StageTexts 加 `ASSESS_SKIPPED` 文案。

#### `ChatSlotCodec.java`
GOAL_TYPE 允许值集更新（新四类写入 + 旧值 EXAM/SKILL 读取兼容）。~~BASE_LEVEL 允许 JSON 写法~~（移至 R3）。`validateRequiredSlots` 扩展 exam_profile_json ↔ subjects 投影一致性校验（§3.5）。

#### `ChatConfirmOps.java`
加 opKind：SET_GOAL_TYPE（白名单升级为新四类）、SET_EXAM_FIELD、ACCEPT_EXAM_SUBJECTS（含投影写入）、EDIT_EXAM_SUBJECTS、REJECT_EXAM_SUBJECTS。

#### `PlanChatGenerateService.java`
createPlan 的 goalType 落库改走 `GoalType.parse(...).toPlanGoalType()` 显式映射（§3.4）。**新增 null→ZERO 投影**：若 `slots.baseLevel == null` → 显式写 `plan.base_level = "ZERO"`。

#### `ChatViews.java`
加 GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST / EXAM_PROFILE_INPUT / EXAM_PROFILE_CONFIRM 四种新 view.kind 构造方法。（~~ASSESS_BY_SUBJECT~~ 移至 R3。）

#### `StageTexts.java`
加新文案常量：examProfileAsk / examProfileManual / examProfileConfirmCard / goalTypeSuggest / assessSkipped / "未经官方核验"固定标注文案。

---

## 3. 前端（新增 4 Vue + 修改 4 JS/Vue）

### 3.1 新增 Vue 组件

#### `GoalTypeChoiceCard.vue`
路径：`time-planner-web/src/views/plan/chat/GoalTypeChoiceCard.vue`

4 个大卡片：考研 / 考公 / 资格证书 / 其他。点击发 `SET_GOAL_TYPE`。

#### `GoalTypeSuggestCard.vue`
路径：`time-planner-web/src/views/plan/chat/GoalTypeSuggestCard.vue`

展示 1~3 个候选分类（含 confidence + reason），用户点选确认。

#### `ExamProfileInputCard.vue`
路径：`time-planner-web/src/views/plan/chat/ExamProfileInputCard.vue`

动态字段表（按 goalType 从 exam_type_config.required_fields 渲染）+ 科目手动输入区。

#### `ExamProfileConfirmCard.vue`
路径：`time-planner-web/src/views/plan/chat/ExamProfileConfirmCard.vue`

展示科目列表 + "未经官方核验"固定标注 + 操作按钮：[确认使用] / [修改] / [取消]。R1 无 sourceUrl，显示"手动输入"标注。

### 3.2 修改前端文件

#### `planChat.js`
加 exam profile 确认 API（SET_EXAM_FIELD / ACCEPT_EXAM_SUBJECTS / EDIT_EXAM_SUBJECTS / REJECT_EXAM_SUBJECTS）+ goal type suggest API。

#### `chatSessionCore.js`
处理新 view.kind：GOAL_TYPE_CHOICE / GOAL_TYPE_SUGGEST / EXAM_PROFILE_INPUT / EXAM_PROFILE_CONFIRM。

#### `chatText.js`
normalizeView 加新 kind 的 fallback 到 QUESTION。

#### `StageControl.vue`
路由新 opKind 到对应 handler。

---

## 4. 测试（新增 7 文件，≥ 14 用例）

#### `GoalTypeHandlerTest.java`
纯肯定命中 / 否定句升级 / 并列句升级 / 未命中 fallback 四组。

#### `GoalTypeSuggestServiceTest.java`
LLM 候选分类解析 + confidence < 0.6 强制二次确认。

#### `GoalTypeMappingTest.java`
toPlanGoalType 全枚举映射（POSTGRAD/CIVIL/CERT→EXAM, OTHER→SKILL）+ 旧值兜底直通 + 未知值 400。

#### `ExamProfileHandlerTest.java`
POSTGRAD 字段收集 + 手动输入科目 + ACCEPT→SUBJECT_CONFIRM 流转。

#### `ExamProfileServiceTest.java`
exam_profile_json 写入/读取 + subjects 投影到 slots。

#### `SlotProjectionConsistencyTest.java`
validateRequiredSlots 投影一致性：一致通过 / 不一致拦截 / 无 exam_profile_json 的旧会话不受影响。

#### `BaseLevelProjectionTest.java`
v2.4 收缩版：明确 overall→同值单值 / null→系统默认 ZERO 且槽位仍为 null / 旧单值会话直通 / RULE 路径不宣称消费 baseLevel。

#### `LegacySessionRegressionTest.java`
旧 EXAM/SKILL 会话恢复→生成 plan.goalType 同轨；旧 baseLevel 单值会话恢复→ASSESS 复读→生成。

#### `AssessHandlerSkipTest.java`
v2.4 收缩版：仅验证"不确定/跳过"分支落 null + SUMMARY 系统默认文案。

---

## 5. 提交策略（遵守改动边界）

| 提交批次 | 内容 | 性质 |
|---------|------|------|
| C1 | 4 份 DDL & 种子 SQL | 接入点白名单 |
| C2 | 后端新增 7 文件（GoalType/DTO/Service/Handler） | 纯新增 |
| C3 | 后端修改 9 文件（ChatStage/StateMachine/Handler/Codec/Ops/Views/Texts/GenerateService） | 接入点修改 |
| C4 | 前端新增 4 Vue + 修改 4 JS/Vue | 纯新增 + 接入点 |
| C5 | 测试 7+ 文件 | 纯新增 |

**不动文件**：AuthController / JwtUtil / CryptoConfig / PermissionInterceptor / RbacService 及登录注册前端（认证与 RBAC 已验证代码禁改）。

---

## 6. 落地顺序（建议）

1. C1 DDL & 种子 → 手动执行 SQL 验证表建好、种子入库。
2. C2 后端新增文件 → 编译通过。
3. C3 后端修改文件 → 编译通过 + `mvn test` 旧 195 全绿（回归零退化）。
4. C5 测试文件 → `mvn test` 新增 14+ 全绿。
5. C4 前端 → `VITE_PLAN_CHAT_MOCK=true` 走 mock 验证 4 卡片 + 流转。
6. `VITE_PLAN_CHAT_MOCK=false` 真链路冒烟：四类卡片 → 考研 EXAM_PROFILE 手动输入 → SUBJECT_CONFIRM → 走完旧链 → 生成。
7. 旧会话回归：goalType=EXAM/SKILL 旧会话恢复 → 走完剩余阶段 → 生成成功。

---

## 7. 验收检查清单

- [ ] `mvn test` 全绿（195 + 14+ ≈ 209+）。
- [ ] 新会话：点四类卡片 → 考研走 EXAM_PROFILE 手动输入科目 → 进 SUBJECT_CONFIRM → 走完旧链 → SUMMARY_CONFIRM 确认后才触发生成；落库 `study_plan.goal_type` 为 EXAM。
- [ ] 投影一致性：人为构造 exam_profile_json 与 subjects 不一致 → SUMMARY_CONFIRM 拦截并回退 SUBJECT_CONFIRM。
- [ ] goalType 未知值 → 400，不落库。
- [ ] 自由文本未命中 → LLM 候选 → 用户确认 → 进 GOAL_DETAIL。
- [ ] 否定句"我不考研，想学吉他" → 升级走 LLM 候选。
- [ ] 并列句"考研和吉他都想学" → 升级走 LLM 候选。
- [ ] 旧 EXAM/SKILL 会话端到端回归 → 生成 plan.goalType 与改造前同轨。
- [ ] 旧 baseLevel 单值会话端到端回归 → ASSESS 复读 → 生成成功。
- [ ] ASSESS"跳过"：slots.baseLevel=null → plan.base_level=ZERO → SUMMARY 显示系统默认文案。
- [ ] 证书分支以教资为完整样例验收；其余证书按"配置就绪、演示提示"验收。
- [ ] 不联网情况下，考研分支走用户手动输入科目兜底可完成。

---

**等用户过目此清单。确认后按 C1→C5 顺序落地，每批次完成后报告编译/测试状态。**