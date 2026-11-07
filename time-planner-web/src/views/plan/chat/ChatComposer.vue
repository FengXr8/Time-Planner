<template>
  <div v-if="mode !== 'HIDDEN'" class="composer">
    <div class="tools">
      <button v-if="example" type="button" class="tool" @click="fillExample">⌁ 快捷建议</button>
      <span class="counter" v-if="mode === 'TEXT' && maxLength">{{ text.length }} / {{ maxLength }}</span>
    </div>

    <div v-if="mode === 'TEXT'" class="input-row">
      <el-input
        ref="inputRef"
        v-model="text"
        type="textarea"
        resize="none"
        :autosize="{ minRows: 1, maxRows: 4 }"
        :placeholder="placeholder"
        :maxlength="maxLength || undefined"
        :disabled="disabled"
        @keydown="onKeydown"
      />
      <el-button class="send" type="primary" :loading="disabled" :disabled="!canSend" @click="submit">
        发送 ↑
      </el-button>
    </div>

    <div v-else class="locked">{{ lockedText }}</div>

    <div class="hint">{{ hint }}</div>
  </div>
</template>

<script setup>
import { computed, nextTick, ref } from 'vue'

const props = defineProps({
  mode: { type: String, default: 'TEXT' }, // TEXT | LOCKED | HIDDEN
  placeholder: { type: String, default: '输入你的回答…' },
  maxLength: { type: Number, default: 2000 },
  disabled: { type: Boolean, default: false },
  hint: { type: String, default: '' },
  lockedText: { type: String, default: '本次对话的文本轮数已达上限，请继续使用上方的选项完成填写。' },
  example: { type: String, default: '' }
})
const emit = defineEmits(['send'])

const text = ref('')
const inputRef = ref(null)

const canSend = computed(() => !props.disabled && text.value.trim().length > 0)

const submit = () => {
  if (!canSend.value) return
  const value = text.value.trim()
  text.value = ''
  emit('send', value)
}

/** Enter 发送、Shift+Enter 换行（输入法组合期间不拦截，避免选词时误发） */
const onKeydown = event => {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return
  event.preventDefault()
  submit()
}

/** 快捷建议只把示例句式填进输入框，不发请求（后端无此能力，纯前端便利） */
const fillExample = async () => {
  text.value = props.example
  await nextTick()
  inputRef.value?.focus?.()
}

defineExpose({ focus: () => inputRef.value?.focus?.() })
</script>

<style scoped>
.composer { border-top: 1px solid #edf0f4; padding: 12px 18px 8px; }

.tools {
  display: flex; align-items: center; justify-content: space-between;
  margin-bottom: 8px; min-height: 20px;
}
.tool {
  border: 0; background: none; padding: 0;
  color: var(--pc-muted, #8a96a6);
  font-size: 12px;
  cursor: pointer;
}
.tool:hover { color: #438bd5; }
.counter { font-size: 11px; color: #b3bcc7; }

.input-row { display: flex; gap: 10px; align-items: flex-end; }
.input-row :deep(.el-textarea__inner) {
  border-radius: 10px;
  border-color: #dfe5eb;
  box-shadow: none;
  padding: 10px 12px;
  line-height: 1.6;
  font-family: inherit;
}
.input-row :deep(.el-textarea__inner:focus) { border-color: #8fb9e8; }

.send { height: 40px; padding: 0 18px; border-radius: 9px; background: #438bd5; border-color: #438bd5; }

.locked {
  border: 1px dashed #dfe5eb;
  background: #fafbfc;
  border-radius: 10px;
  padding: 12px;
  color: var(--pc-muted, #8a96a6);
  font-size: 12px;
  line-height: 1.6;
}

.hint { text-align: center; color: #a0a9b5; font-size: 11px; margin-top: 7px; }
</style>
