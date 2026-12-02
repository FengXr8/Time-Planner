# AI 协作规范 · 接手指南

> **用途**：把本项目交给任何一个 AI（新会话 / 换模型 / 换工具）时，让它先读这一份。
> **分工**：《项目交接文档.md》回答"项目是什么"，本文回答"AI 应该怎么干活"。
> **依据**：2026-12-02 登录注册页与首页两次改版的实际做法与翻车记录，每条规则都有对应案例。

---

## 0. 开场先读（按顺序，不要跳）

| 序号 | 读什么 | 得到什么 |
|---|---|---|
| 1 | 本文 | 工作方式、红线、环境坑 |
| 2 | `项目交接文档.md` | 业务定位、架构、关键决策、答辩口径、模块 D/E 踩坑 |
| 3 | `.workbuddy/memory/MEMORY.md` | 长期约定 + 本机环境坑（WorkBuddy 自动注入；其他工具需手动读） |
| 4 | `.workbuddy/memory/` 最近 3 天日志 | 刚做了什么、哪些待办没收口 |

读完后先复述"我理解的任务范围 + 打算改的文件 + 需要你拍板的点"，**得到确认前不改任何文件**。

---

## 1. 角色与分工

- **用户本人编码**（单人毕业设计，需独立完成学术口径）。AI 负责：详细设计、代码片段、答疑、排错、文档。
- 默认产出是**设计文档**；直接改业务代码需要用户明确授权。
- 论文只主张**工程贡献**，不主张"提升了学习效果"（无对照实验无法证明）。
- 关于"是不是 Agent"：项目是"LLM 增强的工作流 + 确定性状态机"，全仓无 Function Calling，LLM 不接管控制流。对外口径用**受限生成智能体（bounded agent）**，不要写"自主智能体 / ReAct Agent"。

---

## 2. 动手前的四步（这是核心标准）

### 第 1 步：读现有实现，不凭记忆写
改哪个页面，就把它的上下游真实文件读一遍：页面 `.vue` → 所在的布局 → `api/*.js` → `router/index.js` → 后端 Controller / VO / Mapper。
- **案例**：首页改版前读了 `DashboardView.vue`、`MainLayout.vue`、4 个 api 文件、router、store、`request.js`。读完才发现顶栏和侧栏在 `MainLayout.vue` 里，**改首页必然影响所有页面的外框**——这一点在提问时就告诉了用户。

### 第 2 步：核对真实契约
界面上每个要显示的数字，都追溯到**后端真实返回的字段名**。前端 api 文件的注释、后端 VO 类、已有页面的调用方式，三处对上才算核实。
- **案例**：首页 7 张卡片逐一核到 `TimeBlockSummaryVO`、`DailyTaskVO`、`DailyStatsVO`、`DailyCalendarVO`、`StatsOverviewVO`、`PlanVO` 等真实 VO，结论是"现有接口全覆盖，不动后端"。如果没有这一步，很可能凭印象去加接口。
- **反例**：登录页改版时后端 `/api/auth/register` 只收 username/password/nickname，没有邮箱字段——这是读了 `RegisterRequest.java` 才发现的，于是变成了要问用户的问题。

### 第 3 步：找冲突，只问决定性的问题
**必须问的三类**：
1. 文字规格与原型图互相矛盾；
2. 规格超出系统现有能力（如后端没有对应字段 / 接口）；
3. 要动的文件在红线内。

**不要问的**：能自己读代码查到的；用户已在固定风格里给死的（颜色、圆角、字体）。

**提问格式**：每题给推荐项并说明代价，控制在 4 题左右。
- 案例（首页 4 问）：品牌名「拾光笔记」vs「Time Planner」；菜单按原型 8 项还是文字 6 项；数据接真实接口还是静态示例；背景图怎么出。
- 案例（登录页）：其中一个选项明确写了"触碰认证模块红线，不建议"，用户选了它之后才动后端。

