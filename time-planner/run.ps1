# time-planner 一键启动脚本（PowerShell）
# 背景：本机 JAVA_HOME 指向已失效的目录（D:\Course\Java\Java17 不存在），
#       PATH 里的 java.exe 又指向已卸载的旧 Eclipse JVM，直接跑 java/mvn 都会失败。
#      这里显式指定一个可用的 JDK 17，不动系统环境变量。
#
# 用法：
#   .\run.ps1            打包并启动
#   .\run.ps1 -SkipBuild 跳过打包，直接启动已存在的 jar
#   .\run.ps1 -Generator rule   显式指定生成器（llm|rule），只影响本进程，不写系统环境变量
#
# 停止服务：关闭本窗口即可；或在另一个 PowerShell 里执行
#   Get-NetTCPConnection -LocalPort 8080 -State Listen | ForEach-Object { Stop-Process -Id $_.OwningProcess -Force }

param([switch]$SkipBuild, [ValidateSet('llm', 'rule')][string]$Generator)

$ErrorActionPreference = "Stop"
$projectDir = $PSScriptRoot
Set-Location $projectDir

# 1) 定位 JDK 17（IDEA 自带 JBR，本机已验证为 17.0.10）
$jdk = "D:\Course\IDEA\IntelliJ IDEA 2024.1\jbr"
if (-not (Test-Path (Join-Path $jdk "bin\java.exe"))) {
    Write-Host "[错误] 未找到 JDK 17：$jdk" -ForegroundColor Red
    Write-Host "       请修改 run.ps1 里的 `$jdk，指向你的 JDK 17 安装目录" -ForegroundColor Yellow
    exit 1
}
$env:JAVA_HOME = $jdk

# 2) 端口占用检查
$busy = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
if ($busy) {
    Write-Host "[错误] 8080 端口已被占用（pid $($busy.OwningProcess)），请先停止旧进程再启动" -ForegroundColor Red
    exit 1
}

# 3) 数据库检查：3307 未监听会自动拉起 phpStudy 的 MySQL
#    （若后端先于数据库启动，连接池会一直报 Communications link failure，登录必 500）
$dbPort = 3307
$mysqld = "D:\Course\phpstudy_pro\phpstudy_pro\Extensions\MySQL8.0.12\bin\mysqld.exe"
$myIni = "D:\Course\phpstudy_pro\phpstudy_pro\Extensions\MySQL8.0.12\my.ini"
if (-not (Get-NetTCPConnection -LocalPort $dbPort -State Listen -ErrorAction SilentlyContinue)) {
    Write-Host "[提示] 未检测到 MySQL($dbPort)，正在拉起 phpStudy 的 MySQL 8.0.12..." -ForegroundColor Yellow
    if (Test-Path $mysqld) {
        Start-Process -FilePath $mysqld -ArgumentList "--defaults-file=$myIni" -WorkingDirectory (Split-Path $mysqld -Parent) -WindowStyle Hidden
        for ($i = 0; $i -lt 30; $i++) {
            Start-Sleep -Seconds 1
            if (Get-NetTCPConnection -LocalPort $dbPort -State Listen -ErrorAction SilentlyContinue) { break }
        }
    }
}
if (-not (Get-NetTCPConnection -LocalPort $dbPort -State Listen -ErrorAction SilentlyContinue)) {
    Write-Host "[错误] MySQL($dbPort) 未启动。请打开 phpStudy 启动 MySQL，或检查 $mysqld 是否存在" -ForegroundColor Red
    exit 1
}
Write-Host "MySQL($dbPort) 已就绪" -ForegroundColor Green

# 3.5) LLM 密钥检查：未注入 DEEPSEEK_API_KEY 时学习计划自动以 RULE 规则模式生成（离线闭环不受影响）
#      注入方式：系统环境变量，或在本窗口执行 $env:DEEPSEEK_API_KEY="sk-..." 后再运行本脚本
if (-not $env:DEEPSEEK_API_KEY) {
    Write-Host "[提示] 未检测到 DEEPSEEK_API_KEY，学习计划将使用 RULE 规则模式" -ForegroundColor Yellow
}

# 3.6) 生成器取值显式化：-Generator 显式指定（进程级）；未指定时打印当前生效来源，防止冒烟误走 LLM/RULE
#      优先级：-Generator 参数 > 用户/系统环境变量 TIMEPLANNER_PLAN_GENERATOR > application.yml 默认 rule
if ($Generator) {
    $env:TIMEPLANNER_PLAN_GENERATOR = $Generator
    Write-Host "生成器：$Generator（-Generator 参数显式指定）" -ForegroundColor Cyan
} elseif ($env:TIMEPLANNER_PLAN_GENERATOR) {
    Write-Host "[注意] 生成器：$env:TIMEPLANNER_PLAN_GENERATOR（来自环境变量 TIMEPLANNER_PLAN_GENERATOR；冒烟前请确认这是预期取值，可用 -Generator 覆盖）" -ForegroundColor Yellow
} else {
    Write-Host "生成器：rule（application.yml 默认值，离线闭环）" -ForegroundColor Cyan
}

# 4) 打包
if (-not $SkipBuild) {
    $mvn = "D:\Course\apache-maven-3.9.15-bin\apache-maven-3.9.15\bin\mvn.cmd"
    if (-not (Test-Path $mvn)) { $mvn = "mvn" }
    Write-Host "[1/2] 打包中（首次约 1-3 分钟）..." -ForegroundColor Cyan
    & $mvn -B -DskipTests package
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[错误] 构建失败，请查看上方 Maven 输出" -ForegroundColor Red
        exit $LASTEXITCODE
    }
}

# 5) 启动
Write-Host "[2/2] 启动中：http://localhost:8080/api/auth/ping" -ForegroundColor Green
& (Join-Path $jdk "bin\java.exe") -jar (Join-Path $projectDir "target\time-planner-0.0.1-SNAPSHOT.jar")
