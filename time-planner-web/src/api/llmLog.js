import request from '../utils/request'

/**
 * LLM 调用日志分页查询
 * @param {Object} params { page, size, scene, planId, parseSuccess, finalSource }
 */
export const pageLlmLogs = params => request.get('/admin/llm-logs', { params })

/** 日志详情（含 rawResponse / errorMsg） */
export const getLlmLog = id => request.get(`/admin/llm-logs/${id}`)
