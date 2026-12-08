create table customer_account (
  customer_id text primary key references subscriber(customer_id),
  password_hash text not null
);

create table browser_session (
  id_hash text primary key,
  customer_id text references customer_account(customer_id),
  csrf_token text not null,
  expires_at timestamptz not null
);

create index browser_session_expiry on browser_session(expires_at);
