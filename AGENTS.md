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

Indent Java with four spaces and TypeScript with two. Use PascalCase for Java classes and React components, camelCase for methods and variables, and kebab-case for hooks such as `use-start-session.ts`.

Keep features independent. Import entities through public entry points such as `@/entities/session`. Customize registry components through composition. Document unavoidable edits in `src/components/assistant-ui/LOCAL_CHANGES.md`.

## Testing Guidelines

Name JUnit Jupiter tests `*Test.java` under `src/test/java/`. WebAgent integration tests require PostgreSQL schema creation privileges and `WEBAGENT_TEST_DATABASE_PASSWORD` in the shell. They ignore `.env`.

Place Vitest `*.test.ts` files beside the code they cover. Run tests in a full checkout. The A2UI parity test compares three backend schemas byte-for-byte with `@a2ui/web_core`. No coverage threshold is configured.

## Commit & Pull Request Guidelines

Use a type prefix followed by a concise Chinese summary. Existing commits use `feat:` and `docs:`. In PRs, describe the change, link related issues, list checks run, and include screenshots for visible UI changes.
