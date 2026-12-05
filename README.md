# Digital Mess Management System

## Project Description
The GIKI mess portal covers student sign-in, Mess In/Out, billing, ingredient inventory, menus, and complaints.

## Team Members & Responsibilities:
* **Bareera Sultan (2023158)** owns login and Mess In/Out.
* **Mahvash Imran (2023294)** owns billing and payments.
* **Zouhair Azam Khan (2023789)** owns inventory, menu, feedback, and alerts.

---

## Billing and Online Payment modules (Mahvash Imran, folder `billing-payment/`)

Run the Maven commands below from inside `billing-payment/`.

### Requirements
Java 22 and Maven 3.9+. Running the tests needs nothing else (they start their own embedded PostgreSQL).
Running the demo needs a PostgreSQL server (see "Run against PostgreSQL" below).

### Build, test and coverage
```bash
mvn clean verify
```
`verify` compiles, runs all tests and **fails if line coverage drops below 60%**. Open
`billing-payment/target/site/jacoco/index.html` for the coverage report. A GitHub Actions workflow
(`.github/workflows/campus-m2.yml`) runs the tests on every push and pull request.

### Run against PostgreSQL
1. Install PostgreSQL 17 (installer includes **pgAdmin 4** and **psql**).
2. Create the database and a user. In **psql** (as the `postgres` superuser):
   ```sql
   CREATE USER mess_user WITH PASSWORD 'choose-a-password';
   CREATE DATABASE mess_db OWNER mess_user;
   ```
3. Tell the program how to connect (PowerShell; the password is never stored in the code):
   ```powershell
   $env:MESS_DB_PASSWORD = "choose-a-password"
   # optional: $env:MESS_DB_URL, $env:MESS_DB_USER (defaults: jdbc:postgresql://localhost:5432/mess_db, mess_user)
   ```
4. Run the demo. It creates the tables (from `billing/schema.sql`) and runs one student's month:
   ```bash
   mvn -q compile exec:java
   ```
5. Open pgAdmin (or psql) and inspect `student_ledgers`, `bills`, `bill_items`, `payment_transactions`, `processed_scan_events`.

### Package layout (`billing-payment/src/main/java/com/giki/mess`)
| Package | Contents |
| --- | --- |
| `billing.model / service / strategy / config / exception` | ledger, bill, billing engine, **Strategy** tariffs, rates, billing errors |
| `payment.model / gateway / factory / service / idempotency / exception` | simulated gateways, **Factory Method**, settlement, atomic duplicate guard |
| `observer` | **Observer** pattern: `AttendanceSubject`, `BillingObserver`, `ScanEvent` |
| `repository`, `repository.persistence` | storage interfaces, in-memory and PostgreSQL implementations |
| `api` | boundary: input validation, structured errors, audit logging |
| `common`, `util` | `Money` (exact paisa), log masking |
| `BillingPaymentModule`, `DemoRunner` | composition root that wires everything together; demo against a real database |

### Design patterns
Factory Method (`PaymentProcessorFactory`), Observer (`AttendanceSubject` / `BillingObserver`),
Strategy (`BillingCalculationStrategy`).

### Notes
Payment gateways are **simulated sandboxes** (HMAC-signed callbacks); no live bank connection is used.
The Attendance module (Bareera) plugs in through `AttendanceDataSource` and `AttendanceSubject`.

## Campus portal


The [campus walkthrough](docs/m2/RUNBOOK.md) covers menus, notification banners, feedback, complaints, and ratings. The [M2 evidence record](docs/m2/MILESTONE-2.md) maps that module's implementation to the original requirements. Use the integrated setup below to run those features with the shared account, attendance, and billing modules.

## Integrated semester demo

Use JDK 22, Maven, and PostgreSQL 17. The integrated portal uses the PostgreSQL-backed accounts and scans from `digital-mess/`, the billing engine from `billing-payment/`, and the root Spring portal.

On Windows with PostgreSQL 17 installed, run `pwsh -File scripts/demo.ps1 -Action Run` from the repository root. Use `-PgBin` to point to a different PostgreSQL bin folder. The script starts an isolated local database and seeds demo accounts on first launch. Keep the same demo password across launches with the same database. The default password is `LocalMessDemo22` and is for this loopback-only demo database.

1. Open http://127.0.0.1:8080 and sign in as `staff`. Add an ingredient with capacity 1,000 g, current stock 200 g, and a 60 g portion for the active meal.
2. During the configured Karachi meal window scan RFID `04A3B2C1`. Repeat immediately to see the duplicate rejection. After six seconds scan again for OUT. Refresh inventory to see one deduction and the below-15% alert.
3. Sign in as Admin and open **Bill** to see daily charges by student. Select a closed month to issue a finalized bill for student.
4. Sign in as `student` in another browser session. Check attendance, the weekly bill preview and the notification banner. Use the simulated JazzCash button on a finalized monthly bill to settle it.
5. Use the same staff and student sessions to publish a menu, submit a complaint and view its status. The admin account can update meal windows and review and update complaints.

For a manually managed PostgreSQL database, set `MESS_DB_URL`, `MESS_DB_USER`, and `MESS_DB_PASSWORD`. Build the attendance and billing projects with `mvn -f digital-mess/pom.xml install` and `mvn -f billing-payment/pom.xml install`, then run the portal with `SPRING_PROFILES_ACTIVE=integrated`. Use `demo,integrated` and set `MESS_DEMO_PASSWORD` only for a disposable demo. In a non-demo setup, provision accounts through the trusted attendance account service and populate `campus_billing_student` with each billable user's existing registration number. Registered absences are currently outside the integrated data source. Credentials and payment gateways are simulated. Complaint tracking and ratings retain the campus module's anonymous design.

Run all three PostgreSQL-backed suites and the combined coverage check with `pwsh -File scripts/demo.ps1 -Action Verify` and Python 3 available on PATH. For a manually managed test database, set `MESS_TEST_DB_URL`, `MESS_DB_USER`, and `MESS_DB_PASSWORD`, install both modules with Maven, run `mvn clean verify` from the root, and run `python scripts/core-coverage.py`.

The [feature and PostgreSQL walkthrough](docs/walkthrough/README.md) explains the code layout and database demo. The [Milestone 3 report](docs/MILESTONE-3.md) describes the final system and demo. The [verification evidence](docs/MILESTONE-3-EVIDENCE.md) records test results, coverage, and commit history.
