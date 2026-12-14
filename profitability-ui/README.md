# profitability-ui

Веб-интерфейс системы «Анализ и управление рентабельностью клиентского портфеля».
Чистые HTML, CSS и JavaScript (ES-модули), без сборщика и без npm. Работает с REST API проекта `profitability` (Spring Boot).

## Запуск в VS Code
1. Запустите бэкенд (порт 8080) и, при необходимости, erp-emulator (порт 8081).
2. Откройте эту папку в VS Code (File - Open Folder).
3. Установите расширение Live Server (VS Code предложит само по `.vscode/extensions.json`).
4. Правой кнопкой по `index.html` - Open with Live Server. Страница откроется на http://localhost:5500.
5. Вход: `admin / Admin123!`, `analyst / Analyst123!`, `sales / Sales123!`.

Если страница открывается на другом порту, добавьте его в бэкенде в `application.properties`:
`app.cors.allowed-origins=http://localhost:5500,http://localhost:5501`

## Настройка адреса бэкенда
`js/config.js`: `apiBase: 'http://localhost:8080'`.
Для работы без отдельного сервера скопируйте все файлы этой папки в `src/main/resources/static` бэкенда и поставьте `apiBase: ''`. Тогда интерфейс открывается по http://localhost:8080/index.html, а CORS не нужен.

## Структура
- `index.html` - экран входа и каркас окна (шапка, модули, панель действий, вкладки, меню, статусная строка);
- `css/style.css` - оформление (вариант F2: рамки, сетка таблиц, белые строки);
- `js/config.js` - адрес API;
- `js/api.js` - обращения к API: токен, разбор ошибок (`ApiError`), скачивание файлов через blob;
- `js/ui.js` - общие элементы: окна, формы с проверкой, фильтры, таблица со страницами и сортировкой;
- `js/app.js` - вход, роли, меню, вкладки открытых разделов;
- `js/widgets.js` - элементы для анализа и отчётов: показатели, таблица без страниц, столбчатая диаграмма;
- `js/pages/*.js` - разделы: `clients`, `products`, `orders`, `payments`, `costs`, `dashboard`, `profitability`, `discounts`, `reports`, `erp`, `users`;
- `assets/` - логотип и иконки (см. `assets/icons/README.txt`).

## Роли и доступ
Меню строится по роли из ответа `/api/auth/login`. Права проверяет бэкенд, интерфейс лишь скрывает недоступные кнопки.
- ADMIN: всё. ANALYST: товары, оплата платежей, затраты, анализ, решения по скидкам, ERP. SALES: свои клиенты и заказы, заявки на скидки.
Пользователей ведёт только ADMIN.

## Как добавить раздел
Создайте `js/pages/имя.js` с объектом `{id, title, module, roles, render(ctx)}`, импортируйте его в `js/app.js` и добавьте в `PAGES` и `MODULES`.
