<template>
  <div>
    <h3 class="page-title">学习计划</h3>
    <ModulePlaceholder
      title="模块 D / E：学习计划与拆分调度"
      subTitle="LLM 生成个性化计划 → 预览确认 → 拆分下发 → 滚动重规划"
      :points="points"
    />
  </div>
</template>

<script setup>
import ModulePlaceholder from '../components/ModulePlaceholder.vue'

const points = [
  '创建四元组：目标 / 类型 / 期限 / 每周可投入时长',
  'LLM 生成计划（Spring AI + 国产 OpenAI 兼容端点，异步 ≤ 60s）',
  '计划预览与人工确认（LLM 计划一律先预览，确认后才下发）',
  '阶段 → 周 → 日三级拆解，日期切分与负荷校验由确定性代码完成',
  '下发幂等：计划 ID + 日期唯一约束',
  '三层防线：JSON Schema 校验 → 重试 2 次 → 模板计划降级',
  '滚动重规划：手动触发 + 结果人工确认 + 版本留档'
]
</script>
