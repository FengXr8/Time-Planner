import request from '../utils/request'

/** 创建计划：落 GENERATING 并触发异步生成，返回详情（含 id 供轮询） */
export const createPlan = data => request.post('/plans', data)

/** 我的计划列表 */
export const listPlans = () => request.get('/plans')

/** 计划详情（生成中 2s 轮询复用本接口） */
export const getPlan = id => request.get(`/plans/${id}`)

/** DRAFT 状态全量替换编辑（阶段任务树） */
export const updatePlanTree = (id, data) => request.put(`/plans/${id}`, data)
