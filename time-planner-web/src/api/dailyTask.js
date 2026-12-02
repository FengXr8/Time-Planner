import request from '../utils/request'

/** 某日清单，date 格式 yyyy-MM-dd */
export const listDailyTasks = (date, config = {}) => request.get('/daily-tasks', { params: { date }, ...config })

/** 当日完成率 + 当前连续天数 + 近 7 天历史 */
export const getDailyStats = (date, config = {}) => request.get('/daily-tasks/stats', { params: { date }, ...config })

/** 打卡月历：当月任务明细（month 格式 yyyy-MM） */
export const getDailyCalendar = (month, config = {}) => request.get('/daily-tasks/calendar', { params: { month }, ...config })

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

/** 缩短任务预估时长（newMinutes: number） */
export const shortenDailyTask = (id, newMinutes) =>
  request.put(`/daily-tasks/${id}/shorten`, { newMinutes })
