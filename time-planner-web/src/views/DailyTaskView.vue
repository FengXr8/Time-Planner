<template>
  <div>
    <h3 class="page-title">每日清单</h3>
    <ModulePlaceholder
      title="模块 C：每日清单与打卡"
      subTitle="每日事项清单 + 打卡，执行数据回流驱动计划调整"
      :points="points"
    />
  </div>
</template>

<script setup>
import ModulePlaceholder from '../components/ModulePlaceholder.vue'

const points = [
  '每日清单 00:30 定时生成（@Scheduled）',
  '清单项状态机：待完成 / 已完成 / 已跳过 / 已延期',
  '打卡操作 ≤ 2 次点击',
  '连续打卡天数统计（跨日、跨月正确，中断清零）',
  '来源区分：手工添加 / 计划下发（含 plan_task_id 外键回流）',
  '成功判定：全部完成或完成率 ≥ 80%'
]
</script>
