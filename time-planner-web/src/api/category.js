import request from '../utils/request'

/** 我的分类列表（首次自动预置） */
export const listCategories = () => request.get('/categories')

/** 新增分类 */
export const createCategory = data => request.post('/categories', data)

/** 修改分类 */
export const updateCategory = (id, data) => request.put(`/categories/${id}`, data)

/** 删除分类（被引用时后端拒绝） */
export const deleteCategory = id => request.delete(`/categories/${id}`)
