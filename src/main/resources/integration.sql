create table if not exists campus_billing_student (
    user_id bigint primary key references users(id),
    registration_number varchar(7) not null unique check (registration_number ~ '^20[0-9]{5}$')
);
create table if not exists campus_bill_issue (
    bill_id varchar(100) primary key,
    occurred_at timestamptz not null default now()
);
create table if not exists inventory_ingredient (
    id bigint generated always as identity primary key,
    name varchar(80) not null unique,
    capacity_grams bigint not null check (capacity_grams between 1 and 1000000000),
    stock_grams bigint not null check (stock_grams between 0 and capacity_grams),
    breakfast_grams integer not null check (breakfast_grams between 0 and 100000),
    lunch_grams integer not null check (lunch_grams between 0 and 100000),
    dinner_grams integer not null check (dinner_grams between 0 and 100000),
    tracked_from timestamptz not null
);
create table if not exists inventory_consumption (
    ingredient_id bigint not null references inventory_ingredient(id),
    scan_id bigint not null references scan_logs(id),
    demand_grams integer not null check (demand_grams > 0),
    primary key (ingredient_id, scan_id)
);
create index if not exists inventory_accepted_scans on scan_logs(scanned_at,id) where scan_type='IN';
create table if not exists inventory_alert (
    id bigint generated always as identity primary key,
    ingredient_id bigint not null references inventory_ingredient(id),
    stock_grams bigint not null,
    occurred_at timestamptz not null
);
create table if not exists campus_meal_window (
    meal_type varchar(10) primary key check (meal_type in ('BREAKFAST','LUNCH','DINNER')),
    starts_at time not null,
    ends_at time not null,
    check (starts_at < ends_at)
);
insert into campus_meal_window(meal_type,starts_at,ends_at) values
    ('BREAKFAST','07:00','09:30'), ('LUNCH','12:00','14:30'), ('DINNER','19:00','21:30')
on conflict do nothing;
