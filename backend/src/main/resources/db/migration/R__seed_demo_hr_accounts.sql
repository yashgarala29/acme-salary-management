-- Demo HR accounts moved out of unconditional Flyway migrations into explicit configuration provisioning.
-- Retained as a no-op repeatable migration so existing databases with historical R__seed_demo_hr_accounts entries validate cleanly.
SELECT 1;
