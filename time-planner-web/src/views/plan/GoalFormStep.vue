<template>
  <el-card class="goal-form">
    <template #header>
      <span>新建学习计划（目标四元组）</span>
    </template>
    <el-form ref="formRef" :model="form" :rules="rules" label-width="120px" style="max-width: 640px">
      <el-form-item label="目标标题" prop="title">
        <el-input v-model="form.title" maxlength="100" show-word-limit placeholder="如：2027考研英语一 / 三个月学会吉他弹唱" />
      </el-form-item>
      <el-form-item label="目标类型" prop="goalType">
        <el-radio-group v-model="form.goalType">
          <el-radio value="EXAM">应试备考（EXAM）</el-radio>
          <el-radio value="SKILL">技能练习（SKILL）</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item :label="form.goalType === 'EXAM' ? '考试日期' : '目标日期'" prop="deadline">
        <el-date-picker v-model="form.deadline" type="date" value-format="YYYY-MM-DD"
                        :disabled-date="d => d.getTime() < Date.now() - 86400000" placeholder="选择截止日期" />
      </el-form-item>
      <el-form-item label="每周可投入" prop="weeklyHours">
        <el-input-number v-model="form.weeklyHours" :min="0.5" :max="70" :step="0.5" />
        <span style="margin-left: 8px; color: #909399">小时</span>
      </el-form-item>
      <el-form-item label="周末可投入" prop="weekendHours">
        <el-input-number v-model="form.weekendHours" :min="0" :max="form.weeklyHours" :step="0.5" :controls="false" />
        <span style="margin-left: 8px; color: #909399">小时（默认 0 = 不安排周末学习）</span>
      </el-form-item>
      <el-form-item label="当前基础" prop="baseLevel">
        <el-select v-model="form.baseLevel" style="width: 220px">
          <el-option label="零基础" value="ZERO" />
          <el-option label="入门基础" value="BASIC" />
          <el-option label="中等水平" value="INTERMEDIATE" />
          <el-option label="扎实进阶" value="ADVANCED" />
        </el-select>
      </el-form-item>
      <el-form-item :label="form.goalType === 'EXAM' ? '涉及科目' : '技能项'" prop="subjects">
        <div class="subject-editor">
          <el-tag v-for="(s, i) in form.subjects" :key="s" closable style="margin-right: 6px"
                  @close="form.subjects.splice(i, 1)">{{ s }}</el-tag>
          <el-input v-model="subjectInput" size="small" style="width: 140px"
                    placeholder="输入后回车添加" @keyup.enter="addSubject" />
          <el-button size="small" @click="addSubject">添加</el-button>
        </div>
      </el-form-item>
      <el-form-item label="关联分类">
        <el-select v-model="form.categoryId" clearable placeholder="可选：用于时间统计聚合" style="width: 220px">
          <el-option v-for="c in categories" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="参考资料">
        <el-input v-model="form.referenceMaterial" type="textarea" :rows="3" maxlength="5000"
                  placeholder="可选：粘贴大纲要点 / 教材目录 / 考纲变化说明（应对大纲时效问题）" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" :loading="submitting" @click="submit">生成计划</el-button>
        <el-button @click="$emit('cancel')">取消</el-button>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<script setup>
import { onMounted, reactive, ref, nextTick } from 'vue'
import { ElMessage } from 'element-plus'
import { listCategories } from '../../api/category'

const emit = defineEmits(['submit', 'cancel'])

const formRef = ref()
const submitting = ref(false)
const categories = ref([])
const subjectInput = ref('')

const form = reactive({
  title: '',
  goalType: 'EXAM',
  deadline: '',
  weeklyHours: 10,
  weekendHours: 0,
  baseLevel: 'BASIC',
  subjects: [],
  categoryId: null,
  referenceMaterial: ''
})

const rules = {
  title: [{ required: true, message: '请填写目标标题', trigger: 'blur' }],
  goalType: [{ required: true, message: '请选择目标类型', trigger: 'change' }],
  deadline: [{ required: true, message: '请选择截止日期', trigger: 'change' }],
  weeklyHours: [{ required: true, message: '请填写每周可投入小时数', trigger: 'blur' }],
  subjects: [{
    validator: (r, v, cb) => cb(v && v.length > 0 ? undefined : new Error('至少添加 1 个科目/技能项')),
    trigger: 'change'
  }]
}

const addSubject = () => {
  const v = subjectInput.value.trim()
  if (!v) return
  if (form.subjects.includes(v)) {
    ElMessage.warning('该科目已添加')
  } else if (v.length > 50) {
    ElMessage.warning('科目名最长 50 字')
  } else {
    form.subjects.push(v)
  }
  subjectInput.value = ''
}

const submit = async () => {
  try {
    await formRef.value.validate()
  } catch {
    return   // 校验未过，el-form 已在对应字段标红
  }
  submitting.value = true
  try {
    emit('submit', { ...form })
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  try {
    const res = await listCategories()
    categories.value = res || []
  } catch { /* 分类加载失败不阻塞建计划 */ }
})
</script>
