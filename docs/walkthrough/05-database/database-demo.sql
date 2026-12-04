\set ON_ERROR_STOP on
\pset pager off
BEGIN READ ONLY;

\echo '1. PostgreSQL tables'
SELECT tablename FROM pg_tables WHERE schemaname = current_schema() ORDER BY tablename;

\echo '2. Demo accounts and recent successful sign-ins'
SELECT username, role, active FROM users
WHERE username IN ('student','student2','staff','admin') ORDER BY role, username;
SELECT u.username, h.role, count(*) AS recorded_logins
FROM campus_login_history h JOIN users u ON u.id=h.user_id
WHERE u.username IN ('student','student2','staff','admin')
GROUP BY u.username,h.role ORDER BY u.username;

\echo '3. Student attendance and ongoing enrollment'
SELECT u.username, s.scan_date, s.meal_type, s.scan_type
FROM scan_logs s JOIN users u ON u.id=s.user_id
WHERE u.username IN ('student','student2')
ORDER BY s.scanned_at DESC LIMIT 12;
SELECT u.username,p.starts_on,p.ends_on
FROM campus_lunch_dinner p JOIN users u ON u.id=p.user_id
WHERE u.username IN ('student','student2')
ORDER BY p.starts_on DESC LIMIT 12;

\echo '4. Published menus and menu notification delivery'
SELECT day, meal, dishes, published FROM campus_menu
WHERE published ORDER BY day DESC,meal LIMIT 10;
SELECT occurred, kind, state FROM campus_event
WHERE kind IN ('MENU','SPECIAL_MEAL')
ORDER BY occurred DESC LIMIT 10;

\echo '5. Complaint status counts and ingredient stock'
SELECT status,count(*) FROM campus_case GROUP BY status ORDER BY status;
SELECT name,stock_grams,capacity_grams FROM inventory_ingredient ORDER BY name LIMIT 10;

\echo '6. Finalized demo invoices in PKR'
SELECT u.username, i.year, i.month, i.net_paisa/100.0 AS total_pkr,i.status
FROM bills i JOIN campus_billing_student b ON b.registration_number=i.student_id
JOIN users u ON u.id=b.user_id
WHERE u.username IN ('student','student2')
  AND EXISTS (SELECT 1 FROM campus_bill_issue x WHERE x.bill_id=i.bill_id)
ORDER BY year DESC,month DESC,u.username LIMIT 12;
ROLLBACK;
