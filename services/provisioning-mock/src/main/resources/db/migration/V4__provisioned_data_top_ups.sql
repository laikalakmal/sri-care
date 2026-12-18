create table provisioned_data_top_up (
    customer_id text not null,
    operation_id uuid not null,
    data_mb integer not null check (data_mb > 0),
    primary key (customer_id, operation_id)
);
