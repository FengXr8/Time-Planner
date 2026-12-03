import request from '../utils/request'

/** 某日清单，date 格式 yyyy-MM-dd */
export const listDailyTasks = (date, config = {}) => request.get('/daily-tasks', { params: { date }, ...config })

/** 当日完成率 + 当前连续天数 + 近 7 天历史 */
export const getDailyStats = (date, config = {}) => request.get('/daily-tasks/stats', { params: { date }, ...config })

/** 打卡月历：当月任务明细（month 格式 yyyy-MM） */
export const getDailyCalendar = (month, config = {}) => request.get('/daily-tasks/calendar', { params: { month }, ...config })

/** 打卡热力日历：当月每日档位 + 汇总（month 格式 yyyy-MM） */
export const getCheckinSummary = (month, config = {}) =>
  request.get('/daily-tasks/checkin-summary', { params: { month }, ...config })

/** 新增手工任务 */
export const createDailyTask = data => request.post('/daily-tasks', data)

/** 修改内容（仅手工任务） */
export const updateDailyTask = (id, data) => request.put(`/daily-tasks/${id}`, data)

/** 状态变更：TODO / DONE / SKIPPED */
export const changeDailyTaskStatus = (id, status) =>
  request.put(`/daily-tasks/${id}/status`, { status })

/** 删除（仅手工任务） */
export const deleteDailyTask = id => request.delete(`/daily-tasks/${id}`)

/** 顺延任务到指定日期（targetDate: yyyy-MM-dd） */
export const deferDailyTask = (id, targetDate) =>
  request.post(`/daily-tasks/${id}/defer`, { targetDate })

/** 拆分任务（仅手工任务；splitMinutes: number[]，至少 2 段） */
export const splitDailyTask = (id, splitMinutes) =>
  request.post(`/daily-tasks/${id}/split`, { splitMinutes })

/** 调整拆分（已拆分任务重新分配分段；splitMinutes: number[]；存在已完成分段 → 1013） */
export const adjustSplitDailyTask = (id, splitMinutes) =>
  request.put(`/daily-tasks/${id}/split`, { splitMinutes })

/** 取消拆分（合并：物理删除分段行，主任务按分段真实状态重新推导） */
export const mergeDailyTask = id => request.delete(`/daily-tasks/${id}/split`)

/** 单段打卡（TODO / DONE 切换；非法 status → 1009；分段不属该任务 → 1006） */
export const changeSegmentStatus = (id, segmentId, status) =>
  request.put(`/daily-tasks/${id}/segments/${segmentId}/status`, { status })

/** 缩短任务预估时长（newMinutes: number） */
export const shortenDailyTask = (id, newMinutes) =>
  request.put(`/daily-tasks/${id}/shorten`, { newMinutes })
