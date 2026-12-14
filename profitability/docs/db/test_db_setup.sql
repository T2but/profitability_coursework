-- Создание тестовой базы для интеграционных тестов (выполняется один раз).
--
-- Шаг 1. Под суперпользователем postgres (pgAdmin: Query Tool на базе postgres):
CREATE DATABASE profitability_test OWNER profitability_app ENCODING 'UTF8';

-- Шаг 2. Откройте Query Tool уже на базе profitability_test и выполните содержимое docs/db/schema.sql
--        (первой строкой добавьте:  SET ROLE profitability_app;  чтобы таблицы принадлежали пользователю приложения).
--        Демо-данные (demo_data.sql) в тестовую базу НЕ загружать: тесты рассчитывают на пустые таблицы.
--
-- Шаг 3. Стартовых пользователей создавать не нужно: при первом запуске тестов их создаст DataInitializer
--        (admin / Admin123!, analyst / Analyst123!, sales / Sales123!).
--
-- Проверка: после первого прогона тестов
--   SELECT login FROM users;      -- admin, analyst, sales
--   SELECT count(*) FROM clients; -- 0 (данные тестов откатываются)
