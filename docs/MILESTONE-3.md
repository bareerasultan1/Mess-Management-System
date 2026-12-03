# Digital Mess Management System Milestone 3

SE423 · Week 13 · GIKI

Bareera Sultan (2023158), Mahvash Imran (2023294), and Zouhair Azam Khan (2023785)

Supervisor Dr. Mian Razaq

## System completeness

The integrated portal uses a single set of PostgreSQL accounts for attendance, billing, inventory, menus, and feedback. Staff record Mess In/Out, issue monthly bills, and manage ingredient stock. Students see their attendance, bills, menu, and inbox. Administrators manage meal windows and review complaint escalations.

| Module | Demonstrated behavior |
| --- | --- |
| Login and attendance | Staff and students sign in against persisted accounts. The terminal validates simulated RFID or fingerprint IDs, enforces administrator-configured meal windows, and rejects duplicate and delayed scans. |
| Billing and payments | Accepted entries produce monthly meal charges. Exits add zero charges. Reissuing a bill preserves its identity and issuance notification. Demo JazzCash settlement stops future reminders. |
| Inventory and forecasting | Staff count stock and set grams per serving. Each accepted entry contributes ingredient demand once. The staff desk shows daily meal entries, seven-day forecasts, and low-stock events below 15 percent. |
| Menu and notifications | Staff draft, edit, and publish menus. Students see published meals and inbox notices. The PostgreSQL worker retries failed deliveries and deduplicates recipients. |
| Complaints, feedback, and ratings | Students submit cases anonymously, track them by reference, and rate published meals. Staff move cases through review and resolution. Administrators see escalated complaints. |

The proposal's requirement matrix on page 5 lists authentication and roles, attendance validation, billing and ledgers, inventory and alerts, complaint management, thread safety, and relational persistence. The verification appendix maps each item to its implementation and observable behavior. Hardware readers and payment providers are simulated. Registered absence records and the pre-cutoff reminder listed as deferred in the campus milestone remain outside the integrated flow.

## Architecture and design decisions

| Layer | Responsibility |
| --- | --- |
| Browser and Spring controllers | Session login, role-specific screens, request validation, and staff or student routes. |
| Domain services | Attendance decisions, tariff selection, bill reconciliation, ingredient forecasts, menu publishing, and complaint status. |
| Data and background work | JDBC repositories persist records in PostgreSQL. Scheduled workers reconcile ingredient demand and deliver durable inbox events. |

Spring Security checks role permissions at the portal boundary. The portal delegates authentication to the existing attendance service, which verifies salted PBKDF2 hashes and account status. The attendance repository interfaces keep domain logic independent of JDBC. The device Adapter normalizes scanner-specific payloads before attendance evaluates them.

An attendance transaction locks the student row before reading the last scan and writing the new decision. The database also enforces one entry per student, meal, and day. The Observer publishes after attendance is saved. Billing reads committed entries through an attendance data port and posts charges at bill issuance. This choice keeps monthly billing recoverable from persisted scans and avoids relying on delivery of a process-local event. Billing retains its strategy for tariff categories and its factory for gateway selection.

Bill issuance publishes a stable event into a PostgreSQL outbox. Notification delivery keeps a unique event and recipient key. Case escalation and reminders use the campus clock and can be tested at their time boundaries. Campus uses the account username for its inbox and maps the persisted user ID to a registration number for billing.

The inventory worker reads saved entries and records usage under a PostgreSQL transaction lock. Its unique ingredient and scan key prevents replayed consumption. Staff enter physical stock counts and use forecasts as planning estimates. The forecast averages attendance counts for the last seven completed campus days and applies the configured portion sizes.

The attendance tracker and billing service each own one domain responsibility. Adding a gateway requires implementing and registering a payment processor. The attendance and billing modules depend on focused reader and data-source interfaces. The portal works with any of the existing user subtypes and derives its permissions from their role.

## Test driven development and refactoring

The delayed scan regression failed before the fix because the older event was accepted. The subsequent fix rejected the old timestamp, and the same test verified a later exit still succeeded. The refactor grouped timestamp decisions in a single method before the final regression run. See [verification evidence](MILESTONE-3-EVIDENCE.md) for measured coverage, test totals, and commit IDs.

The final local build passed 378 tests. JaCoCo measured 81.36 percent weighted Java line coverage across the three projects against the 60 percent milestone threshold.

| Before | After | Behavior checked |
| --- | --- | --- |
| The scan decision repeated the previous-scan presence check and evaluated timestamps in separate branches. | A single timestamp validation step evaluates one signed interval. | Duplicate, delayed, and exactly-five-second scans. |
| The demo account runner repeated identical existence and registration steps for every role. | Four account definitions feed a shared registration loop. | Staff and student sign in with seeded accounts, and existing accounts are reused. |
| The billing HTTP controller assembled event identity, wrote delivery metadata, and scheduled reminders. | The reminder service owns those steps in one campus transaction. | Repeated issuance delivers one inbox notice and settlement clears the due reminder. |

## Concurrency and failure recovery

The integrated terminal test starts two independent trackers against PostgreSQL. One records the exit and the other rejects the duplicate. Two inventory workers reconcile the same entries and debit each ingredient once. Campus tests also cover concurrent menu editors, competing delivery workers, overlapping escalation jobs, and a deliberately induced PostgreSQL deadlock with one victim and a successful peer.

The billing gateway outage test verifies that an unsuccessful attempt leaves the account intact and that retrying after recovery can settle the bill. The notification test injects a missing recipient, verifies a scheduled retry, and checks that a permanently failing event reaches its terminal state. A failed menu publication transaction leaves the draft and creates no outbox event.

## Build and GitHub evidence

The integrated workflow builds the attendance, billing, and campus projects on pushes and pull requests. It runs the PostgreSQL-backed suites, checks the 60 percent combined line-coverage gate, and uploads test and coverage reports. Historical [billing CI](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/45017173088), [billing layout CI](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/46834821521), and [campus verification](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/44475235844) are branch-specific runs. Integrated GitHub Actions run links will be added after publishing the submission branch.

## Live demonstration and individual discussion

Run the integrated setup in the [project README](../README.md) using the same Git revision as the submission. Sign in as admin to confirm that a Karachi meal window is active. As staff add an ingredient with capacity 1,000 g, stock 200 g, and a 60 g portion for the active meal. Scan the demo credential, repeat immediately, wait six seconds, and scan out. Refresh inventory and show the 140 g alert. Issue the bill, then use a separate student session to show two scans, one meal charge, the inbox notice, and simulated settlement. Publish a menu, submit and track an anonymous complaint, and show the administrator’s escalation queue.

| Contributor | Discussion prompts |
| --- | --- |
| Bareera Sultan | How does login establish the role? Why does the attendance transaction lock a PostgreSQL row? Why do late events and duplicate scans need separate checks? |
| Mahvash Imran | How does one accepted entry become one bill item? How do billing strategies change tariffs? What happens on a gateway outage or callback replay? |
| Zouhair Azam Khan | Why does menu publishing commit with event creation? How do inventory workers avoid consuming an entry twice? How are complaint identity and escalation handled? |

For the attendance discussion, explain that Spring Security gets the role from the persisted account. The per-student PostgreSQL row lock protects the interval between reading the last scan and writing the next one across separate terminals. A recent duplicate is a legitimate timestamp arriving too soon, while a delayed event predates the current attendance state. Show the failing test commit and then the corrected run.
