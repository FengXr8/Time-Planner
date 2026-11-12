<template>
  <div>
    <h3 class="page-title">提示词模板管理</h3>

    <el-card shadow="never">
      <template #header>
        <div style="display: flex; align-items: center; justify-content: space-between">
          <span>模板版本列表（按编码分组）</span>
          <div>
            <el-button type="primary" size="small" @click="openCreate">新建版本</el-button>
            <el-button size="small" :loading="loading" @click="load">刷新</el-button>
          </div>
        </div>
      </template>

      <el-table v-loading="loading" :data="list" style="width: 100%" row-key="id">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="code" label="编码" width="130">
          <template #default="{ row }">
            <el-tag size="small" :type="codeTagType(row.code)">{{ row.code }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="version" label="版本" width="70" />
        <el-table-column prop="scene" label="场景" width="80" />
        <el-table-column prop="strategyGroup" label="分组" width="80">
          <template #default="{ row }">
            <el-tag v-if="row.strategyGroup" size="small" type="warning">{{ row.strategyGroup }}</el-tag>
            <span v-else style="color: #c0c4cc">—</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag v-if="row.isActive === 1" size="small" type="success">生效中</el-tag>
            <el-tag v-else size="small" type="info">未激活</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="正文预览" min-width="240">
          <template #default="{ row }">
            <span style="color: #606266; font-size: 12px">{{ preview(row.templateText) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.isActive !== 1"
              link
              type="success"
              size="small"
              @click="activate(row)"
            >激活</el-button>
            <el-tag v-else size="small" type="success">当前</el-tag>
          </template>
        </el-table-column>
        <el-empty v-if="!loading && list.length === 0" description="暂无模板" />
      </el-table>
    </el-card>

    <!-- 新建版本 -->
    <el-dialog v-model="createVisible" title="新建模板版本" width="560px">
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="90px">
        <el-form-item label="模板编码" prop="code">
          <el-select v-model="createForm.code" placeholder="请选择" style="width: 100%">
            <el-option v-for="c in codeOptions" :key="c.code" :label="`${c.code}（${c.scene}）`" :value="c.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="场景" prop="scene">
          <el-select v-model="createForm.scene" placeholder="请选择" style="width: 100%">
            <el-option label="EXAM" value="EXAM" />
            <el-option label="SKILL" value="SKILL" />
            <el-option label="REPLAN" value="REPLAN" />
          </el-select>
        </el-form-item>
        <el-form-item label="实验分组" prop="strategyGroup">
          <el-input v-model="createForm.strategyGroup" placeholder="选填，如 S1~S4，业务模板留空" clearable />
        </el-form-item>
        <el-form-item label="模板正文" prop="templateText">
          <el-input
            v-model="createForm.templateText"
            type="textarea"
            :rows="8"
            placeholder="支持 {占位符}，渲染时会替换为实际值"
          />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="createForm.remark" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitCreate">创建</el-button>
      </template>
    </el-dialog>

    <!-- 编辑正文 -->
    <el-dialog v-model="editVisible" title="编辑模板" width="560px">
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="90px">
        <el-form-item label="编码">
          <el-tag>{{ editForm.code }}</el-tag>
          <span style="margin-left: 8px; color: #909399">v{{ editForm.version }}</span>
        </el-form-item>
        <el-form-item label="模板正文" prop="templateText">
          <el-input
            v-model="editForm.templateText"
            type="textarea"
            :rows="8"
            placeholder="支持 {占位符}"
          />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="editForm.remark" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listPromptTemplates,
  createPromptTemplate,
  updatePromptTemplate,
  activatePromptTemplate
} from '../api/promptTemplate'

const loading = ref(false)
const list = ref([])

const codeOptions = [
  { code: 'EXAM_PLAN', scene: 'EXAM' },
  { code: 'SKILL_PLAN', scene: 'SKILL' },
  { code: 'REPLAN', scene: 'REPLAN' }
]

const codeTagType = code => {
  if (code === 'EXAM_PLAN') return 'primary'
  if (code === 'SKILL_PLAN') return 'success'
  return 'warning'
}

const preview = text => {
  if (!text) return ''
  return text.length > 60 ? text.slice(0, 60) + '...' : text
}

const load = async () => {
  loading.value = true
  try {
    list.value = await listPromptTemplates()
  } finally {
    loading.value = false
  }
}

// ---------- 新建版本 ----------
const createVisible = ref(false)
const createFormRef = ref()
const createForm = reactive({ code: '', scene: '', strategyGroup: '', templateText: '', remark: '' })
const createRules = {
  code: [{ required: true, message: '请选择模板编码', trigger: 'change' }],
  scene: [{ required: true, message: '请选择场景', trigger: 'change' }],
  templateText: [{ required: true, message: '模板正文不能为空', trigger: 'blur' }]
}
const saving = ref(false)

const openCreate = () => {
  createForm.code = ''
  createForm.scene = ''
  createForm.strategyGroup = ''
  createForm.templateText = ''
  createForm.remark = ''
  createVisible.value = true
}

const submitCreate = async () => {
  await createFormRef.value.validate()
  saving.value = true
  try {
    await createPromptTemplate(createForm)
    ElMessage.success('版本创建成功')
    createVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// ---------- 编辑 ----------
const editVisible = ref(false)
const editFormRef = ref()
const editForm = reactive({ id: null, code: '', version: null, templateText: '', remark: '' })
const editRules = {
  templateText: [{ required: true, message: '模板正文不能为空', trigger: 'blur' }]
}

const openEdit = row => {
  editForm.id = row.id
  editForm.code = row.code
  editForm.version = row.version
  editForm.templateText = row.templateText
  editForm.remark = row.remark
  editVisible.value = true
}

const submitEdit = async () => {
  await editFormRef.value.validate()
  saving.value = true
  try {
    await updatePromptTemplate(editForm.id, { templateText: editForm.templateText, remark: editForm.remark })
    ElMessage.success('保存成功')
    editVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// ---------- 激活 ----------
const activate = async row => {
  await ElMessageBox.confirm(`确定激活 ${row.code} v${row.version}？同编码下其他版本将自动失效。`, '激活确认', {
    type: 'warning'
  })
  try {
    await activatePromptTemplate(row.id)
    ElMessage.success('已激活')
    await load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.message || '激活失败')
  }
}

onMounted(load)
</script>
