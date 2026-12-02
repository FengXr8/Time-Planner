import request from '../utils/request'

/** 某日时间块列表，date 格式 yyyy-MM-dd */
export const listTimeBlocks = date => request.get('/time-blocks', { params: { date } })

/** 某日概览：总时长 / 未记录时长 / 按分类聚合（config 可透传 silentError 等可选项） */
export const getSummary = (date, config = {}) => request.get('/time-blocks/summary', { params: { date }, ...config })

/** 新建（跨天由后端自动拆分） */
export const createTimeBlock = data => request.post('/time-blocks', data)

/** 修改 */
export const updateTimeBlock = (id, data) => request.put(`/time-blocks/${id}`, data)

/** 删除 */
export const deleteTimeBlock = id => request.delete(`/time-blocks/${id}`)
