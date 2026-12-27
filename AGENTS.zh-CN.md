# 仓库贡献指南

[English](./AGENTS.md)

## 项目结构与模块划分

- `backend/agent/` 是 Maven 父工程，统一构建 `webagent`（提供对话 API 的 Spring Boot 主服务）和 `meetingroom`（在主服务进程内运行的会议室预订工具）。快递助手 `expressagent` 是独立的 A2A 服务，需单独构建。
- 各 Java 模块的源码位于 `src/main/java/com/dzc/`，配置和提示词位于 `src/main/resources/`，测试代码和测试数据位于 `src/test/`。
- `frontend/agent/` 是使用 React 和 TypeScript 开发的前端。页面放在 `src/features/`，领域状态放在 `src/entities/`，协议映射放在 `src/adapters/`，静态资源放在 `public/`。

## 构建、测试与本地开发

开发环境需要 JDK 21、Maven、Node.js 和 npm。若 `backend/agent/` 下尚无本地配置，将 `.env.example` 复制为 `.env`，填写开发环境的 `OPENAI_*` 和 `WEBAGENT_DB_*`。将 `NACOS_SERVER_ADDR` 留空即可关闭服务发现。请勿将凭据提交到 Git。

### 后端（在 `backend/agent/` 下执行）

- `mvn -B spring-boot:run -pl meetingroom,webagent` 启动 WebAgent，默认端口为 18080。
- `mvn -B test -pl webagent -am` 运行 WebAgent 和会议室模块的测试。`mvn -B package` 将这两个模块分别打成 JAR 包。
- `mvn -B -f expressagent/pom.xml test` 运行快递助手的测试。将末尾的 `test` 换成 `package` 即可打包，换成 `spring-boot:run` 即可启动服务。

### 前端（在 `frontend/agent/` 下执行）

- `npm ci` 按锁文件安装依赖。`npm run dev` 启动 Vite 开发服务器，默认端口为 5173。
- `npm run typecheck`、`npm run lint` 和 `npm test` 分别执行 TypeScript 类型检查、Oxlint 静态检查和 Vitest 测试。
- `npm run build` 构建前端，并检查打包后的代码块之间是否存在循环依赖。

## 代码风格与命名规范

编写或审查代码前，阅读并遵循与当前任务相关的[项目编码规范](docs/conventions/)。涉及 Java 时，阅读 [java.md](docs/conventions/java.md)。涉及 Spring Boot 时，还需阅读 [spring-boot.md](docs/conventions/spring-boot.md)。

Java 使用 4 个空格缩进，TypeScript 使用 2 个空格。Java 类名和 React 组件名使用大驼峰命名法（PascalCase），方法名和变量名使用小驼峰命名法（camelCase）。Hook 文件名使用短横线分隔小写单词，如 `use-start-session.ts`。固定文案按 [java.md](docs/conventions/java.md) 的命名占位符模板规范拼装：模板放在模块 `template` 包下的无状态独立类中，使用 Java 文本块配合 `${name}` 占位符和 Spring 的 `PropertyPlaceholderHelper`，不要用 `StringBuilder` 逐段拼接，也不要引入 ST4、Thymeleaf 等依赖。

各功能模块保持独立，避免相互导入。通过 `@/entities/session` 等公共入口导入实体模块。定制界面时，优先组合使用已有组件。确需修改组件库生成的文件时，在 `src/components/assistant-ui/LOCAL_CHANGES.md` 中记录改动。

## 测试规范

JUnit Jupiter 测试文件按 `*Test.java` 命名，放在 `src/test/java/` 下。运行 WebAgent 集成测试前，确保 PostgreSQL 测试用户有创建独立 schema 的权限，并在当前终端设置环境变量 `WEBAGENT_TEST_DATABASE_PASSWORD`。集成测试不会读取 `.env`。

Vitest 测试文件按 `*.test.ts` 命名，与被测代码放在同一目录。请在完整仓库中运行测试。A2UI 一致性测试会逐字节比对后端的三份 JSON Schema 与 `@a2ui/web_core` 中的对应文件。项目目前未设置测试覆盖率门槛。

## 提交与拉取请求（PR）

提交信息以类型前缀开头，后接简短的中文摘要。现有提交使用了 `feat:` 和 `docs:`。提交 PR 时，请说明改动内容，附上相关 Issue 的链接，并列出已执行的检查。若界面外观有变化，请附上截图。

## Obsidian 知识库

与本工作区绑定的 Obsidian 知识库位于本仓库之外：

- vault 根目录：`D:\Obsidan`，即 Obsidian 中已注册的库。目录名是 `Obsidan`，不是 `Obsidian`。
- 笔记目录：`D:\Obsidan\Dzc`。知识库正文都在这里，包括 `欢迎.md`。新笔记写入此目录。
- Git：vault 根目录是一个 Git 仓库，远程地址为 `https://gitee.com/Dzc1623792752/obsidian.git`。

`obsidian` 命令不在 `PATH` 中。调用 Obsidian 自带的 CLI 时请使用完整路径 `C:\Program Files\Obsidian\Obsidian.com`。该 CLI 需在 Obsidian 设置（Settings > General > Advanced）中开启。若提示 CLI 未启用，请直接以 Markdown 文件的方式读写笔记，不要修改 Obsidian 的配置。
