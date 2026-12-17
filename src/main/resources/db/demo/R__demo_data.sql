-- Demo data, loaded only by the "demo" profile (the default when running locally).
-- Customers: alice / alice123, bob / bob123 (BCrypt hashes, cost 10). The admin comes from configuration.

INSERT INTO customer (username, password_hash) VALUES
    ('alice', '$2a$10$RqAX4.QX4se1THZ222Z8beAbCI4PRtPibML6bmHqRR9cDojyr19am'),
    ('bob',   '$2a$10$M3VZYFaVW7rWQSOv0FpiWu/3/Y7P9.d4DXy.ZdbQzRED9BkD0G3Me');

INSERT INTO asset (customer_id, asset_name, size, usable_size)
SELECT id, 'TRY', 100000, 100000 FROM customer WHERE username = 'alice'
UNION ALL
SELECT id, 'THYAO', 500, 500 FROM customer WHERE username = 'alice'
UNION ALL
SELECT id, 'TRY', 50000, 50000 FROM customer WHERE username = 'bob'
UNION ALL
SELECT id, 'GARAN', 1000, 1000 FROM customer WHERE username = 'bob';
