import request from '../utils/request'

/** 账号列表（需 user:list 权限） */
export const listUsers = () => request.get('/admin/users')

/** 角色选项（需 user:list 权限） */
export const listRoles = () => request.get('/admin/roles')

/** 新增账号（需 user:edit 权限） */
export const createAccount = data => request.post('/admin/accounts', data)

/** 编辑账号昵称与角色（需 user:edit 权限） */
export const updateAccount = (id, data) => request.put(`/admin/accounts/${id}`, data)

/** 重置账号密码（需 user:edit 权限） */
export const resetAccountPassword = (id, data) => request.put(`/admin/accounts/${id}/password`, data)

/** 删除账号（需 user:edit 权限） */
export const deleteAccount = id => request.delete(`/admin/accounts/${id}`)
