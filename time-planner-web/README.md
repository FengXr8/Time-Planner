# time-planner-web · 前端（Vue 3 + Vite + Element Plus）

基于大语言模型的个人时间管理与任务规划系统的前端工程，与后端 `time-planner` 分离。

## 启动

后端必须先启动（在 `time-planner` 目录执行 `.\run.ps1`，占用 8080），然后：

```powershell
npm install    # 首次
npm run dev    # 启动，默认 http://localhost:5173
```

`/api` 请求由 Vite 代理转发到 `http://localhost:8080`，无跨域问题。

构建：`npm run build`（产物在 `dist/`）。

## 已实现

- 登录 / 注册页（调用 `/api/auth/login`、`/api/auth/register`，注册后自动登录）
- JWT 持久化（Pinia + localStorage），请求拦截器自动带 `Authorization`
- 路由守卫：未登录跳登录页；401 自动登出
- 主框架：侧边导航 + 顶栏 + 退出登录
- 首页：后端连通状态、当前用户、模块开发进度
- 各模块占位页：时间记录 / 每日清单 / 学习计划 / 统计分析（后端接口未开发）

## 目录

```
src/
├── api/         接口封装（auth.js）
├── components/  通用组件（ModulePlaceholder.vue）
├── layouts/     MainLayout.vue 主框架
├── router/      路由与守卫
├── stores/      Pinia（user.js）
├── utils/       request.js（axios 封装，统一解包 {code,message,data}）
└── views/       LoginView / DashboardView / 各模块页
```

## 账号

后端已存在测试账号：`test01 / 123456`，也可在注册页新建。
