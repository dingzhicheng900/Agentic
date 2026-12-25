# Agentic

WebAgent 提供登录、会话、历史回放与流式对话。会议室助手在 WebAgent 进程内运行。快递助手可单独启动，通过 Nacos 发布 A2A 卡片供 WebAgent 发现。

| 目录 | 职责 | 本机入口 |
| --- | --- | --- |
| [frontend/agent](frontend/agent) | React 和 Vite 前端 | [会话页面](http://localhost:5173) |
| [backend/agent/webagent](backend/agent/webagent) | Spring Boot 主服务 | [接口文档](http://localhost:18080/docs) · [健康检查](http://localhost:18080/api/actuator/health) |
| [backend/agent/meetingroom](backend/agent/meetingroom) | 会议室工具、预订和会话续接 | 由 WebAgent 加载 |
| [backend/agent/expressagent](backend/agent/expressagent) | 独立的快递查询服务，内置演示轨迹 | [A2A 卡片](http://127.0.0.1:18083/.well-known/agent-card.json) |

## 本地开发

使用 JDK 21、系统 Maven 和 Node.js。迁移验证使用 Maven 3.9.16、Node.js 24.22.3 与 npm 12.2.3。IDEA 导入 [后端父 POM](backend/agent/pom.xml)，另行链接 [快递服务 POM](backend/agent/expressagent/pom.xml)。前端以 [package.json](frontend/agent/package.json) 为入口。

### 启动 WebAgent

在仓库根目录打开 PowerShell。首次配置时复制[后端模板](backend/agent/.env.example)，已有配置会保留。

```powershell
Set-Location backend/agent
if (-not (Test-Path -LiteralPath .env)) { Copy-Item -LiteralPath .env.example -Destination .env }
```

填写 `OPENAI_API_KEY`、`OPENAI_BASE_URL`、`OPENAI_MODEL` 和 `WEBAGENT_DB_*`。请指定自己的开发数据库，默认库名为 `agent`。服务会在启动时执行 [schema.sql](backend/agent/webagent/src/main/resources/schema.sql)。只运行主助手与会议室助手时，清空模板中的 `NACOS_SERVER_ADDR`。

在同一终端执行以下命令。IDEA 直接启动时也将工作目录设为 `backend/agent`。工作区、会话状态和日志默认保存在该目录下的 `webagent-data/`。

```powershell
mvn -B spring-boot:run -pl meetingroom,webagent "-Dspring-boot.run.jvmArguments=-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"
```

### 启动前端

从仓库根目录另开终端。首次安装或锁文件更新后执行 `npm ci`。

```powershell
Set-Location frontend/agent
npm ci
npm run dev
```

前端默认使用浏览器当前主机的 18080 端口。页面与接口统一用 localhost 或统一用 127.0.0.1，避免登录 Cookie 跨站失效。自定义接口地址见[前端模板](frontend/agent/.env.example)，更换前端来源时同步调整后端 CORS 白名单。

### 按需启动快递助手

两端共用 `backend/agent/.env`。先配置 `NACOS_SERVER_ADDR`、凭据和开发命名空间，空命名空间会使用 public。先启动快递服务，再启动 WebAgent 以便发现卡片。演示数据可用单号 `SF1234567890` 验证。

```powershell
Set-Location backend/agent
mvn -B spring-boot:run -f expressagent/pom.xml "-Dspring-boot.run.jvmArguments=-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8"
```

## 测试和打包

每段命令均从仓库根目录开始。先确认待构建目录没有运行中的开发实例。需要保留实例时，使用独立检出的副本。WebAgent 集成测试从环境变量读取 `WEBAGENT_TEST_DATABASE_PASSWORD`，连接地址与用户可通过 `WEBAGENT_TEST_DATABASE_URL`、`WEBAGENT_TEST_DATABASE_USERNAME` 指定。使用允许创建独立 schema 的测试库。

```powershell
Set-Location backend/agent
mvn -B test -pl webagent -am
mvn -B -f expressagent/pom.xml test
mvn -B package
mvn -B -f expressagent/pom.xml package
```

父工程聚合 meetingroom 和 webagent。expressagent 继承公共配置并独立构建。WebAgent 内的 A2A 协议示例单独运行 `mvn -B -f webagent/examples/a2a-1.0/pom.xml test`。真实 Nacos 测试需要专用测试命名空间，详见[快递服务说明](backend/agent/expressagent/README.md)。

```powershell
Set-Location frontend/agent
npm ci
npm run typecheck
npm test
npm run lint
npm run build
```

前端生产构建会检查 chunk 循环依赖。A2UI 一致性测试直接读取后端的三份 JSON 文件，请在完整仓库中运行。仓库根目录的 [.gitattributes](.gitattributes) 保护这些文件的字节内容。[.gitignore](.gitignore) 统一管理构建产物、本地配置和运行数据。

## 维护资料

- [数据库与消息存储](backend/agent/webagent/docs/database.md)
- [会议室委派](backend/agent/webagent/docs/meeting-room-delegation.md)
- [日志、指标与链路追踪](backend/agent/webagent/docs/observability.md)
- [前端组件维护约定](frontend/agent/src/components/README.md)
- [工程迁移验收报告](docs/工程迁移验收报告.md)

带日期的设计文档保留当时的设计背景，其中涉及的旧仓库约定和其他示例工程仅供追溯。日常启动和测试以本页为准。
