# Repository Guidelines

## Project Structure & Module Organization

- `backend/agent/` contains the Maven parent. It builds `webagent` (Spring Boot chat API) and `meetingroom` (in-process booking tools). Build `expressagent`, the standalone A2A parcel service, separately.
- Each Java module keeps code in `src/main/java/com/dzc/`, configuration and prompts in `src/main/resources/`, and tests and fixtures in `src/test/`.
- `frontend/agent/` contains the React and TypeScript client. Look in `src/features/` for screens, `src/entities/` for domain state, `src/adapters/` for protocol mappings, and `public/` for static assets.

## Build, Test, and Development Commands

Use JDK 21, Maven, Node.js, and npm. In `backend/agent/`, copy `.env.example` to `.env` if absent. Set `OPENAI_*` and `WEBAGENT_DB_*` for development. Leave `NACOS_SERVER_ADDR` empty to disable discovery. Keep credentials out of Git.

### Backend (`backend/agent/`)

- `mvn -B spring-boot:run -pl meetingroom,webagent` starts WebAgent on port 18080.
- `mvn -B test -pl webagent -am` tests WebAgent and MeetingRoom. `mvn -B package` builds their JARs.
- `mvn -B -f expressagent/pom.xml test` tests ExpressAgent. Replace `test` with `package` to build it or `spring-boot:run` to start it.

### Frontend (`frontend/agent/`)

- `npm ci` installs locked dependencies. `npm run dev` starts Vite on port 5173.
- `npm run typecheck`, `npm run lint`, and `npm test` run TypeScript, Oxlint, and Vitest checks.
- `npm run build` builds the client and checks for circular chunk dependencies.

## Coding Style & Naming Conventions

Before writing or reviewing code, read and follow the relevant [project conventions](docs/conventions/). For Java work, read [java.md](docs/conventions/java.md). For Spring Boot work, also read [spring-boot.md](docs/conventions/spring-boot.md).

Indent Java with four spaces and TypeScript with two. Use PascalCase for Java classes and React components, camelCase for methods and variables, and kebab-case for hooks such as `use-start-session.ts`. Assemble fixed text with named-placeholder templates as described in [java.md](docs/conventions/java.md): keep templates in a stateless class under the module's `template` package, use Java text blocks with `${name}` placeholders and Spring's `PropertyPlaceholderHelper`, and avoid `StringBuilder` concatenation or ST4/Thymeleaf dependencies.

Keep features independent. Import entities through public entry points such as `@/entities/session`. Customize registry components through composition. Document unavoidable edits in `src/components/assistant-ui/LOCAL_CHANGES.md`.

## Testing Guidelines

Name JUnit Jupiter tests `*Test.java` under `src/test/java/`. WebAgent integration tests require PostgreSQL schema creation privileges and `WEBAGENT_TEST_DATABASE_PASSWORD` in the shell. They ignore `.env`.

Place Vitest `*.test.ts` files beside the code they cover. Run tests in a full checkout. The A2UI parity test compares three backend schemas byte-for-byte with `@a2ui/web_core`. No coverage threshold is configured.

## Commit & Pull Request Guidelines

Use a type prefix followed by a concise Chinese summary. Existing commits use `feat:` and `docs:`. In PRs, describe the change, link related issues, list checks run, and include screenshots for visible UI changes.

## Obsidian Knowledge Base

The Obsidian knowledge base bound to this workspace lives outside the repository:

- Vault root: `D:\Obsidan`, the vault registered in Obsidian. The folder is named `Obsidan`, not `Obsidian`.
- Note directory: `D:\Obsidan\Dzc`. The knowledge base content lives here, including `欢迎.md`. Write new notes into this directory.
- Git: the vault root is a Git repository whose remote is `https://gitee.com/Dzc1623792752/obsidian.git`.

`obsidian` is not on `PATH`. Call the bundled CLI by its full path, `C:\Program Files\Obsidian\Obsidian.com`. The CLI must be enabled in Obsidian under Settings > General > Advanced. If it reports that the CLI is not enabled, read and write the notes as plain Markdown files instead of changing the Obsidian configuration.
