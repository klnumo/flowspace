# Flowspace

A prototype platform for modelling and running BPMN 2.0 business processes, with tenant-scoped access through Keycloak and an AI pipeline that turns a text description into a validated BPMN draft.

![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3.3-6DB33F)
![Flowable 7](https://img.shields.io/badge/Flowable-7.0-blue)
![React + TypeScript](https://img.shields.io/badge/React-TypeScript-61DAFB)
![Docker Compose](https://img.shields.io/badge/Docker-Compose-2496ED)
[![CI](https://github.com/klnumo/flowspace/actions/workflows/ci.yml/badge.svg)](https://github.com/klnumo/flowspace/actions/workflows/ci.yml)

Diploma project (KazNU, 2026), built by a team of two. This is a study prototype, not a production system.

![Architecture](docs/images/diplom-architecture.png)

## Tech stack

| Area | Technologies |
| --- | --- |
| Backend | Java 21, Spring Boot 3.3, Spring Security (OAuth2 Resource Server), Flowable 7 (BPMN engine), Flyway, Spring Mail, PDFBox, Maven |
| Database | PostgreSQL 16 (H2 in tests) |
| Auth | Keycloak 26, OIDC Authorization Code + PKCE, JWT with a `tenant_id` claim |
| AI | Any OpenAI-compatible API (presets for Groq, Gemini, OpenRouter, Ollama), JSON Schema validation of the DSL |
| Frontend | React 19, TypeScript, Vite, bpmn-js, oidc-client-ts, PWA shell |
| Monitoring | Spring Boot Actuator, Micrometer, Prometheus, Grafana (provisioned dashboard) |
| Delivery | Docker, Docker Compose (development and production stacks), nginx with TLS, backup scripts, Jenkinsfile, Helm chart, k6 smoke test, GitHub Actions |
| Tests | JUnit 5, Spring Boot Test, Testcontainers (PostgreSQL) |

## Features

What is implemented in this repository:

- **Process definitions.** Upload BPMN 2.0 XML, list published processes, browse versions and the XML of a version (`/api/v1/process-definitions`).
- **Process execution.** Start an instance with variables, view instance state and a diagram with completed and active elements highlighted (`/api/v1/process-instances`).
- **Task inbox.** List and search tasks of the current user and of the user's candidate groups, claim, unclaim and complete them with form values (`/api/v1/tasks`).
- **Collaboration.** Delegate a task to a colleague and return it, comments and file attachments on tasks and instances (`/api/v1/tasks/{id}/delegate`, `/comments`, `/attachments`).
- **Deadlines and escalation.** Due dates on user tasks with reminders and escalation of overdue tasks to a user or group.
- **Automatic steps.** Service steps in the BPMN, including generation of a PDF document (PDFBox).
- **Notifications.** In-app notifications and e-mail copies over SMTP (`/api/v1/notifications`); the development stack sends mail to a Mailpit test inbox.
- **Profiles and tariffs.** User profile, preferences and own processes (`/api/v1/me`), list of colleagues, demonstration tariff plans with limits (`/api/v1/billing`, no real payments).
- **Forms from BPMN metadata.** Start and task forms are rendered from field metadata stored in the BPMN (string, number, integer, date, boolean, enum).
- **Multi-tenancy.** The tenant is read only from a verified JWT claim (`TenantIdResolver`), and every Flowable query is filtered by it.
- **AI draft pipeline.** Text description, then LLM, then JSON DSL, then JSON Schema and semantic validation, then BPMN 2.0 XML (`/api/v1/ai/process-drafts`, `/refine`). An invalid draft is sent back to the model with the validation errors (configurable number of retries). The draft is never published automatically.
- **BPMN import** with validation (`/api/v1/bpmn-imports`).
- **Analytics.** Task duration statistics (average, median, max) and overdue tasks for a period, CSV export (`/api/v1/analytics`), with a configurable row limit.
- **Audit log** endpoint (`/api/v1/audit`).
- **Web UI.** BPMN editor with a restricted palette, process templates, import of Camunda/Bizagi files, export to BPMN, SVG, PNG and PDF, form and variables editor, task inbox with comments and files, instance diagram, analytics dashboard, audit screen, profile and plans pages, onboarding, several colour themes, Russian, Kazakh and English UI, PWA manifest and service worker.
- **Observability.** `/actuator/prometheus` with Flowable metrics (protected by its own Basic Auth account in production), liveness and readiness probes, a Prometheus container and a provisioned Grafana dashboard.
- **Delivery.** Dockerfiles for backend and frontend, Docker Compose for local development, a separate production stack (`docker-compose.prod.yml`: nginx with TLS, `prod` Spring profile with start-up safety checks, Keycloak on PostgreSQL, a realm without demo users, resource limits), backup and restore scripts, Jenkins pipeline, Helm chart (2 replicas each, readiness and liveness probes, secrets from values), k6 smoke test of the health endpoint.

Known limits: the tariffs are a demonstration without payments. The production stack was checked only locally with a self-signed certificate, and the Helm chart and the Jenkins pipeline were not run on a real cluster or Jenkins controller.

## Project structure

```text
flowspace/
├── software/
│   ├── backend/            # Spring Boot + Flowable API (Maven)
│   │   ├── keycloak/       # Keycloak image with the realm to import
│   │   ├── scripts/        # ai-eval.sh: evaluation of the AI pipeline against a real LLM
│   │   └── src/
│   └── frontend/           # React + Vite SPA
├── infra/
│   ├── helm/flowspace/     # Helm chart
│   ├── k6/                 # k6 smoke test
│   ├── monitoring/         # Prometheus and Grafana images, dashboard, provisioning
│   ├── prod/               # production PostgreSQL image and preflight check
│   └── backup/             # backup and restore scripts, systemd timer
├── docker-compose.yml              # development: PostgreSQL, Keycloak, backend, frontend, Mailpit, Prometheus, Grafana
├── docker-compose.local-auth.yml   # fallback mode with Basic Auth instead of Keycloak
├── docker-compose.prod.yml         # production stack (see DEPLOY.md)
├── DEPLOY.md                       # deployment guide (in Russian)
├── Jenkinsfile
├── .env.example                    # development variables
├── .env.prod.example               # production variables
└── .github/workflows/ci.yml
```

## Running locally

### Full stack with Docker Compose

```bash
cp .env.example .env   # then change the passwords
docker compose up --build
```

| Service | URL |
| --- | --- |
| Web UI | http://localhost:5173 |
| Backend API | http://localhost:8080 |
| Keycloak admin | http://localhost:8081/admin |
| Mailpit (test inbox for e-mail notifications) | http://localhost:8025 |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 |

Keycloak imports the `process-platform` realm on start (about 40 seconds on the first run). Sign in with a demo user (tenant `demo`): `student` (all rights and organisation admin), `methodist` and `dean` (approvers in the sample processes) or `viewer` (read only). Their passwords are `KC_DEMO_STUDENT_PASSWORD`, `KC_DEMO_METHODIST_PASSWORD`, `KC_DEMO_DEAN_PASSWORD` and `KC_DEMO_VIEWER_PASSWORD` from `.env`.

Fallback mode without Keycloak (demo Basic Auth, for local debugging only):

```bash
docker compose -f docker-compose.yml -f docker-compose.local-auth.yml up -d --build
```

### Production deployment

`docker-compose.prod.yml` is a separate stack for one server: only nginx (80/443) is published, the Keycloak admin console and Grafana listen on `127.0.0.1`, PostgreSQL is on an internal network. Variables are in [`.env.prod.example`](.env.prod.example), the step-by-step guide (in Russian) is [DEPLOY.md](DEPLOY.md). It has not been deployed to a real server yet.

```bash
cp .env.prod.example .env.prod   # fill in every CHANGE_ME
bash infra/prod/preflight.sh
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build
```

### Backend and frontend separately

Requirements: JDK 21, Maven 3.9+, Node.js 20.19+, npm 10+, Docker.

```bash
cd software/backend
export DB_PASSWORD=changeme-db KEYCLOAK_ADMIN_PASSWORD=changeme-keycloak-admin
docker compose up -d postgres                     # compose.yaml in this folder
docker compose -f compose.keycloak.yaml up -d     # optional, local Keycloak
mvn spring-boot:run
```

```bash
cd software/frontend
cp .env.example .env.local
npm ci
npm run dev
```

### Environment variables

All secrets come from the environment. See [`.env.example`](.env.example) (development) and [`.env.prod.example`](.env.prod.example) (production) for the full list.

| Variable | Purpose |
| --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL connection |
| `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_JWK_SET_URI` | JWT validation |
| `KEYCLOAK_ADMIN_PASSWORD`, `KC_DEMO_*_PASSWORD` | Keycloak admin and demo users |
| `GRAFANA_ADMIN_PASSWORD` | Grafana admin |
| `LOCAL_AUTH_ENABLED`, `LOCAL_AUTH_PASSWORD` | Fallback Basic Auth (off by default) |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `MAIL_FROM` | E-mail notifications (empty host = off) |
| `METRICS_PASSWORD`, `CORS_ALLOWED_ORIGINS` | Production: Prometheus scrape account, allowed browser origins |
| `ESCALATION_ENABLED`, `ATTACHMENT_MAX_BYTES`, `DEFAULT_PLAN`, `BILLING_ENFORCED` | Escalation, attachment size limit, demo tariffs |
| `AI_PROVIDER`, `GROQ_API_KEY`, `GEMINI_API_KEY`, `OPENROUTER_API_KEY`, `AI_BASE_URL`, `AI_MODEL`, `AI_API_KEY` | AI provider. Without a key the rest of the platform works normally |

## Tests

```bash
cd software/backend && mvn test
cd software/frontend && npm run build && npm run lint
```

Backend tests in `software/backend/src/test`:

- `ProcessExecutionH2IntegrationTest`, `InstanceDiagramH2IntegrationTest`, `ProcessAnalyticsH2IntegrationTest`, `ProcessAnalyticsLimitH2IntegrationTest`, `AuditLogH2IntegrationTest`, `TaskSearchH2IntegrationTest`, `PlatformFeaturesH2IntegrationTest`: end-to-end flows on H2 (including delegation, comments, attachments, escalation, notifications and tariffs).
- `ProcessExecutionIntegrationTest`, `TaskSearchPostgresIntegrationTest`: the same flows on PostgreSQL via Testcontainers (skipped when Docker is not available).
- `FeatureApiWebTest`: HTTP level of the new endpoints (security rules, status codes, downloads).
- `SecurityConfigurationTest`, `TenantIdResolverTest`, `ActuatorAndCorsSecurityH2IntegrationTest`, `ClosedMetricsH2IntegrationTest`, `ProductionSafetyCheckTest`: security, tenant isolation, metrics endpoint, CORS and production start-up checks.
- `BpmnDeploymentValidatorTest`, `EmailNotifierTest`: automatic steps validation and e-mail notifications.
- `ProcessDslValidatorTest`, `ProcessDslToBpmnTransformerTest`, `BpmnToDslConverterTest`, `ProcessDraftServiceTest`, `DraftPromptsTest`, `FormMetadataParserTest`, `BpmnImportServiceTest`: unit tests of the AI pipeline and BPMN import.
- `AiEvaluationTest`: evaluation against a real LLM, runs only with `AI_EVAL=true` (see `software/backend/scripts/ai-eval.sh`).

All BPMN and AI scenarios in the tests are synthetic.

## CI/CD

- **GitHub Actions** ([`ci.yml`](.github/workflows/ci.yml)): Maven tests on Java 21, frontend build and lint, config check of the development and production Compose files, shell script syntax check and Docker image build.
- **Jenkins** ([`Jenkinsfile`](Jenkinsfile)): backend tests, frontend checks, production configuration check, container build, JUnit report.

![Delivery](docs/images/diplom-delivery.png)

## My role

Team of two developers. According to the project plan I was responsible for the backend part:

- Spring Boot + Flowable backend: process definitions, instances, tasks, REST API, error handling.
- Security: OAuth2 Resource Server, Keycloak realm and OIDC setup, tenant isolation by JWT claim.
- Analytics on the backend side (task duration statistics, CSV export) and the audit log.
- Deployment: Dockerfiles, Docker Compose, Jenkinsfile, Helm chart, Prometheus and Grafana.

The second developer worked on the frontend (BPMN editor, forms, task inbox) and the AI draft pipeline.

## Кратко на русском

Flowspace — дипломный прототип платформы для моделирования и исполнения BPMN-процессов (команда из двух человек).
Backend: Java 21, Spring Boot 3, Flowable 7, PostgreSQL, вход через Keycloak (OIDC + PKCE), изоляция tenant по claim из JWT.
Есть групповые задачи, делегирование, комментарии и вложения, сроки с эскалацией, автоматические шаги (PDF), уведомления в приложении и по e-mail, профили и демонстрационные тарифы.
AI-конвейер превращает текстовое описание в проверенный DSL и черновик BPMN, публикует его только аналитик.
Frontend: React + TypeScript + bpmn-js. Запуск: `cp .env.example .env && docker compose up --build`.
Есть отдельный production-стек (`docker-compose.prod.yml`, инструкция в [DEPLOY.md](DEPLOY.md)), бэкапы, Jenkinsfile, Helm chart, Prometheus/Grafana и GitHub Actions. Production-стек проверялся только локально, Helm и Jenkins на реальном кластере не запускались.
