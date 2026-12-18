alter table service_outbox
    add column event_status text
        check (event_status is null or event_status in ('SERVICE_ISSUE', 'DISCONNECTION_SCHEDULED'));
