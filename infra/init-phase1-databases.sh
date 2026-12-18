#!/bin/sh
set -eu

provision_database() {
  psql -X -v ON_ERROR_STOP=1 -v owner="$1" -v password="$2" <<'SQL'
select format('create role %I login password %L', :'owner', :'password')
where not exists (select from pg_roles where rolname = :'owner')
\gexec

select format('create database %I owner %I', :'owner', :'owner')
where not exists (select from pg_database where datname = :'owner')
\gexec

select format('revoke connect on database %I from public', :'owner')
\gexec
SQL
}

provision_database accounts "$ACCOUNTS_PASSWORD"
provision_database telco "$TELCO_PASSWORD"
provision_database provisioning "$PROVISIONING_PASSWORD"
provision_database chat "$CHAT_PASSWORD"
