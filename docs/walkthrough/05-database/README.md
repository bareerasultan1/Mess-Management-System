# PostgreSQL demo

Start the local demo. In a second PowerShell terminal, run:

```powershell
pwsh -File "C:\Users\Laptop Arena\Documents\Codex\2026-12-03\no\outputs\Start-Mess-Demo.ps1" -DatabaseShell
```

At the `psql` prompt, run the following command. Use forward slashes in the quoted path.

```text
\i 'C:/Users/Laptop Arena/Documents/Codex/2026-12-03/no/outputs/Mess-System-Walkthrough/05-database/database-demo.sql'
```

The script runs in a read-only transaction. It lists tables, shows the seeded demo accounts and their attendance, and previews menu, notification, complaint status and bill records. Zero rows mean there is no matching demo activity yet. To leave PostgreSQL, type `\q`.

| Schema source | Purpose |
|---|---|
| [Attendance schema](../../../digital-mess/db/schema.sql) | Accounts and physical or breakfast scan records |
| [Campus schema](../../../src/main/resources/schema.sql) | Menu, events, delivery records, complaints and reminders |
| [Integration schema](../../../src/main/resources/integration.sql) | Profile settings, login history, enrollments, inventory and billing links |
| [Billing schema](../../../billing-payment/src/main/resources/billing/schema.sql) | Ledgers, invoices, line items and payment transactions |

The demo launcher opens the same PostgreSQL database used by the application. Use demo data for the presentation.
