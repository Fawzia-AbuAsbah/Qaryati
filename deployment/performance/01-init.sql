\set ON_ERROR_STOP on
\getenv runner_password QARYATI_PERF_FINAL_DB_PASSWORD
CREATE ROLE qaryati_perf_final_runner LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    NOREPLICATION NOBYPASSRLS NOINHERIT PASSWORD :'runner_password';
\unset runner_password
CREATE DATABASE qaryati_perf_final_20261201
    OWNER qaryati_perf_final_runner TEMPLATE template0 ENCODING 'UTF8';
