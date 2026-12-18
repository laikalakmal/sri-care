alter table provisioned_service
    add column tone_id text;

alter table provisioning_receipt
    add column tone_id text;
