# time-planner · 工程骨架使用说明

> 基于大语言模型的个人时间管理与任务规划系统 —— 后端工程（CP-1 阶段）

## 当前状态（CP-1 目标）

- [x] Spring Boot 3.3 + JDK 17 + MyBatis-Plus + MySQL 骨架
- [x] `GET /api/auth/ping` 健康检查接口
- [x] 用户表 + 画像表建表 SQL
- [x] 注册 / 登录接口（BCrypt 密码哈希 + JWT 签发）

## 快速启动（本机已验证可用，推荐）

在本目录打开 PowerShell，执行：

```powershell
.\run.ps1
```

脚本会自动指定可用的 JDK 17、检查 8080 端口占用、打包并启动。看到 `Started TimePlannerApplication` 即成功。

> 若提示禁止运行脚本，先执行一次：`Set-ExecutionPolicy -Scope Process Bypass`

### 生成器取值与冒烟注意

- 生成器开关 `timeplanner.plan.generator`：`application.yml` 默认 **rule**（离线闭环）；环境变量 `TIMEPLANNER_PLAN_GENERATOR` 可覆盖为 llm。
- **冒烟 / 跑批前先确认 generator 取值**，避免本机残留环境变量导致"以为在跑 RULE 实际走了 LLM"（真实踩过）：
  - `run.ps1` 启动时会打印生效取值与来源；也可用 `.\run.ps1 -Generator rule`（或 `llm`）显式指定，只影响本进程。
  - 手动确认：`[Environment]::GetEnvironmentVariable('TIMEPLANNER_PLAN_GENERATOR','User')`。
  - 清除本机用户级残留：`[Environment]::SetEnvironmentVariable('TIMEPLANNER_PLAN_GENERATOR',$null,'User')`，**删后重启 IDE / 终端才生效**。
- 30 用例 LLM 基线跑批（需 `DEEPSEEK_API_KEY`，与上面环境变量无关，测试内显式 `generator=llm`）：
  `mvn -B surefire:test -Dtest=LlmBatchRunnerTest -Dllm.batch=true`（v2 基线为 `LlmV2BatchRunnerTest`，同理加 `-Dllm.batch=true`）。

接口验证：

```powershell
curl http://localhost:8080/api/auth/ping
```

## 启动步骤（手动方式）

### 1. 安装 JDK 17

推荐二选一：
- **IDEA 自带下载**：IntelliJ IDEA → File → Project Structure → SDK → Add SDK → Download JDK → 选 Temurin 17
- 或从 https://adoptium.net 下载 Temurin 17 安装，并配置 `JAVA_HOME`

> 你机器当前 `JAVA_HOME` 指向已卸载的旧 Eclipse JVM，需要重新设置。

### 2. 建数据库

phpStudy 启动 MySQL 后，用命令行或 phpStudy 的数据库工具执行：

```
source D:/Course/毕设/time-planner/src/main/resources/db/schema.sql
```

或直接把 `schema.sql` 内容粘贴到客户端执行。

### 3. 修改数据库密码

`src/main/resources/application.yml` 中 `spring.datasource.password` 默认 `root`，按 phpStudy 实际密码修改。

### 4. 启动

IDEA 打开本项目（Maven 自动下载依赖，首次需几分钟），运行 `TimePlannerApplication`。

### 5. 验证（CP-1 达标标准）

浏览器或 PowerShell 依次测试：

```powershell
# ① 健康检查
curl http://localhost:8080/api/auth/ping

# ② 注册
curl -X POST http://localhost:8080/api/auth/register -H "Content-Type: application/json" -d '{\"username\":\"test01\",\"password\":\"123456\"}'

# ③ 登录（返回 token 即达标）
curl -X POST http://localhost:8080/api/auth/login -H "Content-Type: application/json" -d '{\"username\":\"test01\",\"password\":\"123456\"}'
```

登录返回 JWT token → **CP-1 检查点通过** ✅

## 包结构

```
com.timeplanner
├── TimePlannerApplication   启动类
├── common                   统一响应 Result / 全局异常
├── config                   配置类（密码编码器）
├── controller               接口层
├── dto                      请求/响应对象
├── entity                   数据库实体
├── mapper                   MyBatis-Plus Mapper
└── util                     工具（JWT）
```

## 后续迭代顺序（对应排期）

1. ~~用户与认证~~（本阶段）
2. 时间分类 + 时间块 CRUD（模块 B）
3. 每日清单 + 打卡（模块 C）
4. 统计聚合（模块 F）
5. LLM 计划生成（模块 D，引入 Spring AI）
6. 计划拆分下发 + 滚动重规划（模块 E）
