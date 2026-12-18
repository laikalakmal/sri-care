create table chat_message (
  seq bigserial primary key,
  customer_id text not null,
  sender text not null check (sender in ('CUSTOMER', 'AGENT')),
  body text not null,
  sent_at timestamptz not null default now()
);

create index chat_message_customer_seq_idx on chat_message(customer_id, seq);
