create table provisioning_receipt (
    customer_id text not null,
    service_id text not null,
    operation_id uuid not null,
    active boolean not null,
    primary key (customer_id, service_id, operation_id),
    foreign key (customer_id, service_id) references provisioned_service(customer_id, service_id)
);
