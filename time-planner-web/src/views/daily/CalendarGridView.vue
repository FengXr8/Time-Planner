<template>
  <div class="cal-grid">
    <div class="head">
      <span v-for="w in WEEK_HEAD" :key="w">{{ w }}</span>
    </div>
    <div class="cells">
      <div
        v-for="c in cells"
        :key="c.date"
        class="cell"
        :class="{ out: !c.inMonth, today: c.inMonth && c.date === today }"
        @click="c.inMonth && $emit('pick', c.date)"
      >
        <span class="num">{{ c.num }}</span>
        <template v-if="c.inMonth">
          <el-tooltip
            v-for="t in shown(c.date)"
            :key="t.id"
            :content="`${t.title}（${statusText(t, c.date)}）`"
            placement="top"
          >
            <span class="tag" :class="tagClass(t, c.date, today)">{{ shortTitle(t.title) }}</span>
          </el-tooltip>
          <span v-if="more(c.date) > 0" class="more-tag">+{{ more(c.date) }}</span>
        </template>
      </div>
    </div>
    <div class="legend">
      <span><i class="lg done" />已完成</span>
      <span><i class="lg todo" />未完成</span>
      <span><i class="lg skip" />已跳过</span>
      <span><i class="lg future" />未来已排</span>
      <span class="legend-tip">点击日期查看当日清单</span>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { buildMonthCells, tagClass, shortTitle } from './calendarUtils'

const props = defineProps({
  /** 当月任务明细：[{ date, tasks }] */
  days: { type: Array, default: () => [] },
  month: { type: String, required: true },
  today: { type: String, required: true }
})

defineEmits(['pick'])

const WEEK_HEAD = ['一', '二', '三', '四', '五', '六', '日']

const cells = computed(() => buildMonthCells(props.month))

const byDate = computed(() => new Map(props.days.map(d => [String(d.date), d.tasks || []])))

const shown = date => byDate.value.get(date)?.slice(0, 3) || []
const more = date => (byDate.value.get(date)?.length || 0) - 3

function statusText(t, dateStr) {
  if (t.status === 'DONE') return '已完成'
  if (dateStr > props.today) return '已排期'
  if (t.status === 'SKIPPED') return '已跳过'
  return '未完成'
}
</script>

<style scoped>
.cal-grid {
  background: #fff;
  border: 1px solid #ebeef5;
  border-radius: 10px;
  padding: 16px;
}
.head {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 8px;
  margin-bottom: 8px;
}
.head span {
  text-align: center;
  font-size: 12px;
  color: #909399;
}
.cells {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 8px;
}
.cell {
  min-height: 86px;
  border: 1px solid #f2f3f5;
  border-radius: 8px;
  padding: 6px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.cell:hover {
  border-color: #c6e2ff;
  background: #f5f9ff;
}
.cell.out {
  cursor: default;
  background: #fafafa;
  border-style: dashed;
  border-color: #f2f3f5;
}
.cell.out:hover {
  border-color: #f2f3f5;
  background: #fafafa;
}
.num {
  font-size: 13px;
  color: #606266;
  align-self: flex-end;
  line-height: 1;
}
.cell.out .num {
  color: #c0c4cc;
}
.cell.today .num {
  background: #409eff;
  color: #fff;
  border-radius: 50%;
  width: 22px;
  height: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
}
.tag {
  max-width: 100%;
  font-size: 11px;
  line-height: 1.4;
  padding: 1px 6px;
  border-radius: 4px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tag.t-done {
  background: #f0f9eb;
  color: #529b2e;
}
.tag.t-todo {
  background: #fdf6ec;
  color: #b88230;
}
.tag.t-skip {
  background: #f4f4f5;
  color: #a8abb2;
  text-decoration: line-through;
}
.tag.t-future {
  background: #fff;
  color: #e6a23c;
  border: 1px dashed #e6a23c;
}
.more-tag {
  font-size: 11px;
  color: #909399;
}
.legend {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid #f2f3f5;
  font-size: 12px;
  color: #909399;
}
.legend .lg {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 3px;
  margin-right: 5px;
  vertical-align: -1px;
}
.lg.done {
  background: #67c23a;
}
.lg.todo {
  background: #e6a23c;
}
.lg.skip {
  background: #c0c4cc;
}
.lg.future {
  background: #fff;
  border: 1px dashed #e6a23c;
}
.legend-tip {
  margin-left: auto;
}
</style>
