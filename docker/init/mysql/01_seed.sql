CREATE TABLE IF NOT EXISTS events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    org_id INT NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload_size INT NOT NULL,
    created_at DATETIME NOT NULL
);

SET SESSION cte_max_recursion_depth = 50005;

INSERT INTO events (org_id, event_type, payload_size, created_at)
WITH RECURSIVE seq AS (
    SELECT 1 AS n
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < 50000
)
SELECT
    (n % 500) + 1 AS org_id,
    CASE WHEN n % 3 = 0 THEN 'PURCHASE' WHEN n % 3 = 1 THEN 'VIEW' ELSE 'CLICK' END AS event_type,
    (n % 2048) + 64 AS payload_size,
    DATE_SUB('2025-12-31 23:59:59', INTERVAL (n % 365) DAY) AS created_at
FROM seq;

ANALYZE TABLE events;
