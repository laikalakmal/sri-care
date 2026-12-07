#!/bin/sh
set -eu
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" \
  -v billing_password="$BILLING_PASSWORD" -v mock_password="$MOCK_PASSWORD" \
  -v notifications_password="$NOTIFICATIONS_PASSWORD" <<'SQL'
create role billing login password :'billing_password';
create role checkout login password :'mock_password';
create role notifications login password :'notifications_password';
create database billing owner billing;
create database checkout owner checkout;
create database notifications owner notifications;
revoke connect on database billing from public;
revoke connect on database checkout from public;
revoke connect on database notifications from public;
SQL
