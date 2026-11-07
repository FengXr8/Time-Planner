# 模块E 复习生成功能移除 — 存量数据清理 SQL

> 背景：2026-11-03 确认彻底移除艾宾浩斯复习生成（代码已删，DB 列保留）。
> 生成器删除后，库里已有的 `is_review=1` 任务行与 daily_task 投影会成为孤儿数据
> （不再有代码创建/复活/统计它们）。本脚本一次性清理存量，**执行前请备份**。

## 执行前确认

```sql
-- 看有多少存量复习任务与投影
SELECT COUNT(*) FROM plan_task WHERE is_review = 1;
SELECT COUNT(*) FROM daily_task d
  JOIN plan_task p ON p.id = d.plan_task_id
 WHERE p.is_review = 1 AND d.deleted = 0;
```

## 清理脚本（可重复执行）

```sql
USE time_planner;
START TRANSACTION;

-- 1) 逻辑删除复习任务的 daily_task 投影（保守：逻辑删，不物理删）
UPDATE daily_task d
  JOIN plan_task p ON p.id = d.plan_task_id
   SET d.deleted = 1, d.updated_at = NOW()
 WHERE p.is_review = 1 AND d.deleted = 0;

-- 2) 复习任务行置 ARCHIVED（保留行以备审计；若想物理删见下方可选语句）
UPDATE plan_task
   SET status = 'ARCHIVED', updated_at = NOW()
 WHERE is_review = 1 AND status <> 'ARCHIVED';

COMMIT;
```

## 可选：物理删除（更彻底，不可逆）

```sql
-- 物理删除复习任务的投影行
DELETE d FROM daily_task d
  JOIN plan_task p ON p.id = d.plan_task_id
 WHERE p.is_review = 1;

-- 物理删除复习任务行
DELETE FROM plan_task WHERE is_review = 1;
```

## 说明

- `is_review` / `review_of_task_id` / `review_round` 三列**保留**在 plan_task 表中
  （属模块 D DDL，不再改表结构；所有代码引用已移除，列值恒为默认 0/NULL）。
- 执行脚本 1（逻辑删 + ARCHIVED）即可保证界面不再出现复习任务，风险最低。
- 若数据库尚未执行过模块 E 下发（无 is_review=1 数据），脚本执行 0 行，无副作用。