### 第 4 步：给文件级改动清单，确认后落地
列清"改哪些文件、每个文件改什么、新增什么"，用户确认后再动手。
git 提交时**「纯新增」与「修改已有文件」分开提交**。

---

## 3. 改动边界

| 类别 | 范围 | 规则 |
|---|---|---|
| 可直接改 | `pom.xml`、`application.yml`、前端 router、`MainLayout` 菜单、`db/` 下新增脚本 | 属于接入点 |
| 需用户授权 | `AuthController`、`JwtUtil`、`CryptoConfig`、`PermissionInterceptor`、`RbacService` | 已验证代码；发现 bug 单独报备，不顺手改 |
| 已解除 | 登录注册页 + 注册接口的 email 部分 | 2026-12-02 用户授权改版，此后不再受限 |
| 创新盘新代码 | 一律放 `com.timeplanner.plan.*` 新包 | 不混入基础盘 |

其他硬约束：不新增 npm / Maven 依赖（除非先问）；需求冻结点后新想法进 backlog，"顺手加上"一律拒绝。

---

## 4. 写代码的标准

1. **能不改后端就不改后端**。先用现有接口，确有缺口再提。
2. **改已有函数只做向后兼容**。案例：给 7 个 api 函数加可选 `config` 参数，老调用方不受影响。
3. **不引入新依赖**。环形图、图标都用 SVG 手写，`package.json` 零改动。
4. **复用已有资产**，不重复造。当前可复用：`src/styles/shiguang.css`（设计令牌、`.sg-card`、花瓣动画）、`components/sg/SgIcon.vue`（手绘图标）、`assets/bg-home.webp`（全局背景，由 `MainLayout` 统一提供）。
5. **一次只做一页**，用户说"仅做首页"就只做首页。
6. **口径写清楚**。卡片上的指标名要与真实计算口径一致。案例：「本周计划 %」实际是"截至今天、有清单日子的总完成率"，副标题写明「本周清单完成率」，不冒充学习计划完成率。
7. 同一个文件的多处修改**串行**执行。并行 Edit 同一文件会互相覆盖，而工具仍报成功。

---

## 5. 验证标准："构建成功"只是及格线

| 层 | 必须看到 | 不能只看 |
|---|---|---|
| 后端 | 日志里的 `BUILD SUCCESS` 字样；改了测试则看 `Tests run` 数字 | 后台任务的 exit code（管道会吞掉真实退出码） |
| 前端 | 日志里搜 `didn't resolve` / warning；打开 `dist` 产物核对内容 | `built in xx s` |
| 数据库 | 迁移后用 `information_schema` 反查列和索引确实存在 | 命令没有报错 |
| 运行时 | 起前后端在浏览器里点一遍 | 上面三项都通过 |

**翻车记录（都是真实发生过的）**

- 登录页：`vite build` 显示成功，但 CSS 里 `url('@/assets/x')` 没被解析（项目没配 `@` 别名），运行时背景图 404。**发现时已是下一次任务**。
- 后端：后台编译任务报 exit code 0，读日志才发现是参数被 PowerShell 拆坏、根本没编译。
- 前端：构建报 "error during build"，代码没问题，是沙箱拦截了 Vite 清空 `dist`。

**做不到的必须明说**。例如首页至今只做了构建级验证，没有在浏览器里实测，交付时已明确标注，不能含糊成"已验证"。

---

## 6. 交付时要给的内容

1. 改了什么：文件清单，分"新增 / 重写 / 小改"。
2. 你做的假设和口径（尤其是指标的计算口径）。
3. 验证结果：每项写了什么命令、看到什么，**哪些没验证**。
4. 风险与下一步，按优先级排序。
5. 可直接打开的预览物（如有）。

---

## 7. 本机环境坑（操作手册，均在 Windows + PowerShell 下）

