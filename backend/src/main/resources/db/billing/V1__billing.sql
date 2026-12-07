create table bill (
  id uuid primary key,
  customer_id text not null,
  period varchar(7) not null,
  issued_on date not null,
  due_on date not null,
  amount numeric(12,2) not null check (amount > 0),
  currency char(3) not null,
  status text not null check (status in ('UNPAID', 'PAID')),
  unique (customer_id, period)
);
create table payment (
  id uuid primary key,
  bill_id uuid not null references bill(id),
  amount numeric(12,2) not null,
  currency char(3) not null,
  status text not null check (status in ('PENDING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
  provider_id uuid unique,
  checkout_url text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create unique index one_pending_payment on payment(bill_id) where status = 'PENDING';
create table callback_receipt (
  id uuid primary key,
  payment_id uuid not null references payment(id),
  outcome text not null,
  received_at timestamptz not null default now()
);
create table billing_outbox (
  id uuid primary key,
  routing_key text not null,
  payload text not null,
  created_at timestamptz not null default now(),
  published_at timestamptz,
  next_attempt timestamptz not null default now()
);
