create table checkout_session (
  id uuid primary key,
  order_id uuid not null unique,
  amount numeric(12,2) not null,
  currency char(3) not null,
  outcome text check (outcome in ('SUCCEEDED', 'FAILED', 'CANCELLED')),
  event_id uuid unique,
  next_attempt timestamptz not null default now(),
  delivered boolean not null default false
);
