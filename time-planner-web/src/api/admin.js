import request from '../utils/request'

/** 账号列表（需 user:list 权限） */
export const listUsers = () => request.get('/admin/users')
