alter table service_state
    add column tone_id text,
    add column requested_tone_id text;

alter table service_outbox
    add column tone_id text;
