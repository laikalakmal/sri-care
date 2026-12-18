create table data_top_up (
    customer_id text not null,
    operation_id uuid not null,
    data_mb integer not null check (data_mb > 0),
    event_id uuid not null unique,
    confirmed_at timestamptz,
    primary key (customer_id, operation_id)
);

create unique index one_pending_top_up on data_top_up(customer_id) where confirmed_at is null;

alter table service_outbox add column data_mb integer check (data_mb > 0);
