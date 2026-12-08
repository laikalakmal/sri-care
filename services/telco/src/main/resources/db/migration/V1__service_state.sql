create table service_state (
  customer_id text not null,
  service_id text not null,
  active boolean not null,
  primary key (customer_id, service_id)
);
