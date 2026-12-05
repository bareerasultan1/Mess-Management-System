# Mess Management System walkthrough

Open these feature folders in VS Code during the presentation.

| Folder | What to show |
|---|---|
| [01 Login](01-login/README.md) | Role-specific sign-in, registration, and password changes |
| [02 Attendance](02-attendance/README.md) | Breakfast and persistent Lunch & Dinner status |
| [03 Menu](03-menu/README.md) | CSV publication, daily menu, weekly table, weekday fallback |
| [04 Notifications](04-notifications/README.md) | Menu banners, preferences, reminders and delivery workers |
| [05 Database](05-database/README.md) | PostgreSQL schema and read-only demonstration |
| [06 Billing](06-billing/README.md) | Daily admin charges, weekly student preview and monthly closing |
| [07 Complaints and inventory](07-operations/README.md) | Anonymous complaint tracking, stock and staff alerts |

[Construction checklist and evidence](CONSTRUCTION.md)

Follow each feature guide to its Java package. The shared Security configuration, API error handling and frontend assets remain in shared folders.

Suggested demo order: sign in as a student, show Mess In / Out and Bill, publish a menu as admin, show the student banner and weekly table, then open PostgreSQL in a second terminal.
