create table provisioning_operation (
  id uuid primary key,
  customer_id text not null,
  service_id text not null,
  active boolean not null,
  accepted boolean not null
);
