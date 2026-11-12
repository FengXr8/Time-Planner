import request from '../utils/request'

/** 提示词模板列表（按 code + version 排序） */
export const listPromptTemplates = () => request.get('/admin/prompt-templates')

/** 模板详情 */
export const getPromptTemplate = id => request.get(`/admin/prompt-templates/${id}`)

/** 新建版本 */
export const createPromptTemplate = data => request.post('/admin/prompt-templates', data)

/** 编辑模板正文与备注 */
export const updatePromptTemplate = (id, data) => request.put(`/admin/prompt-templates/${id}`, data)

/** 激活指定版本（同 code 下互斥） */
export const activatePromptTemplate = id => request.put(`/admin/prompt-templates/${id}/activate`)
