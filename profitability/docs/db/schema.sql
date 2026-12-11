-- =====================================================================
--  Программное средство анализа и управления рентабельностью
--  клиентского портфеля. Скрипт создания базы данных.
--  СУБД: PostgreSQL 16+
--  Запуск:  psql -U postgres -d profitability -f schema.sql
-- =====================================================================

BEGIN;

-- ---------------------------------------------------------------------
-- 1. Роли пользователей
-- ---------------------------------------------------------------------
CREATE TABLE roles (
    id    SMALLSERIAL  PRIMARY KEY,
    code  VARCHAR(20)  NOT NULL UNIQUE
          CHECK (code IN ('ADMIN', 'ANALYST', 'SALES')),
    name  VARCHAR(100) NOT NULL
);

-- ---------------------------------------------------------------------
-- 2. Пользователи системы
-- ---------------------------------------------------------------------
CREATE TABLE users (
    id            BIGSERIAL    PRIMARY KEY,
    login         VARCHAR(50)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(150) NOT NULL,
    role_id       SMALLINT     NOT NULL REFERENCES roles (id) ON DELETE RESTRICT,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- 3. Клиенты (закрепляются за менеджером по продажам)
-- ---------------------------------------------------------------------
CREATE TABLE clients (
    id                  BIGSERIAL    PRIMARY KEY,
    name                VARCHAR(200) NOT NULL,
    unp                 CHAR(9)      NOT NULL UNIQUE
                        CHECK (unp ~ '^[0-9]{9}$'),
    segment             CHAR(1)      NOT NULL DEFAULT 'C'
                        CHECK (segment IN ('A', 'B', 'C')),
    payment_terms_days  SMALLINT     NOT NULL DEFAULT 30
                        CHECK (payment_terms_days BETWEEN 0 AND 365),
    manager_id          BIGINT       NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- 4. Номенклатура
-- ---------------------------------------------------------------------
CREATE TABLE products (
    id         BIGSERIAL    PRIMARY KEY,
    sku        VARCHAR(40)  NOT NULL UNIQUE,
    name       VARCHAR(200) NOT NULL,
    unit       VARCHAR(20)  NOT NULL DEFAULT 'шт',
    unit_cost  NUMERIC(14,2) NOT NULL CHECK (unit_cost >= 0)   -- текущая себестоимость
);

-- ---------------------------------------------------------------------
-- 5. Заказы (отгрузки) клиентам
-- ---------------------------------------------------------------------
CREATE TABLE orders (
    id             BIGSERIAL     PRIMARY KEY,
    client_id      BIGINT        NOT NULL REFERENCES clients (id) ON DELETE RESTRICT,
    order_date     DATE          NOT NULL,
    delivery_cost  NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (delivery_cost >= 0),
    status         VARCHAR(12)   NOT NULL DEFAULT 'NEW'
                   CHECK (status IN ('NEW', 'SHIPPED', 'PAID', 'CANCELLED')),
    external_id    VARCHAR(40)   UNIQUE        -- номер заказа во внешней ERP (NULL - создан вручную)
);

-- ---------------------------------------------------------------------
-- 6. Строки заказа
--    unit_cost фиксирует себестоимость на момент продажи, чтобы
--    изменение products.unit_cost не искажало историческую маржу.
-- ---------------------------------------------------------------------
CREATE TABLE order_items (
    id            BIGSERIAL     PRIMARY KEY,
    order_id      BIGINT        NOT NULL REFERENCES orders (id)   ON DELETE RESTRICT,
    product_id    BIGINT        NOT NULL REFERENCES products (id) ON DELETE RESTRICT,
    quantity      NUMERIC(12,3) NOT NULL CHECK (quantity > 0),
    price         NUMERIC(14,2) NOT NULL CHECK (price >= 0),
    discount_pct  NUMERIC(5,2)  NOT NULL DEFAULT 0
                  CHECK (discount_pct BETWEEN 0 AND 100),
    unit_cost     NUMERIC(14,2) NOT NULL CHECK (unit_cost >= 0),
    CONSTRAINT uq_order_product UNIQUE (order_id, product_id)
);

-- ---------------------------------------------------------------------
-- 7. Платежи по заказам (paid_date IS NULL - платёж ещё не поступил)
-- ---------------------------------------------------------------------
CREATE TABLE payments (
    id         BIGSERIAL     PRIMARY KEY,
    order_id   BIGINT        NOT NULL REFERENCES orders (id) ON DELETE RESTRICT,
    amount     NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    due_date   DATE          NOT NULL,
    paid_date  DATE
);

-- ---------------------------------------------------------------------
-- 8. Пулы косвенных затрат за месяц (аренда склада, ФОТ отдела продаж...)
--    period - первый день месяца
-- ---------------------------------------------------------------------
CREATE TABLE cost_pools (
    id           BIGSERIAL     PRIMARY KEY,
    name         VARCHAR(150)  NOT NULL,
    period       DATE          NOT NULL
                 CHECK (period = date_trunc('month', period)::date),
    amount       NUMERIC(14,2) NOT NULL CHECK (amount >= 0),
    driver_type  VARCHAR(14)   NOT NULL
                 CHECK (driver_type IN ('ORDERS_COUNT', 'REVENUE', 'LINES_COUNT')),
    CONSTRAINT uq_pool_name_period UNIQUE (name, period)
);

-- ---------------------------------------------------------------------
-- 9. Результат распределения пула затрат по клиентам
--    (период определяется через cost_pools.period, не дублируется)
-- ---------------------------------------------------------------------
CREATE TABLE cost_allocations (
    id                BIGSERIAL     PRIMARY KEY,
    pool_id           BIGINT        NOT NULL REFERENCES cost_pools (id) ON DELETE RESTRICT,
    client_id         BIGINT        NOT NULL REFERENCES clients (id)    ON DELETE RESTRICT,
    driver_value      NUMERIC(18,4) NOT NULL CHECK (driver_value >= 0),
    allocated_amount  NUMERIC(14,2) NOT NULL CHECK (allocated_amount >= 0),
    CONSTRAINT uq_alloc_pool_client UNIQUE (pool_id, client_id)
);

-- ---------------------------------------------------------------------
-- 10. Заявки на скидку и их согласование
-- ---------------------------------------------------------------------
CREATE TABLE discount_requests (
    id                      BIGSERIAL    PRIMARY KEY,
    client_id               BIGINT       NOT NULL REFERENCES clients (id)  ON DELETE RESTRICT,
    product_id              BIGINT       NOT NULL REFERENCES products (id) ON DELETE RESTRICT,
    requested_discount_pct  NUMERIC(5,2) NOT NULL
                            CHECK (requested_discount_pct BETWEEN 0 AND 100),
    projected_margin_pct    NUMERIC(7,2) NOT NULL,           -- может быть отрицательной
    status                  VARCHAR(10)  NOT NULL DEFAULT 'PENDING'
                            CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    requested_by            BIGINT       NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    decided_by              BIGINT       REFERENCES users (id) ON DELETE RESTRICT,
    comment                 TEXT,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    decided_at              TIMESTAMPTZ,
    -- решение фиксируется целиком: статус, автор и время
    CONSTRAINT ck_decision_consistency CHECK (
        (status = 'PENDING'  AND decided_by IS NULL     AND decided_at IS NULL) OR
        (status <> 'PENDING' AND decided_by IS NOT NULL AND decided_at IS NOT NULL)
    )
);

-- ---------------------------------------------------------------------
-- Индексы по внешним ключам и типовым фильтрам
-- ---------------------------------------------------------------------
CREATE INDEX idx_users_role            ON users (role_id);
CREATE INDEX idx_clients_manager       ON clients (manager_id);
CREATE INDEX idx_clients_segment       ON clients (segment);
CREATE INDEX idx_orders_client_date    ON orders (client_id, order_date);
CREATE INDEX idx_order_items_product   ON order_items (product_id);
CREATE INDEX idx_payments_order        ON payments (order_id);
CREATE INDEX idx_payments_unpaid       ON payments (due_date) WHERE paid_date IS NULL;
CREATE INDEX idx_alloc_client          ON cost_allocations (client_id);
CREATE INDEX idx_discount_client       ON discount_requests (client_id);
CREATE INDEX idx_discount_pending      ON discount_requests (created_at) WHERE status = 'PENDING';

-- ---------------------------------------------------------------------
-- Начальные данные: роли
-- ---------------------------------------------------------------------
INSERT INTO roles (code, name) VALUES
    ('ADMIN',    'Администратор'),
    ('ANALYST',  'Финансовый аналитик'),
    ('SALES',    'Менеджер по продажам');

COMMIT;
