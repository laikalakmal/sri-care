create table delivery (
  event_id uuid not null,
  channel text not null,
  customer_id text not null,
  event_type text not null,
  message text not null,
  status text not null default 'PENDING' check (status in ('PENDING','SENT','FAILED')),
  attempts integer not null default 0,
  next_attempt timestamptz not null default now(),
  error_category text,
  primary key (event_id, channel)
);
