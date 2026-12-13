CREATE TABLE IF NOT EXISTS orders (
    id SERIAL PRIMARY KEY,
    customer_id INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    total_amount NUMERIC(10, 2) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

INSERT INTO orders (customer_id, status, total_amount, created_at)
SELECT
    (g % 1000) + 1 AS customer_id,
    CASE WHEN g % 3 = 0 THEN 'PAID' WHEN g % 3 = 1 THEN 'PENDING' ELSE 'CANCELLED' END AS status,
    ROUND(((g % 500) + 10.50)::numeric, 2) AS total_amount,
    NOW() - ((g % 365) || ' days')::interval AS created_at
FROM generate_series(1, 100000) AS g;

CREATE TABLE IF NOT EXISTS users (
    id SERIAL PRIMARY KEY,
    email VARCHAR(120) NOT NULL,
    company_name VARCHAR(120) NOT NULL,
    plan_tier VARCHAR(30) NOT NULL
);

INSERT INTO users (email, company_name, plan_tier)
SELECT
    'user' || g || '@example.com',
    CASE WHEN g % 5 = 0 THEN 'Acme Labs' ELSE 'Cloud Corp ' || (g % 20) END,
    CASE WHEN g % 4 = 0 THEN 'ENTERPRISE' ELSE 'PRO' END
FROM generate_series(1, 50000) AS g;

ANALYZE orders;
ANALYZE users;
