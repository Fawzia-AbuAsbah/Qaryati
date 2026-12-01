\set ON_ERROR_STOP on
\getenv runner_password QARYATI_DEMO_FINAL_DB_PASSWORD
CREATE ROLE qaryati_demo_final_runner LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE
    NOREPLICATION NOBYPASSRLS NOINHERIT PASSWORD :'runner_password';
\unset runner_password
CREATE DATABASE qaryati_demo_final_20261203
    OWNER qaryati_demo_final_runner TEMPLATE template0 ENCODING 'UTF8';
