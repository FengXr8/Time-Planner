# 模块 B（W6 收口）实现与验收报告

> 日期：2026-11-06 · 范围：路线图 W6「分类 + 时间块后端 CRUD + 后端重叠二次校验」
> 结论：**W6 已全部收口**——146 单测 0 失败 + 种子 SQL 已执行核验 + 17 步真实 HTTP 冒烟全过。

## 1. 摸底结论：主体早已落地

W6 排期时（10-30 路线图）以为时间块是零基础，实际核查发现模块 B 后端已于 **10-30 提交**（`a7645dc feat(module-b)` + `27c990e feat(time-block)`），包括：

| 组件 | 文件 | 要点 |
|---|---|---|
| 分类 CRUD | CategoryController/Service/Entity/Mapper/DTO | 用户私有；首次访问自动预置 8 分类；重名 1003；被引用删除保护 1005；越权 1006 |
| 时间块 CRUD | TimeBlockController/Service/Entity/Mapper/DTO | 1 分钟粒度；**跨天自动按天拆分**；**后端重叠二次校验 1004**；补记 source=task:{id} 且不得晚于当前时刻；修改不支持跨天 1007 |
| DDL | db/schema_module_b.sql | category + time_block 两表，幂等可重复执行 |
| 前端 api 封装 | api/category.js、api/timeBlock.js | W7 时间轴 UI 直接可用 |

## 2. 本次收口改动（全部在白名单内）

| # | 文件 | 类型 | 内容 |
|---|---|---|---|
| 1 | `src/test/java/com/timeplanner/service/TimeBlockServiceTest.java` | 纯新增 | 16 用例：同日/跨天创建、重叠 1004（含跨天第二段重叠）、时间倒挂 1001、跨度超限 1001、补记未来 1001、补记 source 关联、修改（含排除自身/跨天 1007/重叠 1004）、删除越权 1006、单日概览聚合（含已删除分类兜底） |
| 2 | `src/test/java/com/timeplanner/service/CategoryServiceTest.java` | 纯新增 | 10 用例：自动预置 8 分类、有数据不预置、重名 1003、缺省色/排序/scope/isStudy、修改排除自身重名、部分字段更新、越权 1006、被引用 1005、删除成功 |
| 3 | `db/schema_basic_permissions.sql` | 一行修正 | 权限码 INSERT 清单补 `('category:edit', '维护时间分类', ...)`——原文件授权语句引用了该码但码清单缺失，JOIN 不上永远插不进（死路径）；CategoryController 三个写接口全依赖此码 |
| 4 | `_w6_smoke.py`（仓库根） | 新增脚本 | 17 步真实 HTTP 冒烟（见 §5） |

**未动任何业务代码**（TimeBlockService/CategoryService/Controller/Entity 零改动）。

## 3. 测试验证

- 首轮：26 用例 25 过 1 败——失败项是我测试注释的错误认知（跨天第二段重叠时第一段在 Mockito 层面已 insert，`@Transactional` 回滚是真实数据库语义），已修正断言为「第一段插入、第二段绝不落库」。
- 终轮全量 `mvn test`：**BUILD SUCCESS，146 用例 0 失败 1 跳过**（跳过项为既有 LlmBatchRunnerTest）。对比 11-04 基线 120 用例，新增 26。

## 4. DoD 对照与口径说明

| W6 DoD | 实际 | 状态 |
|---|---|---|
| time_block 落库 | DDL 已备；单测覆盖落库字段 | ✅（表结构在库状态待冒烟确认） |
| 重叠请求返回 409 | HTTP 200 + 业务码 **1004**（GlobalExceptionHandler 统一 Result 包装，前端拦截器按 code 分发；与《模块C-接口文档》"1004 时段重叠"口径一致） | ✅ 按业务码口径解释为「重叠请求被明确拒绝」。不改为真 HTTP 409，避免破坏全基础盘统一风格（模块 D 对话层是唯一特例，走 ChatApiException） |

## 5. 环境验收（2026-11-06 14:00 执行完毕）

**种子 SQL 执行与核验**：
- `schema_basic_permissions.sql` 已在 3307 库执行（幂等）。
- `permission` 表确认含 `category:view` + `category:edit`（新插中文名 CHAR_LENGTH=6，数据无乱码）。
- ROLE_USER 授权 10 码（category:view/edit、plan:create/view/edit、stats:view、task:view/edit、timeblock:view/edit）；ROLE_ADMIN 13 码（另含 llm:config、user:edit、user:list）。
- `time_block`、`category` 两表确认在库。

**端到端冒烟**（`_w6_smoke.py`，真实 HTTP，**17/17 PASS**）：

| # | 验收点 | 结果 |
|---|---|---|
| 0-1 | ping；新用户注册即持有 category:edit + timeblock:edit（10 权限） | PASS |
| 2-3 | 首次访问自动预置 8 分类，含「学习」 | PASS |
| 4-6 | 新建分类返回 id；同名拒绝 1003；修改成功 | PASS |
| 7 | 新建同日时间块 90 分钟，落库字段正确 | PASS |
| **8** | **重叠请求被拒（W6 DoD）：业务码 1004 + 冲突时段提示** | **PASS** |
| 9 | 跨天 23:30-01:00 自动拆分 2 行（30+60 分钟，blockDate 各归各天） | PASS |
| 10-11 | 时间倒挂 1001；补记未来时间 1001 | PASS |
| 12-13 | 修改时间块（排除自身重叠）；单日概览聚合 total=150/count=2 | PASS |
| 14-15 | 跨用户修改拒绝 1006；被引用分类删除拒绝 1005 | PASS |
| 16-17 | 删除时间块/未引用分类成功 | PASS |

冒烟脚本两轮修正记录：首轮 13/17，4 个失败均为脚本自身断言错误（成功码约定是 `code:0` 而非 200；ping 文案为 "pong, time-planner is alive"），非产品缺陷；修正后二轮 17/17。

## 6. 遗留与关联

- `category:edit` 种子死路径已修复并入库执行；RBAC 补全包 Q1（category:edit 下放 ROLE_USER）随之落地，其余 Q2~Q4 仍在待确认清单。
- W7 时间轴 UI 的后端依赖全部就绪（CRUD + summary + listByRange，均已验证）。
- 后端 8080 由本轮冒烟拉起仍在运行（java -jar --server.port=8080）；工作区累积的未提交改动（模块 B/C/D/E 混合 + 本轮 4 文件）需按约定分拆提交。
