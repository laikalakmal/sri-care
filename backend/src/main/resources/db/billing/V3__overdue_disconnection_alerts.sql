alter table bill
    add column disconnection_notified_at timestamptz;

create index bill_overdue_unnotified_idx
    on bill (due_on, id)
    where status = 'UNPAID' and disconnection_notified_at is null;
