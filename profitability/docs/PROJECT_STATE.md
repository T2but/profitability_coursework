# PROJECT_STATE — журнал проекта

Проект: «Программное средство анализа и управления рентабельностью клиентского портфеля».
Стек: Spring Boot 4.1.3, Maven, Java 17, PostgreSQL 18, HTML/CSS/JS. Корневой пакет `com.profitability`.
Роли: ADMIN, ANALYST, SALES. БД `profitability` (тест — `profitability_test`), пользователь `profitability_app`.

## Договорённости
- Архивы `N-Описание.zip`, распаковка в корень проекта с заменой. В каждом архиве обновляется этот файл.
- Код на уровне языка Java 17. DTO — records. Ошибки — через `GlobalExceptionHandler` (`ApiError`).
- `ddl-auto=validate`: схема только из `docs/db/schema.sql`. Деньги — BigDecimal, даты — LocalDate, моменты — Instant.
- Сущности: Lombok @Getter/@Setter, связи ManyToOne LAZY, без двусторонних коллекций.
  Поля `active` ↔ колонка `is_active`. CHAR-колонки (unp, segment) через @JdbcTypeCode(SqlTypes.CHAR).
- Репозитории: в [2] только derived-запросы; JPQL добавляется вместе с сервисами, где он нужен.

## Выполнено
- [0] Пустой проект (Initializr).
- [1] Основа: springdoc 3.2.1, schema.sql, enum'ы, исключения, GlobalExceptionHandler, OpenApiConfig.
- [2] Домен и репозитории: 10 сущностей, 10 репозиториев.
- [3] Безопасность: JWT (HS256, Nimbus, resource-server), вход, /me, CRUD пользователей (ADMIN), стартовые пользователи.

- [4] Клиенты, товары, заказы, платежи (CRUD + поиск/фильтры/сортировка/страницы) и docs/db/demo_data.sql.

- [5] Затраты ABC и рентабельность: пулы затрат, распределение, расчёт рентабельности, Парето, сводка; демо-пулы уменьшены (demo_data.sql обновлён, demo_update_pools.sql для уже загруженных данных).

- [6] Скидки и отчёты: заявки, симуляция, контроль маржи, отчёты (дебиторка, товары, скидки), CSV.

- [7] ERP-эмулятор (отдельный проект erp-emulator, com.erp.emulator, порт 8081) и импорт из ERP; orders.external_id (docs/db/schema_changes_7.sql).

- [9] Фронтенд 2 (только profitability-ui): Пулы затрат, Панель, Рентабельность клиентов, Скидки, Отчёты, Импорт из ERP, Пользователи; js/widgets.js; stub.js удалён.

- [10] Тесты: 147 тестов (модульные + интеграционные + сценарные), docs/TESTING.md, test_db_setup.sql; шаг числовых полей фронта = any.

## Структура
- domain/enums: RoleCode, Segment, OrderStatus, DriverType, RequestStatus
- domain: Role(Short id), User, Client, Product, Order, OrderItem, Payment, CostPool, CostAllocation, DiscountRequest
- repository: <Entity>Repository (JpaRepository) + derived-методы (findByLogin, findByUnp, findByManager_Id, ...)
- exception: NotFoundException(404), BusinessRuleException(409), ExternalServiceException(502)
- web: ApiError, GlobalExceptionHandler; config: OpenApiConfig

