alter table checkout_session
    add column card_type text
        check (card_type is null or (card_type in ('CREDIT', 'DEBIT')
            and outcome is not null and outcome in ('SUCCEEDED', 'FAILED')));
