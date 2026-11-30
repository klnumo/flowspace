# Развёртывание в production

Инструкция для одного сервера с Docker Compose (`docker-compose.prod.yml`). Домен и сервер заранее не заданы:
везде ниже `flowspace.example.com` замените на свой домен, `/opt/flowspace` — на каталог репозитория.

Проект остаётся учебным прототипом: см. раздел
[«Ограничения и остаточные риски»](#ограничения-и-остаточные-риски). Эта конфигурация проверялась только локально, на
самоподписанном сертификате; на реальном сервере и с настоящим доменом она не запускалась.

## Что разворачивается

```text
Интернет ── 80/443 ──> frontend (nginx, TLS)
                          ├── /                     статика интерфейса
                          ├── /api/                 -> backend:8080
                          └── /realms/, /resources/ -> keycloak:8080
backend ──┬── postgres:5432 (БД приложения)
keycloak ─┘   postgres:5432 (отдельная БД и роль keycloak)
127.0.0.1:8081 — консоль Keycloak, 127.0.0.1:3000 — Grafana (только через SSH-туннель)
```

Keycloak работает на том же домене, что и интерфейс. `/admin` и `/actuator` снаружи отвечают 404.

| Сервис | Лимит памяти по умолчанию | Данные |
|---|---|---|
| postgres | 1 ГБ | том `flowspace-prod_postgres-data` |
| keycloak | 1,5 ГБ (куча до 768 МБ) | в PostgreSQL |
| backend | 1 ГБ | в PostgreSQL (вложения задач тоже) |
| frontend | 256 МБ | — |
| prometheus, grafana (профиль `monitoring`) | по 512 МБ | тома `…prometheus-data`, `…grafana-data` |

## Требования

- Linux-сервер: от 2 vCPU, 4 ГБ RAM (6 ГБ с мониторингом и сборкой образов на сервере), 20 ГБ диска.
- Docker Engine и плагин Docker Compose v2.23 или новее (секреты из переменных окружения).
- `bash`, `openssl`, `flock` (пакет util-linux), `git`.
- DNS-запись A/AAAA домена на сервер; открыты порты 80 и 443. Остальные порты закрыть файрволом.
- Исходящий HTTPS: загрузка образов и зависимостей, AI-провайдер, SMTP.

## Переменные окружения

Файл `.env.prod` в корне (образец — [`.env.prod.example`](.env.prod.example)). Он содержит секреты, не коммитится,
права `600`. Пароли — только латиница, цифры, `-`, `_`, `.`; у каждого свой (`openssl rand -hex 24`).

| Переменная | Обязательна | По умолчанию | Назначение |
|---|---|---|---|
| `PUBLIC_HOST` | да | — | Домен без схемы и порта |
| `PUBLIC_URL` | да | — | `https://<домен>` без `/` в конце; вшивается в сборку фронтенда и realm |
| `TENANT_ID` | да | — | Значение claim `tenant_id` всех пользователей realm |
| `APP_VERSION` | да | `local` | Тег образов; нужен для отката |
| `TLS_CERT_DIR` | нет | `./certs` | Каталог с `fullchain.pem` и `privkey.pem` |
| `ACME_WEBROOT` | нет | `./certs/acme` | Каталог проверки Let's Encrypt (http-01) |
| `HTTP_PORT`, `HTTPS_PORT` | нет | `80`, `443` | Публикуемые порты |
| `POSTGRES_ADMIN_PASSWORD` | да | — | Пароль суперпользователя PostgreSQL |
| `DB_NAME`, `DB_USERNAME` | нет | `process_platform` | БД и роль приложения |
| `DB_PASSWORD` | да | — | Пароль роли приложения |
| `KC_DB_PASSWORD` | да | — | Пароль роли `keycloak` |
| `DB_POOL_MAX_SIZE` | нет | `10` | Размер пула Hikari |
| `KEYCLOAK_ADMIN_USERNAME`, `KEYCLOAK_ADMIN_PASSWORD` | да | — | Временный администратор первого запуска |
| `KEYCLOAK_ADMIN_PORT` | нет | `8081` | Порт консоли на `127.0.0.1` |
| `KEYCLOAK_HEAP_OPTS` | нет | `-Xms256m -Xmx768m` | Куча JVM Keycloak; держите заметно ниже `KEYCLOAK_MEM_LIMIT` |
| `METRICS_PASSWORD` | да | — | Пароль учётной записи `metrics` для `/actuator/prometheus` |
| `FLOWABLE_SCHEMA_UPDATE` | нет | `false` | `true` — только первый запуск и обновление Flowable |
| `CORS_ALLOWED_ORIGINS` | нет | пусто | Чужие `https://`-origin через запятую; пусто — только свой домен |
| `ANALYTICS_MAX_ROWS` | нет | `20000` | Предел строк истории на один запрос аналитики |
| `LOG_LEVEL` | нет | `INFO` | Уровень логов backend |
| `CANDIDATE_GROUPS` | нет | `reviewers,managers,methodists,deans` | Роли/группы, которые считаются группами-кандидатами задач |
| `AI_TIME_BUDGET`, `AI_MAX_CORRECTIONS` | нет | `240s`, `3` | Время на AI-запрос (меньше 300 с таймаута nginx) и число исправлений |
| `AI_PROVIDER`, `AI_FALLBACK_PROVIDERS` | нет | `groq`, `auto` | Выбор AI-провайдера |
| `GROQ_API_KEY`, `GEMINI_API_KEY`, `OPENROUTER_API_KEY` | нет | пусто | Без ключа генерация по тексту не работает |
| `GROQ_MODEL`, `GEMINI_MODEL`, `OPENROUTER_MODEL` | нет | как в `application.yml` | Модели провайдеров |
| `AI_BASE_URL`, `AI_MODEL`, `AI_API_KEY` | нет | пусто | Другой OpenAI-совместимый сервер |
| `SMTP_HOST` | нет | пусто | Пусто — письма выключены |
| `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_STARTTLS` | нет | `587`, пусто, пусто, `true` | Почтовый сервер |
| `MAIL_FROM` | нет | `no-reply@flowspace.local` | Адрес отправителя |
| `ESCALATION_ENABLED`, `ESCALATION_INTERVAL` | нет | `true`, `PT1M` | Эскалация просроченных задач |
| `ATTACHMENT_MAX_BYTES` | нет | `5242880` | Предел вложения (nginx принимает запросы до 8 МБ) |
| `DEFAULT_PLAN`, `BILLING_ENFORCED` | нет | `FREE`, `true` | Демонстрационные тарифы, платежей нет |
| `GRAFANA_ADMIN_USERNAME`, `GRAFANA_ADMIN_PASSWORD` | пароль — да | `admin` | Вход в Grafana (пароль нужен Compose даже без мониторинга) |
| `GRAFANA_PORT`, `PROMETHEUS_RETENTION` | нет | `3000`, `15d` | Мониторинг |
| `BACKUP_DIR`, `BACKUP_RETENTION_DAYS` | нет | `./backups`, `14` | Бэкапы |
| `*_MEM_LIMIT`, `*_CPUS` | нет | см. compose | Лимиты контейнеров |

`LOCAL_AUTH_*` в production не используется: в `docker-compose.prod.yml` локальный Basic Auth выключен жёстко,
а backend с профилем `prod` не стартует, если включить его другим способом, оставить пустым issuer, задать слабый
пароль БД или метрик.

## TLS-сертификаты

nginx читает `fullchain.pem` и `privkey.pem` из `TLS_CERT_DIR`. Он работает от пользователя с uid/gid 101, поэтому
файлы должны быть доступны группе 101. Сертификат репозиторий не выпускает — сделайте это на сервере.

Let's Encrypt, первый выпуск (стек ещё не запущен, порт 80 свободен):

```bash
sudo certbot certonly --standalone -d flowspace.example.com
```

Скрипт копирования `/usr/local/bin/flowspace-cert-hook.sh` (`chmod 755`):

```bash
#!/usr/bin/env bash
set -euo pipefail
app=/opt/flowspace
live=/etc/letsencrypt/live/flowspace.example.com
install -d -m 750 -o root -g 101 "$app/certs"
install -d -m 755 "$app/certs/acme"
install -m 640 -o root -g 101 "$live/fullchain.pem" "$live/privkey.pem" "$app/certs/"
cd "$app"
if [ -n "$(docker compose -f docker-compose.prod.yml --env-file .env.prod ps -q --status running frontend)" ]; then
    docker compose -f docker-compose.prod.yml --env-file .env.prod exec -T frontend nginx -s reload
fi
```

```bash
sudo /usr/local/bin/flowspace-cert-hook.sh
```

После запуска стека переключите продление на webroot (nginx отдаёт `/.well-known/acme-challenge/`):

```bash
sudo certbot certonly --webroot -w /opt/flowspace/certs/acme -d flowspace.example.com --force-renewal --deploy-hook /usr/local/bin/flowspace-cert-hook.sh
```

```bash
sudo certbot renew --dry-run
```

Сертификат другого центра: положите полную цепочку в `fullchain.pem`, ключ в `privkey.pem`,
`chgrp 101`, `chmod 640`.

## Первый запуск

1. Клонируйте репозиторий в `/opt/flowspace`.
2. Создайте и заполните настройки:

   ```bash
   cp .env.prod.example .env.prod && chmod 600 .env.prod
   ```

3. Подготовьте сертификаты (раздел выше).
4. Проверьте настройки; ошибки нужно исправить до запуска (`sudo` нужен, чтобы проверить сертификаты, доступные
   только root и группе 101):

   ```bash
   sudo bash infra/prod/preflight.sh
   ```

5. Первый запуск создаёт схему Flowable, поэтому флаг задаётся один раз в командной строке:

   ```bash
   FLOWABLE_SCHEMA_UPDATE=true docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build --wait
   ```

6. Пересоздайте backend уже без права менять схему Flowable:

   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --wait
   ```

7. Проверьте:

   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod ps
   ```

   ```bash
   curl -fsS https://flowspace.example.com/realms/process-platform/.well-known/openid-configuration
   ```

   `https://flowspace.example.com/actuator/health` должен отвечать 404, API без токена — 401.

8. Настройте Keycloak (ниже), мониторинг и бэкапы.

Команду `docker-compose.yml` (разработка) на сервере не запускайте: там демо-пользователи, открытые порты и
пароли по умолчанию.

### Администратор и пользователи Keycloak

Консоль слушает только `127.0.0.1`. С рабочей машины:

```bash
ssh -L 8081:127.0.0.1:8081 user@flowspace.example.com
```

Откройте `http://localhost:8081/admin` (локальный порт туннеля должен совпадать с `KEYCLOAK_ADMIN_PORT`).

1. Войдите временным администратором, в realm `master` создайте постоянного (роль `admin`), включите ему OTP,
   в `Realm settings → Security defenses` включите защиту от перебора, затем удалите временного администратора.
   Страницы входа realm `master` доступны с интернета (`/realms/master/…`), поэтому пароль и OTP обязательны.
2. Перейдите в realm `process-platform`. Демо-пользователей в нём нет. Создайте пользователей с e-mail, именем и
   временным паролем (не короче 12 символов) и назначьте realm-роли:
   - `process:write` — публикация, запуск, работа с задачами, AI;
   - `tenant:admin` — администратор организации;
   - `reviewers`, `managers`, `methodists`, `deans` — группы-кандидаты задач;
   - без ролей — только чтение.

Файл `realm-process-platform.prod.json` импортируется только когда realm ещё нет. Позднее изменения делайте в
консоли. При смене домена исправьте у клиента `process-platform-web` redirect URI, post-logout URI и web origins,
измените `PUBLIC_URL`/`PUBLIC_HOST` и пересоберите frontend (`up -d --build`).

Все пользователи realm получают один `TENANT_ID` (mapper с постоянным значением). Для нескольких организаций
нужен mapper по атрибуту пользователя, недоступному для самостоятельного редактирования.

## Чек-лист перед запуском

- [ ] DNS указывает на сервер; открыты только 80, 443 и SSH.
- [ ] `.env.prod` заполнен, права `600`, пароли разные; `bash infra/prod/preflight.sh` проходит.
- [ ] Сертификат выпущен, `certbot renew --dry-run` проходит.
- [ ] AI-ключи новые: если старые ключи кому-то передавались вместе с `.env`, отзовите их у провайдера.
- [ ] Первый запуск выполнен, затем `FLOWABLE_SCHEMA_UPDATE` снова `false`.
- [ ] Временный администратор Keycloak удалён, у постоянного включён OTP.
- [ ] Демо-пользователей нет; роли назначены.
- [ ] Бэкап по расписанию работает, копии уходят с сервера, восстановление опробовано.
- [ ] Мониторинг или внешняя проверка доступности настроены.
- [ ] Docker запускается при загрузке сервера (`systemctl enable docker`).

## Обновление

1. Сделайте бэкап: `bash infra/backup/backup.sh`.
2. Запишите текущие `APP_VERSION` и коммит (`git rev-parse HEAD`).
3. Получите новую версию (`git pull`), **увеличьте `APP_VERSION`** в `.env.prod`.
4. Прочитайте изменения `.env.prod.example`, запустите preflight.
5. Соберите и примените:

   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod build
   ```

   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --wait
   ```

Если обновилась версия Flowable (свойство `flowable.version` в `pom.xml`), backend с `false` не стартует —
выполните шаги 5–6 первого запуска. Свои таблицы обновляет Flyway (`db/migration`); применённые файлы миграций
изменять нельзя, только добавлять новые. При обновлении версии Keycloak или PostgreSQL читайте их инструкции:
переход PostgreSQL на другой major требует dump/restore.

Если включён мониторинг, добавляйте `--profile monitoring` ко всем командам `build`, `up`, `ps`, `down`.

## Откат

1. Верните прежний коммит (`git checkout <коммит>`) и прежний `APP_VERSION`.
2. Запустите старые образы без пересборки:

   ```bash
   docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --no-build --wait
   ```

3. Если новая версия меняла схему БД (новые миграции, обновление Flowable или Keycloak) и старая с ней не
   работает, восстановите бэкап, сделанный перед обновлением. Изменения после него будут потеряны.

Не выполняйте `docker compose down -v`: ключ `-v` удаляет тома с данными. Не удаляйте образы предыдущей версии,
пока новая не проверена.

## Бэкап и восстановление

`infra/backup/backup.sh` делает `pg_dump` обеих БД в `BACKUP_DIR/<время UTC>/`, проверяет архивы, пишет
контрольные суммы и удаляет копии старше `BACKUP_RETENTION_DAYS`. В дампах есть персональные данные и хеши
паролей. Копируйте их на другое устройство (скрипт этого не делает). Отдельно сохраните `.env.prod` и
сертификаты.

```bash
bash infra/backup/backup.sh
```

Расписание: `infra/backup/flowspace-backup.service` и `.timer` (инструкция в файле `.service`) или
`infra/backup/crontab.example`. Проверка: `systemctl list-timers flowspace-backup.timer`,
`journalctl -u flowspace-backup.service`.

Восстановление (запросит подтверждение):

```bash
bash infra/backup/restore.sh backups/20260101T023000Z
```

Скрипт загружает дампы в новые базы, и только после успеха останавливает приложение и переименовывает базы.
Если загрузка не удалась, рабочие базы не изменены; временные `<имя>_restore_<время>` удалите через `dropdb`.
Прежние остаются как `<имя>_before_<время>`. Проверив систему, посмотрите список и удалите их:

```bash
docker compose -f docker-compose.prod.yml --env-file .env.prod exec postgres psql -U postgres -l
```

```bash
docker compose -f docker-compose.prod.yml --env-file .env.prod exec postgres dropdb -U postgres process_platform_before_20260101030000
```

На новом сервере: восстановите репозиторий, `.env.prod`, сертификаты, выполните первый запуск, затем
`restore.sh`.

## Мониторинг

- Health: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` (readiness проверяет БД).
  Доступны только внутри сети Docker, снаружи — 404. Для внешней проверки используйте
  `https://<домен>/realms/process-platform/.well-known/openid-configuration` и главную страницу.
- `/actuator/prometheus` требует HTTP Basic: пользователь `metrics`, пароль `METRICS_PASSWORD`. Пользователи
  приложения и токены Keycloak к нему не подходят.
- Встроенные Prometheus и Grafana:

  ```bash
  docker compose -f docker-compose.prod.yml --env-file .env.prod --profile monitoring up -d --build --wait
  ```

  Prometheus берёт пароль из секрета Compose `metrics_password` (конфигурация
  `infra/monitoring/prometheus/prometheus.prod.yml`) и опрашивает `backend:8080`. Grafana:
  `ssh -L 3000:127.0.0.1:3000 user@сервер`, затем `http://localhost:3000`. Правила оповещений не настроены.
- Свой Prometheus: подключите его к сети `flowspace-prod_app` и перенесите блок `basic_auth` из
  `prometheus.prod.yml`. Открывать `/actuator` наружу не нужно.
- Ручная проверка метрик:

  ```bash
  docker compose -f docker-compose.prod.yml --env-file .env.prod exec backend sh -c 'curl -fsS -u "metrics:$METRICS_PASSWORD" http://127.0.0.1:8080/actuator/prometheus | head'
  ```

- Логи: `docker compose … logs -f backend` (ротация `json-file`, 5 файлов по 10 МБ на сервис). В access-логе nginx
  нет query-строк.

## Troubleshooting

| Симптом | Причина и действие |
|---|---|
| backend перезапускается, в логе `Unsafe production configuration` | Исправьте перечисленные переменные |
| backend: ошибка Flowable о схеме, например `version mismatch … db version is 5.99.0.0` (таблиц ещё нет) | Первый запуск или обновление Flowable: бэкап, затем `FLOWABLE_SCHEMA_UPDATE=true` один раз |
| backend: `password authentication failed` | Пароли ролей заданы при создании тома. Изменив их в `.env.prod`, выполните `ALTER ROLE … PASSWORD …` в psql |
| frontend: `cannot load certificate … Permission denied` | `chgrp 101` и `chmod 640` на файлы, каталог доступен группе 101 |
| Соединение TLS сразу обрывается | Имя в запросе не равно `PUBLIC_HOST` (обращение по IP или другому домену) |
| 502 Bad Gateway | backend или keycloak ещё не healthy: `ps`, `logs` |
| Keycloak: `Invalid parameter: redirect_uri` | Realm импортирован с другим `PUBLIC_URL`; исправьте клиента в консоли |
| Вход проходит, но API отвечает 401 | `PUBLIC_URL` не совпадает с адресом в браузере, или frontend не пересобран после его изменения |
| 403 с сообщением о tenant | В токене нет `tenant_id`: проверьте mapper клиента |
| Действия недоступны (403) | Пользователю не назначена роль `process:write` |
| 413 Request Entity Too Large | Запрос больше 8 МБ |
| Аналитика пишет, что данные показаны не полностью | Выберите меньший период или увеличьте `ANALYTICS_MAX_ROWS` (нужна память) |
| Контейнер убит (OOM) | Увеличьте `*_MEM_LIMIT`; проверьте память сервера |
| После обновления виден старый интерфейс | Обновите вкладку дважды; service worker берёт `index.html` из сети |

## Jenkins и Helm

`Jenkinsfile` проверяет тесты, сборку и синтаксис production-конфигурации, но не развёртывает. Production-образы
собираются на сервере. Helm-чарт `infra/helm/flowspace` **не готов** к production (нет ingress/TLS, PostgreSQL,
Keycloak; nginx фронтенда ожидает сервис `backend`): в нём только убраны небезопасные значения по умолчанию и
заданы профиль `prod` и probes. В кластере он не проверялся.

## Ограничения и остаточные риски

- Один сервер без отказоустойчивости; обновление даёт короткий перерыв.
- Асинхронный исполнитель Flowable выключен (`async-executor-activate: false`): BPMN-таймеры и async-шаги из
  импортированных диаграмм не выполняются.
- Нет ограничения частоты запросов (в том числе к AI) и защиты уровня WAF.
- Backend проверяет подпись, срок и issuer токена, но не audience.
- Access token живёт 30 минут и не обновляется автоматически: после этого нужен повторный вход, несохранённая
  диаграмма может потеряться.
- Описания процессов отправляются внешнему AI-провайдеру; не вводите персональные и закрытые данные.
- Интерфейс загружает шрифты с Google Fonts (разрешено в CSP).
- Образы закреплены тегами версий, не digest; сканирование уязвимостей и обновление образов — ручные.
- Бэкапы локальные и без шифрования, пока вы не настроите копирование.
- Нагрузочное тестирование не проводилось (`infra/k6` — только smoke-проверка health в dev-стенде).
