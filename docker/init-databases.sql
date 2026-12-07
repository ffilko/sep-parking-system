\set ON_ERROR_STOP on
\getenv parking_password PARKING_DB_PASSWORD
\getenv psp_password PSP_DB_PASSWORD
\getenv bank_password BANK_DB_PASSWORD

CREATE ROLE parking_app LOGIN PASSWORD :'parking_password';
CREATE ROLE psp_user LOGIN PASSWORD :'psp_password';
CREATE ROLE bank_app LOGIN PASSWORD :'bank_password';

CREATE DATABASE parking_db OWNER parking_app;
CREATE DATABASE psp_db OWNER psp_user;
CREATE DATABASE bank_db OWNER bank_app;

REVOKE CONNECT ON DATABASE parking_db FROM PUBLIC;
REVOKE CONNECT ON DATABASE psp_db FROM PUBLIC;
REVOKE CONNECT ON DATABASE bank_db FROM PUBLIC;
