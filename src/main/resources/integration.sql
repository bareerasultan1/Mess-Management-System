create table if not exists campus_billing_student (
    user_id bigint primary key references users(id),
    registration_number varchar(7) not null unique check (registration_number ~ '^20[0-9]{5}$')
);
create table if not exists campus_bill_issue (
    bill_id varchar(100) primary key,
    occurred_at timestamptz not null default now()
);
