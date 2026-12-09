alter table delivery add column received_at timestamptz;
alter table delivery alter column received_at set default now();

create index delivery_customer_recent_idx
  on delivery (customer_id, received_at desc nulls last, event_id, channel);
