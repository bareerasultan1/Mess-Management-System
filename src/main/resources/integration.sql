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
alter table users add column if not exists created_at timestamptz not null default '-infinity';
alter table users alter column created_at set default now();

create table if not exists campus_profile_settings (
    user_id bigint primary key references users(id),
    notifications boolean not null,
    menu_updates boolean not null,
    payment_reminders boolean not null,
    dark_mode boolean not null
);
create table if not exists campus_lunch_dinner (
    user_id bigint not null references users(id),
    starts_on date not null,
    ends_on date check (ends_on >= starts_on),
    primary key (user_id, starts_on)
);
create unique index if not exists campus_lunch_dinner_open
    on campus_lunch_dinner(user_id) where ends_on is null;

create or replace function campus_meal_days(first_day date, last_day date)
returns table(user_id bigint, day date, breakfast boolean)
language sql stable as $meal_days$
    select s.user_id,s.scan_date,s.meal_type='BREAKFAST'
    from scan_logs s where s.scan_type='IN' and s.scan_date between first_day and last_day
    union
    select p.user_id,g.day::date,false from campus_lunch_dinner p
    cross join lateral generate_series(
        greatest(p.starts_on,first_day)::timestamp,
        least(coalesce(p.ends_on,last_day),last_day)::timestamp, interval '1 day'
    ) g(day)
    where p.starts_on<=last_day and coalesce(p.ends_on,last_day)>=first_day
$meal_days$;

create table if not exists campus_bill_close (
    registration_number varchar(7) not null,
    period_start date not null,
    primary key (registration_number, period_start)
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
create table if not exists campus_login_history (
    id bigint generated always as identity primary key,
    user_id bigint not null references users(id),
    role varchar(10) not null check (role in ('STUDENT','STAFF','ADMIN')),
    logged_at timestamptz not null default now()
);
create table if not exists persistent_logins (
    username varchar(64) not null,
    series varchar(64) primary key,
    token varchar(64) not null,
    last_used timestamp not null
);
create table if not exists campus_password_reset (
    user_id bigint primary key references users(id),
    token_hash varchar(64) not null,
    expires_at timestamptz not null
);
