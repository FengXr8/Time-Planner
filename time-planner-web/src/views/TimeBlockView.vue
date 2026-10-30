<template>
  <div>
    <h3 class="page-title">时间记录</h3>
    <ModulePlaceholder
      title="模块 B：时间记录"
      subTitle="记录 24 小时时间都花在哪，作为计划生成的数据底座"
      :points="points"
    />
  </div>
</template>

<script setup>
import ModulePlaceholder from '../components/ModulePlaceholder.vue'

const points = [
  '时间分类维护（学习 / 工作 / 娱乐 / 睡眠等）',
  '时间块 CRUD：开始时间、结束时间、分类、备注',
  '24h 时间轴可视化展示（ECharts 自定义系列，限 4 人天）',
  '时间块重叠校验（后端二次校验，前端校验不可信）',
  '快速补录：单条记录耗时 ≤ 30s',
  '活动模板与批量补录'
]
</script>
