-- Synthetic local accounts created in the same transaction as employee seeding.
-- All three passwords are Abc@123. Preserve existing or rotated credentials on rerun.
INSERT INTO app_user (username, password_hash)
VALUES
    ('hr1', '$2b$12$D3D3dpwrbQUoAWyNsKgV7u0blREMziicHZsFquKb/p1wjj3c0mDbm'),
    ('hr2', '$2b$12$z6RNvLc9nK5hOIn4nV0yuOq/jc28RiJoj2oWoOi5AMHNRpolRgC86'),
    ('hr3', '$2b$12$Plc8OfxrGGxk8rZd3J/7FOE5TQFuUzTXW9Hghmfujv8dNzl6Mgsyy')
ON CONFLICT (username) DO NOTHING;
