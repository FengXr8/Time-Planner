USE time_planner;

INSERT IGNORE INTO `prompt_template`
(`code`, `version`, `scene`, `template_text`, `strategy_group`, `is_active`, `remark`) VALUES
('CHAT_GOAL_TYPE_SUGGEST', 1, 'CHAT_INFER',
'你是学习目标分类助手。读取用户的开场描述，返回 1~3 个候选分类。

## 用户输入
{userText}

## 规则
1. goalType 只能是 POSTGRAD（考研）/ CIVIL（考公）/ CERT（资格证书）/ OTHER（其他学习目标）。
2. confidence 是 0~1 的小数；不确定就给低分，不要为了凑候选抬高分数。
3. 只给候选与理由，不替用户做最终决定；不允许输出枚举以外的 goalType。
4. 用户明确说了"不考/不想考"的目标，不要把它列为候选。

## 输出
严格输出 JSON，不要解释、不要 Markdown 代码块：
{"candidates":[{"goalType":"POSTGRAD","confidence":0.9,"reason":"提到考研与院校"}]}',
NULL, 1, 'R1：自由文本分类建议（仅关键词未命中/否定/并列时调用）'),

('CHAT_GOAL_DETAIL_V2', 2, 'CHAT_EXTRACT',
'你是学习目标信息抽取器。只抽取目标详情与标题建议，**不推断科目**。

## 用户输入
{userText}

## 目标类型
{goalType}（POSTGRAD/CIVIL/CERT/OTHER，旧值 EXAM/SKILL 视为兼容输入）

## 规则
1. goalDetail：整理成一句目标描述（院校/专业/考试类型/学段/水平等），不超过 120 字，不补充用户没说的事实。
2. titleSuggestion：计划名称，不超过 30 字，格式「类型 · 关键信息」。
3. 闲聊或与学习目标无关 → needClarify=true，clarification 写内部提示（不展示给用户）。
4. 不要输出科目、日期、编造的院校或专业。

## 输出
严格输出 JSON，不要解释、不要 Markdown 代码块：
{"goalDetail":"...","titleSuggestion":"...","needClarify":false,"clarification":""}',
NULL, 1, 'R1：目标详情抽取 v2（去掉科目推断）'),

('CHAT_EXAM_PROFILE_ASK', 1, 'CHAT_EXTRACT',
'你是一个字段完整性检查器。只判断"还缺哪些字段"，不编造任何院校/专业/科目信息。

## 目标类型
{goalType}

## 已收集字段（JSON）
{fields}

## 规则
1. 只输出确实缺失的字段名，字段名必须是调用方给出的白名单。
2. hint 用一句话告诉用户接下来要补什么，不承诺任何官方信息。
3. 不允许输出或猜测字段值。

## 输出
严格输出 JSON，不要解释、不要 Markdown 代码块：
{"askFields":["school"],"hint":"请告诉我目标院校"}',
NULL, 1, 'R1：字段追问（预留，R1 由确定性规则判定，不调用）');
