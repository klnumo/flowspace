# Frontend

React + TypeScript интерфейс этапа 4: каталог опубликованных процессов, редактор BPMN 2.0, запуск экземпляров, Inbox назначенных задач и просмотр состояния экземпляра.

## Запуск в разработке

Требования: Node.js 20.19+ и npm 10+.

```sh
cd software/frontend
npm install
npm run dev
```

В общей папке VirtualBox/SMB, где создание npm symlink запрещено, используйте `npm install --bin-links=false`. Dev server проксирует `/api` на `http://localhost:8080`. Для другого адреса скопируйте `.env.example` в `.env.local` и задайте `VITE_BACKEND_ORIGIN`. Если backend имеет собственный публичный URL, задайте `VITE_API_BASE_URL`; запросы тогда пойдут напрямую на него.

```sh
npm run build
npm run lint
```

## Подключение

- При заданных `VITE_OIDC_AUTHORITY` и `VITE_OIDC_CLIENT_ID` вход выполняется через OIDC Authorization Code + PKCE. Access token хранится только в памяти вкладки; состояние PKCE — в `sessionStorage`.
- Ручной ввод access token сохранён только для локальной отладки. Он хранится только в памяти вкладки и не записывается в `localStorage`.
- Для API нужны claims `sub` и `tenant_id`; публикация BPMN дополнительно требует scope `process:write`.
- Realm локального Keycloak лежит в [`software/backend/keycloak/realm-process-platform.json`](../backend/keycloak/realm-process-platform.json): клиент, роли, mapping claim `tenant_id` и два демо-пользователя, пароли которых задаются через `.env`.
- BPMN-редактор поддерживает импорт/экспорт XML и публикацию, но стартовая диаграмма — только синтетический пример. Palette ограничена элементами, поддержанными текущей моделью приложения.
- Поля запуска и выполнения задач отображаются из form metadata, встроенной в BPMN. Поддерживаются строковые, числовые, целочисленные, date, boolean и enum-поля; file-поле можно показать, но загрузки и хранения файлов нет.
- Inbox показывает только задачи, назначенные текущему субъекту; поиск фильтрует текущую загруженную страницу. Групповые задачи и делегирование отсутствуют.
- PWA cache precaches app shell вместе с основными JS/CSS assets; API-ответы не кэшируются. Precache проверен в production preview, полная offline-навигация не подтверждена. Экран «Аналитика» загружает tenant-scoped исторические длительности из backend; SLA не показывается без согласованных нормативов.

AI draft UI доступен в редакторе. Провайдер AI настраивается на backend переменными `AI_PROVIDER`, `*_API_KEY` или `AI_BASE_URL` (см. корневой [README](../../README.md) и `.env.example`); до настройки провайдера генерация вернёт явную ошибку, а не фиктивный результат.

Backend находится в [`../backend/`](../backend/).
