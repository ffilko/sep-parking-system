\set ON_ERROR_STOP on
\getenv crypto_password CRYPTO_DB_PASSWORD
\if :{?crypto_password}
SELECT length(:'crypto_password') > 0 AS configured \gset
\else
\set configured false
\endif

\if :configured
-- Re-running this script must never rotate a password or change database ownership.
SELECT format('CREATE ROLE crypto_app LOGIN PASSWORD %L', :'crypto_password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'crypto_app') \gexec
SELECT 'CREATE DATABASE crypto_db OWNER crypto_app'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'crypto_db') \gexec

DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_database WHERE datname = 'crypto_db'
               AND pg_get_userbyid(datdba) <> 'crypto_app') THEN
        RAISE EXCEPTION 'Unexpected crypto_db owner. Check database setup.';
    END IF;
END $$;
REVOKE CONNECT ON DATABASE crypto_db FROM PUBLIC;
\else
\echo 'Skipping crypto_db because CRYPTO_DB_PASSWORD is empty.'
\endif
