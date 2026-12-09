alter table service_state
  add column operation_id uuid,
  add column desired_active boolean,
  add constraint complete_pending_operation check ((operation_id is null) = (desired_active is null));

create table telco_outbox (
  event_id uuid primary key,
  customer_id text not null,
  service_id text not null,
  active boolean not null,
  occurred_at timestamptz not null default clock_timestamp(),
  published_at timestamptz
);

create index telco_outbox_pending on telco_outbox (occurred_at) where published_at is null;