## Безопасность (добавлено в [3])
- POST /api/auth/login {login,password} → {token, tokenType, expiresInSeconds, userId, login, fullName, role}; GET /api/auth/me.
- JWT: subject=login, claims uid (Long) и role (ADMIN|ANALYST|SALES) → authority ROLE_<role>. Секрет app.jwt.secret ≥32 байт.
- @EnableMethodSecurity: права задаются @PreAuthorize на методах контроллеров. /api/** требует токен; статика и swagger открыты.
- security.CurrentUser: id(), login(), role(), hasRole(code) — для ограничения SALES своими клиентами.
- Пользователи: GET /api/users[?role=] (ADMIN, ANALYST), POST /api/users и PUT /api/users/{id} (ADMIN). Удаления нет (FK RESTRICT) — только active=false.
- DataInitializer при пустой users создаёт: admin/Admin123!, analyst/Analyst123!, sales/Sales123! (dev). Логин/пароль админа можно задать app.admin.login / app.admin.password.
- GlobalExceptionHandler: BadCredentialsException → 401.

## Справочники и операции (добавлено в [4])
Общее: пагинация `page,size(≤200),sort=поле,asc|desc` (белый список полей в Paging), ответ PageResponse{content,page,size,totalElements,totalPages}.
Фильтры строятся через JpaSpecificationExecutor (лямбда Specification). util.Money (округление до 0,01 HALF_UP: lineTotal, lineCost), util.Paging.
security.AccessGuard: SALES видит только клиентов, где manager=он (managerFilter(), checkClient()).
- /api/clients: GET (q,segment,managerId,active) любой; POST/PUT ADMIN,SALES; DELETE ADMIN. SALES → менеджер = он сам; менять менеджера может только ADMIN. УНП 9 цифр, уникален.
- /api/products: GET любой; POST/PUT/DELETE ADMIN,ANALYST. Цены в products нет: price задаётся в строке заказа; unit_cost строки = снимок себестоимости товара.
- /api/orders: GET (clientId,status,from,to), GET /{id} (со строками); POST/PUT(только NEW)/{id}/ship/{id}/cancel — ADMIN,SALES.
  ship: NEW→SHIPPED + создаёт Payment(amount=сумма заказа без доставки, due=order_date+payment_terms_days) атомарно. cancel: NEW/SHIPPED без оплат, удаляет неоплаченные платежи.
  Сумма заказа (total) = Σ round2(qty·price·(1−disc/100)); доставка (delivery_cost) — наши затраты, в total не входит.
- /api/payments: GET (orderId,clientId,status=PAID|UNPAID|OVERDUE); POST /{id}/pay {paidDate?} — ADMIN,ANALYST; когда оплачены все платежи заказа → заказ PAID.
  PaymentDto.overdueDays: для неоплаченных — дни просрочки до сегодня, для оплаченных — опоздание оплаты относительно due_date.
- docs/db/demo_data.sql: 10 клиентов (good/mid/bad), 8 товаров, 77 заказов (сен–ноя 2026), платежи, 9 пулов затрат (3 пула × 3 месяца). Грузить после первого запуска (нужен пользователь sales), на пустых clients/products.

## Затраты и рентабельность (добавлено в [5])
Данные периода: service.PeriodDataService.collect(from,to) — учитываются заказы SHIPPED и PAID (выручка признаётся при отгрузке); NEW и CANCELLED не входят.
- /api/cost-pools (ADMIN, ANALYST): GET ?period=yyyy-MM&driverType; POST/PUT/DELETE; GET /{id}/allocations; POST /{id}/allocate; POST /allocate?period=yyyy-MM.
  Распределение (блок-схема 1): доля = драйвер клиента / Σ драйверов за месяц пула; сумма = round2(пул × доля); старое распределение пула заменяется;
  клиенты с драйвером 0 строк не получают; поле difference в ответе = пул − распределено (копейки округления).
  Драйверы: REVENUE = выручка клиента, ORDERS_COUNT = число заказов, LINES_COUNT = число строк заказов.
- /api/profitability (все роли, SALES — только свои клиенты): GET /clients, /clients/{id}, /summary. Период from/to = месяцы yyyy-MM (по умолчанию 3 последних завершённых), rate = годовая ставка 0..1 (по умолчанию app.finance.annual-rate=0.18).
  Формулы (блок-схема 3): grossMargin = выручка − себестоимость − доставка; netProfit = grossMargin − ABC-затраты − стоимость дебиторки;
  стоимость дебиторки = Σ сумма × ставка × дни просрочки / 365 (оплаченные с опозданием: paid−due; неоплаченные: сегодня−due, поэтому зависит от текущей даты); profitabilityPct = netProfit/выручка×100, 0 если выручки нет; loss = netProfit < 0.
  Парето (abcClass): по вкладу в положительную прибыль; A — накопленная доля ДО клиента < 80 %, B — < 95 %, иначе C; убыточные и нулевые — C.
  Результаты расчёта не хранятся (отдельной таблицы нет) — считаются по запросу из заказов, платежей и cost_allocations.
- Ожидаемый контроль на демо-данных (месяцы 2026-09..2026-11, после распределения всех 9 пулов, ставка 0.18, дата 2026-12-09): выручка 231316.67, ABC ≈ 14850.01, чистая прибыль ≈ 26690.05 (11.54 %), убыточных 4; классы A=4, B=1, C=5.

## Скидки и отчёты (добавлено в [6])
Порог маржи: app.finance.min-margin-pct (по умолчанию 10, %), @Value в DiscountService и ReportService.
- /api/discounts: POST /simulate (все роли; SALES — свои клиенты), POST (ADMIN, SALES), GET (status, clientId, page/size/sort=createdAt|status|discount|margin|id), GET /{id}, POST /{id}/approve и /{id}/reject (ADMIN, ANALYST; тело {comment} необязательно).
  Базовая цена: basePrice из запроса, иначе цена последней продажи товара этому клиенту (OrderItemRepository.findClientProductHistory), иначе последней продажи любому клиенту; нет истории → 409.
  Прогнозная маржа = (цена со скидкой − себестоимость)/цена со скидкой×100; если цена со скидкой ≤ 0 — −100. Рекомендация APPROVE если маржа ≥ порога, иначе REJECT (не хранится, вычисляется).
  Правила: дубль PENDING по паре клиент+товар → 409; решение только по PENDING (иначе 409); отклонение — комментарий обязателен; одобрение при марже < порога — комментарий обязателен (400); при марже < 0 одобрить может только ADMIN (403).
  Simulate возвращает maxDiscountPct (максимальная скидка при марже ≥ порога) и кривую 0..50 % с шагом 5.
- /api/reports (все роли, SALES — только свои клиенты): GET /receivables?asOf (возрастной анализ: не просрочено, 1–30, 31–60, 61–90, >90 + по клиентам), GET /products?from&to, GET /discounts?from&to, GET /profitability.csv, GET /receivables.csv (CSV: «;», запятая в числах, UTF-8 BOM).

## Интеграция с ERP (добавлено в [7])
Второй проект `erp-emulator` (Maven, Boot 4.1.3, Java 17, groupId com.erp, пакет com.erp.emulator, порт 8081, без БД). Лежит рядом с profitability.
- ERP-эмулятор: GET /erp/api/health (без ключа), GET /erp/api/shipments?from&to, GET /erp/api/payments?from&to (даты yyyy-MM-dd, ≤93 дней; платежи — по отгрузкам диапазона, будущие оплаты не выдаются). Ключ в заголовке X-Api-Key (erp.api-key, по умолчанию erp-demo-key).
  Данные детерминированы (ErpDataGenerator): тот же день → те же отгрузки и номера (ERP-yyyyMMdd-NN); выходные без отгрузок. Клиенты УНП 190000001..10, товары SKU-1001..1008 — как в demo_data.sql.
  Намеренно некорректные: i==0 и день месяца %7==3 → неизвестный УНП 999999999; i==0 и день %11==4 → лишняя строка SKU-9999.
- Основное приложение: integration.ErpClient (RestClient + JDK HttpClient, таймауты 3 с/10 с; app.erp.base-url, app.erp.api-key) → ErpShipment/ErpShipmentLine/ErpPayment.
  Недоступность/ошибка ERP → ExternalServiceException → HTTP 502 до изменений в БД.
- /api/import (ADMIN, ANALYST): GET /erp/status (всегда 200, поле available), POST /erp {from,to} → ImportResultDto.
  ImportService (одна транзакция): отгрузки → заказы SHIPPED + платёж (due = дата + отсрочка клиента), клиент по УНП, товар по артикулу, unit_cost из справочника товаров;
  идемпотентность по orders.external_id; невалидные отгрузки пропускаются с причиной (skipped[]); оплаты → PaymentService.pay (проверки заранее, сумма должна совпасть); затем перераспределение пулов затрат за месяцы новых заказов.
- Изменение БД: orders.external_id VARCHAR(40) UNIQUE NULL (NULL = создан вручную). OrderDto получил externalId; Order — поле externalId.
- Ожидание на импорте 2026-12-01..2026-12-08: получено отгрузок 10, создано 8, пропущено 2 (ERP-20261203-01 — неизвестный УНП; ERP-20261204-01 — неизвестный артикул); оплат получено 8, зарегистрировано 6, пропущено 2 (для непринятых отгрузок). Повторный импорт: создано 0, ordersAlreadyImported 8, paymentsAlreadyRegistered 6.
- Пулов затрат за декабрь в демо-данных нет → reallocatedPools = 0.

## Дальше
[8–9] Фронт → [10] Тесты → [11] Финал

- [8] Фронтенд (отдельный проект profitability-ui, VS Code): оболочка, вход, меню по ролям, клиенты, товары, заказы, платежи; в бэкенд добавлен CORS (config/CorsConfig, `.cors()` в SecurityConfig).

## Фронтенд (добавлено в [8])
- Проект `profitability-ui` вне бэкенда: чистые HTML/CSS/JS (ES-модули), без сборщика; запуск Live Server на :5500; адрес API в `js/config.js` (`apiBase`). Альтернатива: скопировать в `static/` и `apiBase: ''`.
- Оформление: вариант F2 (тёмная шапка, вкладки модулей, панель действий, вкладки открытых разделов, дерево разделов, строка состояния; обводка кнопок, сетка таблиц, все строки белые). Без эмодзи и иконок; логотип assets/logo.png (необязательно).
- CORS: `app.cors.allowed-origins` (по умолчанию localhost:5500, 127.0.0.1:5500, localhost:5173, localhost:3000), методы GET/POST/PUT/DELETE/OPTIONS, заголовки Authorization/Content-Type/Accept, открыт Content-Disposition.
- Токен хранится в sessionStorage; при 401 интерфейс возвращает на экран входа. CSV скачивается через fetch + blob (`api.download`).
- Реализовано: Клиенты, Товары, Заказы (создание/изменение/отгрузка/отмена), Платежи (отметка оплаты). Остальные разделы добавлены в [9].
- Проверка бланка: внешние сторонние API не требуются (п. 3.5: достаточно двух взаимодействующих компонентов; есть основное приложение и erp-emulator). По п. 5.8 нужна схема интеграции. Решение о доп. внешних API (курсы валют, вход через Google и др.) за пользователем.

## Фронтенд 2 (добавлено в [9])
Разделы (js/pages): costs (ADMIN, ANALYST: список пулов, добавить/изменить/удалить, распределить пул и месяц, результат), dashboard (summary: показатели, график по месяцам, классы Парето, топы), profitability (таблица с сортировкой на сервере, итоги, окно клиента, экспорт CSV), discounts (симулятор + подача заявки, список заявок, одобрить/отклонить с комментарием), reports (вкладки: дебиторка, товары, скидки, выгрузка рентабельности CSV), erp (состояние ERP, импорт за период ≤93 дней, итог и пропущенные записи), users (ADMIN: список, создание, изменение, отключение).
js/widgets.js: kpi/kpis/section/kv, dataTable (без страниц, tfoot, сортировка через onSort), barChart (SVG), checkRate. Периоды вводятся как type=month (гггг-мм); пустой период = по умолчанию на сервере.
Проверка: смоук-тест всех страниц в jsdom с подставным API; на живом бэкенде пока не проверялось.


## Тестирование (добавлено в [10])
Подробности и запуск — docs/TESTING.md. Тестовая БД `profitability_test` (только schema.sql, без демо-данных), профиль `test` (src/test/resources/application-test.properties), пароль из DB_PASSWORD.
- Модульные (Mockito, без БД): util (Money, Periods, Paging, Csv), JwtService, ProfitabilityService (формулы, дебиторка, Парето, фильтры, SALES), DiscountService (маржа, максимальная скидка, правила согласования), CostService (распределение по трём драйверам, округление), ImportService (проверка записей ERP, идемпотентность, сбой ERP).
- Интеграционные и сценарные (@SpringBootTest + MockMvc + PostgreSQL, каждый тест в откатываемой транзакции; ERP подменяется @MockitoBean): вход и права по ролям, изоляция менеджеров, пользователи; сквозной сценарий заказ → отгрузка → оплата → затраты ABC → рентабельность → отчёты и CSV; сценарий согласования скидок; импорт из ERP; валидация и коды ошибок.
- Всего 147 тестов (83 модульных, 64 интеграционных). Данные интеграционных тестов — 2020 год, чтобы не пересекаться с демо-данными.
- pom.xml: добавлены test-зависимости spring-boot-starter-test и json-path.
- Правка интерфейса: шаг стрелок в числовых полях денег и процентов скидок — 'any' (стрелки меняют на 1, ручной ввод любых копеек).

## План дальше
- [11] Финал: README развёртывания, ER-диаграмма с external_id, схема интеграции (п. 5.8), сверка с бланком.
