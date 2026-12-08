alter table customer_account add column credential_version bigint not null default 0;

create table account_challenge (
  phone_number text not null,
  purpose text not null check (purpose in ('REGISTER', 'RESET')),
  request_id uuid not null unique,
  session_hash text not null,
  customer_id text references subscriber(customer_id),
  credential_version bigint,
  code_digest text,
  issued_at timestamptz not null,
  expires_at timestamptz not null,
  window_started_at timestamptz not null,
  sends int not null,
  attempts int not null default 0,
  consumed boolean not null default false,
  primary key (phone_number, purpose)
);

create table demo_verification_sms (
  request_id uuid primary key references account_challenge(request_id) on delete cascade,
  code text not null
);
