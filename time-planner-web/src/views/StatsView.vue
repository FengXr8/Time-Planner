<template>
  <div>
    <h3 class="page-title">统计分析</h3>
    <ModulePlaceholder
      title="模块 F：学习投入统计"
      subTitle="只统计行为代理指标，不主张度量学习效率或掌握度"
      :points="points"
    />
  </div>
</template>

<script setup>
import ModulePlaceholder from '../components/ModulePlaceholder.vue'

const points = [
  '投入时长统计（按分类、按日期、按计划）',
  '完成率与打卡连续性',
  '计划 vs 实际对比',
  'ECharts 图表：饼图（时间分配）、折线图（投入趋势）、柱状图（完成率）',
  'CSV 导出'
]
</script>