- **PowerShell 直接输出常为空**：输出重定向到临时文件，再用 Read 读。
- **Bash 工具 PATH 已坏**（连 `ls` 都没有）：用 PowerShell。
- **跑 Maven**：Bash 的 mvn 不可用，用 IDEA 自带 JBR 直调 Maven Launcher。三个 `-D` 参数缺一不可；**含空格的路径必须整体加引号**（`"-Dmaven.home=$mvn"`）；**先 `Set-Location` 到后端目录**，否则找不到 POM。完整命令见 `MEMORY.md`「跑 mvn 的可靠姿势」。
- **构建前端前先把 `dist` 移走**：沙箱会拦截 Vite 批量删除（`dist/assets` 超过 50 个文件时构建直接报错）。
- **沙箱里 `Remove-Item` 静默无效**：要"删除"就用 `Move-Item` 挪到 `D:\Course\毕设\_old_build\`，由用户手动清理。
- **CSS 里引用图片用相对路径**（`../assets/x.webp`），不要用 `@/`。
- **mysql CLI 用长参数**：`--host=127.0.0.1 --port=3307 --user=root --password=root --database=time_planner`。库在 3307（phpStudy）。
- **启动后端显式指定端口** `--server.port=8080`，否则宿主注入的端口会导致启动失败。
- **AI 生成的图片**右下角有「AI生成」水印，用作背景前需裁切或修补；PNG 转 WebP（2.5 MB → 约 220 KB）。Pillow 在托管 venv：`C:\Users\31901\.workbuddy\binaries\python\envs\default\Scripts\python.exe`。
- Java 用 IDEA 自带 JBR：`D:\Course\IDEA\IntelliJ IDEA 2024.1\jbr\bin\java.exe`（`JAVA_HOME` 已失效）。

---

## 8. 接手时的当前状态（2026-12-02）

**仓库**：`D:\Course\毕设`，前后端同一仓库。

**未提交的改动**（12 个修改 + 4 处新增，全部未 commit）：
- 前端 `time-planner-web/src/`：`api/dailyTask.js`、`api/plan.js`、`api/stats.js`、`api/timeBlock.js`、`layouts/MainLayout.vue`、`main.js`、`views/DashboardView.vue`、`views/LoginView.vue`
- 后端 `time-planner/`：`AuthController.java`、`dto/RegisterRequest.java`、`entity/User.java`、`resources/db/schema.sql`
- 新增：`src/assets/*.webp`（3 张）、`src/components/sg/SgIcon.vue`、`src/styles/shiguang.css`、`resources/db/schema_auth_email.sql`

**注册接口契约已变**：`POST /api/auth/register` 现在收 `email / password / confirmPassword / nickname`，不再收 `username`（由邮箱前缀自动生成）；登录兼容"用户名或邮箱"；`user` 表新增 `email` 列与唯一键 `uk_user_email`，本机 3307 已迁移。

**已知待办**
1. 首页与全局框架未做浏览器实测（只过了构建）。
2. 顶栏搜索跳到 `/daily-task?q=`，`DailyTaskView` 还没有读取这个参数。
3. 品牌名不一致：登录页「拾光笔记」，顶栏「Time Planner」（用户知情选择，答辩前建议统一）。
4. `_old_build/` 目录可手动删除。
5. 注册→登录全链路（含邮箱前缀生成用户名的边界情况）建议手工走一遍。

**后续模块页改版**：其他模块页面与首页共用背景，只需用 `.sg-card` / `.sg-btn` / `SgIcon` 重写各页内容，外框不用再动。

---

## 9. 自检清单（每次交付前过一遍）

- [ ] 改动涉及的页面、api、router、后端 VO 都读过真实文件
- [ ] 每个显示的数据都能指出来自哪个接口的哪个字段
- [ ] 规格冲突、超出能力、触碰红线三类问题已问过用户
- [ ] 没有新增依赖；改已有函数保持向后兼容
- [ ] 没有动用户没让动的页面
- [ ] 验证读了日志关键行和产物内容，不只是"构建成功"
- [ ] 没验证的部分在交付说明里写明了
- [ ] 临时文件已挪到 `_old_build/`，根目录没有残留
- [ ] 工作日志已追加到 `.workbuddy/memory/当日.md`
