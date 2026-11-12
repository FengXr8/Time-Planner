# 模块E-执行情况排期明细-设计方案

> 2026-11-09 · 需求：学习计划列表点击「执行情况」时，除了统计数字，还要能看到计划的具体安排（每天排了什么任务）。
> 四项口径已与用户确认：**按日期分组时间线 / 新增只读排期接口 / 全部任务含状态 / 只读+跳转**。
> 分工口径：AI 出设计与代码片段，用户本人编码落地。

## 1. 现状与差距

- `StudyPlanView.vue` 列表「执行情况」按钮 → `progressDrawer` 抽屉，内挂 `PlanProgressCard.vue`；
- 卡片现有内容：完成率 + 五个统计数字（总任务/已下发/已完成/延期/待排）+ 一行「排期：首日～末日」+ 操作按钮；
- **差距**：没有任何逐日任务明细，用户看不到"11-10 那天到底安排了什么"；
- 数据全部现成：`plan_task.dispensed_date / title / subject / est_minutes / priority / status`，只缺一个按计划聚合的只读查询出口。

## 2. 交互设计（见交互稿）

抽屉内 `PlanProgressCard` 下方新增「计划安排」区块（新组件 `PlanScheduleTimeline.vue`）：

- **主体时间线**：按 `dispensed_date` 升序分组，组头 `MM-DD 周几 · 当日合计分钟`，右侧「去这天」链接 → `router.push({ name: 'daily-task', query: { date } })`（DailyTaskView 已支持 `?date=`）；
- **任务卡**：状态图标 + 标题 · 时长 + 优先级；
  - `DISPENSED` → 空圈（待办）
  - `DONE` → 打勾 + 标题划线灰显 + 「已完成」
- **两个单列分组**（排在时间线之后，不按日期）：
  - 「延期未排入」：`DELAYED`，虚线边框琥珀色，提示"建议调整参数重排"
  - 「待排」：`PENDING`（未下发 / 暂停回退），灰色
- **空态**：`DRAFT / GENERATING / FAILED`（无 DISPENSED 任务）→「计划尚未下发」；
- 任务多时区块内滚动（`max-height + overflow:auto`），组头 `position: sticky`；
- 打卡操作**不在**抽屉内做（MVP 边界），走「去这天」到每日清单。

## 3. 后端设计（com.timeplanner.plan.*，除标注外纯新增）

### 3.1 接口定义

```
GET /api/plans/{id}/schedule      权限 plan:view（与 progress 一致，不动 RBAC 种子）
```

### 3.2 VO（新增 plan/dto/PlanScheduleVO.java）

```java
@Data
public class PlanScheduleVO {
    private Long planId;
    private String planStatus;              // 前端空态判断用
    private LocalDate firstDate;
    private LocalDate lastDate;
    private List<DayGroup> days;            // DISPENSED/DONE 按 dispensed_date 分组
    private List<TaskItem> delayed;         // DELAYED 单列
    private List<TaskItem> pending;         // PENDING 单列

    @Data
    public static class DayGroup {
        private LocalDate date;
        private Integer totalMinutes;       // 当日 estMinutes 合计
        private List<TaskItem> tasks;
    }

    /** 注意：不用 record——MyBatis 注解 SELECT 按 setter 映射（项目已知坑） */
    @Data
    public static class TaskItem {
        private Long planTaskId;
        private String title;
        private String subject;
        private Integer estMinutes;
        private Integer priority;
        private String status;              // DISPENSED / DONE / DELAYED / PENDING
    }
}
```

### 3.3 查询（PlanTaskMapper 追加一个 @Select，不改 @MapperScan 白名单）

```java
/** 执行情况排期明细：当前版本全量任务（含延期/待排），时间线排序口径与 00:30 补发一致 */
@Select("""
        SELECT p.id AS planTaskId, p.title, p.subject,
               p.est_minutes AS estMinutes, p.priority, p.status,
               p.dispensed_date AS dispensedDate,
               p.priority * 100 + COALESCE(ph.seq, 0) * 10 AS sortOrder
        FROM plan_task p
        LEFT JOIN plan_phase ph ON ph.id = p.phase_id
        WHERE p.plan_id = #{planId}
          AND p.version = #{version}
          AND p.status != 'ARCHIVED'
          AND p.deleted = 0
        ORDER BY p.dispensed_date, sortOrder
        """)
List<PlanScheduleVO.TaskItem> selectScheduleTasks(@Param("planId") Long planId,
                                                  @Param("version") Integer version);
```

**注意**：`dispensed_date IS NULL` 的行（DELAYED/PENDING）在 MySQL 升序里排最前，无碍——service 内存分流，不依赖 SQL 分组。

