import request from '../utils/request'

/** 健康检查：判断后端是否在线 */
export const ping = () => request.get('/auth/ping')

/** 登录，返回 { token, userId, nickname } */
export const login = data => request.post('/auth/login', data)

/** 当前登录用户信息（含角色与权限），用于补全旧 token 的权限 */
export const me = () => request.get('/auth/me')

/** 注册，成功返回 null */
export const register = data => request.post('/auth/register', data)
