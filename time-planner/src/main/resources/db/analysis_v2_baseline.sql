-- 模块 D v2 收尾：30 用例 v2 基线统计 SQL（只读，可直接复现论文实验数据）
-- 数据范围：title 以「V2基线 」开头的本批计划（EXAM 教资 15 + SKILL 15）
-- 口径：与 v1 基线（LlmBatchRunnerTest）一致 —— 首发按 plan_id 去重、排除退避重试中间记录
USE time_planner;

-- ① 终态总览：DRAFT 可用 / FAILED / LLM 与 RULE 来源分布
SELECT status,
       generator,
       COUNT(*) AS plans
  FROM study_plan
 WHERE title LIKE 'V2基线 %' AND deleted = 0
 GROUP BY status, generator
 ORDER BY status, generator;

-- ② 一次解析成功率（首发）：每计划取 retry_count 最小且非退避的记录
WITH first_log AS (
    SELECT l.*,
           ROW_NUMBER() OVER (PARTITION BY l.plan_id ORDER BY l.retry_count ASC, l.id ASC) AS rn
      FROM llm_call_log l
      JOIN study_plan p ON p.id = l.plan_id
     WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0
       AND (l.error_msg IS NULL OR l.error_msg NOT LIKE '调用失败(退避重试%')
)
SELECT COUNT(*) AS first_attempts,
       SUM(parse_success = 1) AS first_success,
       ROUND(100.0 * SUM(parse_success = 1) / COUNT(*), 1) AS first_success_pct
  FROM first_log
 WHERE rn = 1;

-- ③ 最终来源分布（LLM / LLM_RETRY / RULE_FALLBACK）
SELECT l.final_source, COUNT(DISTINCT l.plan_id) AS plans, COUNT(*) AS calls
  FROM llm_call_log l
  JOIN study_plan p ON p.id = l.plan_id
 WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0
 GROUP BY l.final_source;

-- ④ 耗时分布：LLM 调用级 latency P50/P95（毫秒）
WITH lat AS (
    SELECT l.latency_ms,
           ROW_NUMBER() OVER (ORDER BY l.latency_ms) AS rn,
           COUNT(*) OVER () AS cnt
      FROM llm_call_log l
      JOIN study_plan p ON p.id = l.plan_id
     WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0 AND l.latency_ms IS NOT NULL
)
SELECT ROUND(AVG(latency_ms)) AS avg_ms,
       MAX(CASE WHEN rn = CEILING(cnt * 0.50) THEN latency_ms END) AS p50_ms,
       MAX(CASE WHEN rn = CEILING(cnt * 0.95) THEN latency_ms END) AS p95_ms,
       MAX(latency_ms) AS max_ms
  FROM lat;

-- ⑤ token 消耗（仅 LLM 真实调用，不含 RULE_FALLBACK 占位行）
SELECT COUNT(*) AS llm_calls,
       ROUND(AVG(l.prompt_tokens)) AS avg_prompt_tokens,
       ROUND(AVG(l.completion_tokens)) AS avg_completion_tokens,
       SUM(l.prompt_tokens) AS total_prompt,
       SUM(l.completion_tokens) AS total_completion
  FROM llm_call_log l
  JOIN study_plan p ON p.id = l.plan_id
 WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0
   AND l.final_source <> 'RULE_FALLBACK';

-- ⑥ RULE 降级触发原因（error_msg 归类）
SELECT l.error_msg, COUNT(*) AS times, COUNT(DISTINCT l.plan_id) AS plans
  FROM llm_call_log l
  JOIN study_plan p ON p.id = l.plan_id
 WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0
   AND l.final_source = 'RULE_FALLBACK'
 GROUP BY l.error_msg;

-- ⑦ 逐用例明细：任务数 / taskType 标注数 / 模板版本 / 终态
SELECT p.id, p.title, p.goal_type AS scene, p.status, p.generator,
       (SELECT COUNT(*) FROM plan_task t WHERE t.plan_id = p.id) AS tasks,
       (SELECT COUNT(*) FROM plan_task t WHERE t.plan_id = p.id AND t.task_type IS NOT NULL) AS typed_tasks,
       (SELECT CONCAT(pt.code, ' v', pt.version)
          FROM llm_call_log l JOIN prompt_template pt ON pt.id = l.template_id
         WHERE l.plan_id = p.id LIMIT 1) AS template
  FROM study_plan p
 WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0
 ORDER BY p.id;

-- ⑧ 失败/降级用例逐条原因
SELECT p.id, p.title, p.status, p.generator, l.retry_count, l.parse_success, l.final_source, l.error_msg
  FROM study_plan p
  LEFT JOIN llm_call_log l ON l.plan_id = p.id
 WHERE p.title LIKE 'V2基线 %' AND p.deleted = 0
   AND (p.status = 'FAILED' OR p.generator = 'RULE')
 ORDER BY p.id, l.id;