### 3.4 Service（StudyPlanService 追加方法，归属校验复用 progress 同款）

```java
/** 执行情况排期明细（只读）：一次查询内存分流，任务量 ≤ 数百无需二次查询 */
public PlanScheduleVO schedule(Long userId, Long planId) {
    StudyPlan plan = requireOwnedPlan(userId, planId);   // 与 progress() 相同的归属校验
    List<PlanScheduleVO.TaskItem> tasks =
            planTaskMapper.selectScheduleTasks(planId, plan.getCurrentVersion());

    PlanScheduleVO vo = new PlanScheduleVO();
    vo.setPlanId(planId);
    vo.setPlanStatus(plan.getStatus());
    vo.setDays(new ArrayList<>());
    vo.setDelayed(tasks.stream().filter(t -> "DELAYED".equals(t.getStatus())).toList());
    vo.setPending(tasks.stream().filter(t -> "PENDING".equals(t.getStatus())).toList());

    Map<LocalDate, List<PlanScheduleVO.TaskItem>> byDate = new TreeMap<>();
    tasks.stream()
            .filter(t -> "DISPENSED".equals(t.getStatus()) || "DONE".equals(t.getStatus()))
            .forEach(t -> byDate.computeIfAbsent(t.getDispensedDate(), k -> new ArrayList<>()).add(t));
    byDate.forEach((date, list) -> {
        PlanScheduleVO.DayGroup g = new PlanScheduleVO.DayGroup();
        g.setDate(date);
        g.setTotalMinutes(list.stream().mapToInt(t -> t.getEstMinutes() == null ? 0 : t.getEstMinutes()).sum());
        g.setTasks(list);
        vo.getDays().add(g);
    });
    if (!vo.getDays().isEmpty()) {
        vo.setFirstDate(vo.getDays().get(0).getDate());
        vo.setLastDate(vo.getDays().get(vo.getDays().size() - 1).getDate());
    }
    return vo;
}
```

### 3.5 Controller（StudyPlanController 追加，接入点修改）

```java
/** 执行情况排期明细：当前版本逐日分组 + 延期/待排单列（只读） */
@GetMapping("/{id}/schedule")
@RequirePermission("plan:view")
public Result<PlanScheduleVO> schedule(@RequestAttribute("currentUserId") Long userId,
                                       @PathVariable Long id) {
    return Result.ok(studyPlanService.schedule(userId, id));
}
```

## 4. 前端设计（time-planner-web）

### 4.1 api/plan.js 追加

```js
/** 执行情况排期明细：逐日分组任务 + 延期/待排 */
export const getPlanSchedule = id => request.get(`/plans/${id}/schedule`)
```

### 4.2 新组件 src/views/plan/PlanScheduleTimeline.vue（纯新增）

结构要点（交互稿的 Vue 化，Element Plus 风格与 PlanProgressCard 对齐）：

```vue
<template>
  <div class="plan-schedule" v-loading="loading">
    <template v-if="schedule && schedule.days.length">
      <p class="section-title">计划安排</p>
      <div class="timeline">
        <div v-for="day in schedule.days" :key="day.date" class="day-group">
          <div class="day-head">
            <span>{{ fmtDay(day.date) }} · {{ day.totalMinutes }} 分钟</span>
            <el-link type="primary" :underline="false" @click="goDay(day.date)">去这天</el-link>
          </div>
          <div v-for="t in day.tasks" :key="t.planTaskId"
               class="task" :class="{ done: t.status === 'DONE' }">
            <span class="dot">{{ t.status === 'DONE' ? '✓' : '' }}</span>
            <span class="title">{{ t.title }}</span>
            <span class="meta">{{ t.estMinutes }} 分钟 · 优先级 {{ t.priority }}</span>
          </div>
        </div>
      </div>
      <div v-if="schedule.delayed.length" class="pending-group delayed">
        <p>延期未排入（{{ schedule.delayed.length }}）</p>
        <div v-for="t in schedule.delayed" :key="t.planTaskId" class="task">
          <span class="title">{{ t.title }}</span>
          <span class="meta">{{ t.estMinutes }} 分钟</span>
        </div>
      </div>
      <div v-if="schedule.pending.length" class="pending-group">
        <p>待排（{{ schedule.pending.length }}）</p>
        <div v-for="t in schedule.pending" :key="t.planTaskId" class="task">
          <span class="title">{{ t.title }}</span>
          <span class="meta">{{ t.estMinutes }} 分钟</span>
        </div>
      </div>
    </template>
    <el-empty v-else-if="!loading" description="计划尚未下发" :image-size="60" />
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getPlanSchedule } from '../../api/plan'

const props = defineProps({ plan: { type: Object, required: true } })
const router = useRouter()
const schedule = ref(null)
const loading = ref(false)

const WEEK = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const fmtDay = d => {
  const [m, day] = d.slice(5).split('-')
  return `${m}-${day} ${WEEK[new Date(`${d}T00:00:00`).getDay()]}`
}
const goDay = d => router.push({ name: 'daily-task', query: { date: d } })

const load = async () => {
  loading.value = true
  try { schedule.value = await getPlanSchedule(props.plan.id) }
  catch { schedule.value = null }
  finally { loading.value = false }
}
defineExpose({ reload: load })
onMounted(load)
</script>
```

