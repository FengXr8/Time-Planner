import request from '../utils/request'

/** 创建计划：落 GENERATING 并触发异步生成，返回详情（含 id 供轮询） */
export const createPlan = data => request.post('/plans', data)

/** 我的计划列表（config 可透传 silentError 等可选项） */
export const listPlans = (config = {}) => request.get('/plans', config)

/** 最近一次调度结果（学习计划页底部横幅）：replan_log 优先 / 确认计划兜底 / 都无返回 null */
export const getRecentDispatch = (config = {}) => request.get('/plans/recent-dispatch', config)

/** 计划详情（生成中 2s 轮询复用本接口） */
export const getPlan = id => request.get(`/plans/${id}`)

/** DRAFT 状态全量替换编辑（阶段任务树） */
export const updatePlanTree = (id, data) => request.put(`/plans/${id}`, data)

/** 确认并下发：DRAFT → CONFIRMED，返回下发结果；重复点击幂等返回 isNew=false */
export const confirmPlan = (id, startFrom) =>
  request.post(`/plans/${id}/confirm`, startFrom ? { startFrom } : null, { timeout: 30000 })

/** 下发预览：只算不写，返回按周分组的日负荷与延期预判；startFrom 可选 TODAY/TOMORROW */
export const getDispatchPreview = (id, startFrom = 'TOMORROW') =>
  request.get(`/plans/${id}/dispatch-preview`, { params: { startFrom } })

/** 进度统计：完成率、已下发/已完成/延期/待排与首末日期 */
export const getPlanProgress = (id, config = {}) => request.get(`/plans/${id}/progress`, config)

/** 暂停：CONFIRMED → PAUSED（明天及以后的清单项逻辑删除） */
export const pausePlan = id => request.post(`/plans/${id}/pause`)

/** 恢复：PAUSED → CONFIRMED（复活清单项并重新装填剩余任务） */
export const resumePlan = id => request.post(`/plans/${id}/resume`, null, { timeout: 30000 })

/** 参数调整：CONFIRMED / PAUSED 可改截止日与每周投入，只写主表不触发重排 */
export const updatePlanParams = (id, data) => request.put(`/plans/${id}/params`, data)

/** 重新排期：延期任务回待排后重排；PAUSED 调用会隐含恢复（状态推进 CONFIRMED） */
export const redispatchPlan = (id, startFrom) =>
  request.post(`/plans/${id}/redispatch`, startFrom ? { startFrom } : null, { timeout: 30000 })

/** 完成：CONFIRMED/PAUSED → COMPLETED */
export const completePlan = id => request.post(`/plans/${id}/complete`)

/** 滚动重排预览：只算不写，返回统计摘要/差异/可裁剪项/新排期与 snapshotHash */
export const previewReplan = id =>
  request.post(`/plans/${id}/replan/preview`, null, { timeout: 30000 })

/** 原子确认重排：409 冲突需调用方自行处理（silentError 关闭全局提示） */
export const confirmReplan = (id, data) =>
  request.post(`/plans/${id}/replan/confirm`, data, { timeout: 30000, silentError: true })

/** 版本时间线：按 version 派生 + replan_log 留档 */
export const getPlanVersions = id => request.get(`/plans/${id}/versions`)

/** 删除未下发计划：仅 DRAFT/GENERATING/FAILED 可删，逻辑删除主表 + 物理清理阶段任务 */
export const deletePlan = id => request.delete(`/plans/${id}`)

/** 复制草稿计划：仅 DRAFT 可复制，标题追加" 副本"，走 GENERATING + 异步生成 */
export const copyPlan = id => request.post(`/plans/${id}/copy`)

/** 执行情况排期明细：逐日分组任务 + 延期/待排 */
export const getPlanSchedule = id => request.get(`/plans/${id}/schedule`)

// ---------------------------------------------------------------------------
// 手动清单计划（第三种形态）：不预先下发，打卡时才投影一条已完成的 daily_task
// ---------------------------------------------------------------------------

/** 创建手动清单计划：直接落 DRAFT，不触发生成线程池、不预先排期 */
export const createManualPlan = data => request.post('/plans/manual', data)

/** 确认手动清单计划：DRAFT → CONFIRMED，只改状态，不预先下发（幂等） */
export const confirmManualPlan = id => request.post(`/plans/${id}/confirm-manual`)

/** 增量同步阶段/任务树：带 id 更新、无 id 新增，删除走 removePhaseIds/removeTaskIds */
export const updateManualTree = (id, data) => request.put(`/plans/${id}/manual-tree`, data)

/** 打卡 / 撤销 / 补记：status=DONE|PENDING，completedAt=yyyy-MM-dd HH:mm:ss（可空取 now） */
export const checkinPlanTask = (id, taskId, data) =>
  request.put(`/plans/${id}/tasks/${taskId}/checkin`, data)
