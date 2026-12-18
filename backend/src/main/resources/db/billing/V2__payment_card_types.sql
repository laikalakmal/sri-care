alter table payment
    add column card_type text
        check (card_type is null or (card_type in ('CREDIT', 'DEBIT') and status in ('SUCCEEDED', 'FAILED')));

alter table callback_receipt
    add column card_type text
        check (card_type is null or (card_type in ('CREDIT', 'DEBIT') and outcome in ('SUCCEEDED', 'FAILED')));
