create table subscriber (
  customer_id text primary key,
  phone_number text not null unique
);
