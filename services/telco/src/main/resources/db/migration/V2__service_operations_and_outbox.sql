alter table service_state
    add column operation_id uuid,
    add column requested_active boolean,
    add constraint pending_operation_complete check ((operation_id is null) = (requested_active is null));

create table service_outbox (
    event_id uuid primary key,
    customer_id text not null,
    service_id text not null,
    active boolean not null,
    occurred_at timestamptz not null default now(),
    published_at timestamptz
);

create index service_outbox_pending on service_outbox(occurred_at, event_id) where published_at is null;
