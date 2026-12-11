-- Изменение схемы для архива 7 (интеграция с ERP): внешний номер заказа.
-- Выполнить ОДИН раз в Query Tool на базе profitability (первой строкой добавьте SET ROLE profitability_app;)
-- ДО запуска новой версии приложения. Существующие заказы получат NULL (= создан вручную).
BEGIN;
ALTER TABLE orders ADD COLUMN external_id VARCHAR(40) UNIQUE;
COMMIT;
SELECT count(*) AS orders_total, count(external_id) AS orders_from_erp FROM orders;
