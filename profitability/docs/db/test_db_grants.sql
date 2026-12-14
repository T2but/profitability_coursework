-- Исправление "permission denied for table users" в тестовой базе.
-- Выполнить под пользователем postgres в Query Tool, подключившись к базе profitability_test.
GRANT USAGE ON SCHEMA public TO profitability_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO profitability_app;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO profitability_app;

-- Проверка (должен вернуть число, а не ошибку):
SET ROLE profitability_app;
SELECT count(*) FROM users;
RESET ROLE;