样式口径：`timeline` 左侧 0.5px 竖线 + `padding-left`；`.task.done` 标题 `text-decoration: line-through` + 灰色；`.delayed` 组虚线琥珀边框；`.timeline` 设 `max-height: 46vh; overflow: auto`，`.day-head` `position: sticky; top: 0; background: white`。

### 4.3 挂载（StudyPlanView.vue，接入点修改）

`progressDrawer` 内 `PlanProgressCard` 之后追加一行：

```vue
<PlanScheduleTimeline v-if="progressPlan" :plan="progressPlan" />
```

抽屉里重排/暂停等操作导致数据变化时（`progressPlan` 的 updated 事件链已有），调用组件 `reload`（已 defineExpose）。

## 5. 文件级改动清单（git 提交按惯例分两笔）

| # | 文件 | 类型 | 动作 |
|---|------|------|------|
| 1 | `plan/dto/PlanScheduleVO.java` | 纯新增 | 新建 VO（含内部类） |
| 2 | `src/views/plan/PlanScheduleTimeline.vue` | 纯新增 | 新建时间线组件 |
| 3 | `src/test/.../StudyPlanServiceScheduleTest.java` | 纯新增 | 单测（见 §6） |
| 4 | `plan/mapper/PlanTaskMapper.java` | 接入点 | 追加 `selectScheduleTasks` |
| 5 | `plan/service/StudyPlanService.java` | 接入点 | 追加 `schedule()` |
| 6 | `plan/controller/StudyPlanController.java` | 接入点 | 追加 GET `/{id}/schedule` |
| 7 | `src/api/plan.js` | 接入点 | 追加 `getPlanSchedule` |
| 8 | `src/views/StudyPlanView.vue` | 接入点 | 抽屉内挂载新组件 |

不涉及：DDL（零表结构变更）、RBAC 种子、pom、认证代码。

## 6. 单测设计（Mockito 模式，参照 DispatchServiceTest）

`StudyPlanServiceScheduleTest` 核心用例：

1. **分组正确**：3 条 DISPENSED（两天）+ 1 条 DONE（同第二天）→ days=2 组，totalMinutes 合计正确，组内顺序按 sortOrder；
2. **分流正确**：1 DELAYED + 1 PENDING 不进 days，分别落 delayed/pending；
3. **空态**：DRAFT 计划任务全 PENDING → days 空、pending 满员（前端显示"计划尚未下发"）；
4. **非本人计划**：requireOwnedPlan 抛 1006（复用现有校验行为）；
5. **firstDate/lastDate**：与 days 首尾一致。

## 7. 风险与已知坑

- **手写 SQL 忘 `p.deleted = 0`**：@TableLogic 只作用于 MP 自带方法，注解 SQL 必须手写（本项目已踩过 1054/唯一键预检的同类坑）；
- **TaskItem 不能用 record**：MyBatis 注解 SELECT 按 setter 映射，record 会静默映射失败（项目既有结论）；
- **驼峰映射**：确认 `map-underscore-to-camel-case` 为 MP 默认 true，别名已按驼峰写，双保险；
- **DELAYED 的 dispensed_date 可能残留旧值**：分流以 `status` 为准、不看日期，天然规避；
- **PAUSED 语义**：暂停后任务回 PENDING 且日期清空 → 全进「待排」分组，语义正确无需特判；
- **版本口径**：固定 `study_plan.current_version`，重排后旧版本任务不出现（历史版本切换已在口径确认中明确不做）；
- **无事务风险**：接口纯只读，不写库、不与打卡回流交互。

## 8. 验收标准

1. CONFIRMED 计划点「执行情况」→ 抽屉下半部分显示逐日任务，状态与每日清单页一致（含 DONE 打勾）；
2. 延期/待排任务正确单列，不混入时间线；
3. 「去这天」跳转每日清单且日期正确（?date= 生效）；
4. DRAFT 计划显示「计划尚未下发」空态；
5. `mvn test` 全绿（新增 5 用例）+ 前端 `vite build` 通过；
6. 手工冒烟：重排一次后打开抽屉，明细随新版本刷新。
