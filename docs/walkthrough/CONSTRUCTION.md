# SE423 construction check

Reviewed Section 3.1 of the updated joint project guidelines, PDF pages 1–2, and the construction milestone rubrics on pages 3–5.

| Section 3.1 requirement | Where to demonstrate or verify |
|---|---|
| Four or more functional modules | Login and roles, attendance, billing, menu publication, notifications, complaints, and inventory are implemented. Show four through the running app and their source paths in the walkthrough. |
| Object-oriented design and SOLID | Use the design examples below alongside the M1 design and [M3 architecture](../MILESTONE-3.md). |
| At least three justified patterns | Payment processor Factory selects a configured gateway. The reader Adapter normalizes RFID and biometric inputs. The AttendanceSubject Observer publishes physical scan events after persistence. Billing Strategy applies category rules through an interface. |
| Genuine concurrency or asynchronous work | The notification worker and PostgreSQL queue handle asynchronous delivery. Attendance uses per-student serialization and database constraints. See PostgresBehaviorTest and the attendance tests. |
| Defensive programming and exceptions | Spring Security checks role boundaries. CSV import validates rows before publication. The web Errors advice maps validation, conflict and database failures to structured responses. |
| Persistent data with a defined schema | Run the PostgreSQL showcase in the database folder and point to the four schema files. |
| TDD and at least 60% core logic coverage | The recorded M3 snapshot reports 81.36% combined Java **line** coverage. Attendance was 47.92% on its separately measured module report. The original snapshot has raw JaCoCo XML. Local checkpoint commits `435d3c8`, `acb46ff`, `4e95184` demonstrate red, green and refactor. Re-measure on the final pushed commit before treating the recorded percentage as current. |
| Hosted Git history with individually attributable contributions | Check that each member's commits, PRs and feature ownership appear on GitHub. Local history alone does not establish individual contributions on the submitted branch. |
| CI automatically builds/tests on push | [Workflow](../../.github/workflows/campus-m2.yml) configures push/PR builds, uses PostgreSQL and runs the three Maven suites. Capture successful Actions links for the actual submitted commit. |

## SOLID examples to explain

- **SRP:** AttendanceTracker decides scan transitions. BillingServiceImpl calculates bills. Database repositories handle persistence.
- **OCP:** The payment interface and factory let a new gateway implementation be registered without changing the reconciliation logic.
- **LSP:** The simulated gateway implementations support the same processor contract. Shared reconciliation tests exercise interchangeable gateway behavior.
- **ISP:** Attendance separates scan-log and user lookups. Billing reads attendance through its focused AttendanceDataSource port.
- **DIP:** Services depend on repository and gateway interfaces. Composition code supplies JDBC and simulator implementations.

## Milestone review

- **M1 construction:** The local final-labelled PDF covers requirements mapping, team ownership, OO design, SOLID, Factory/Adapter/Observer and branching. Use it as the design baseline and confirm the exact submitted copy.
- **M2 construction:** See the repository's [M2 report and evidence](../m2/MILESTONE-2.md). Explain the evolution from the earlier integration assumptions to the PostgreSQL campus integration and billing attendance port.
- **M3 construction:** Use the [final implementation notes](../MILESTONE-3.md) and [measured evidence](../MILESTONE-3-EVIDENCE.md) alongside the current demo. The later account-profile build passed 27 portal tests and subsequent login changes were presentation updates. The historical 81.36% is from an earlier snapshot.
- **SE431 SQA:** Keep the SQA submissions in their own report folder. Cross-reference the RTM, V&V, Fagan inspection, static-analysis and SCM material when discussing quality evidence. No submission receipt or grading record was reviewed.

## Proposal ownership and implementation changes

The proposal's requirement matrix is in Section 1.5 (page 5). Its Section 3.1 is the architecture diagram. Use the joint guidelines' Section 3.1 for the course minimums.

| Proposal module | Primary owner in the proposal | What to show |
|---|---|---|
| Attendance engine | Bareera Sultan | Shared login and role gates, student meal controls, terminal Adapter, scan data and enrollment records |
| Billing and ledger | Mahvash Imran | Daily amounts, weekly previews, monthly invoice calculation and simulated gateway |
| Inventory and forecasting | Zouhair Azam Khan | Ingredient stock, consumption tracking and low-stock alerts |
| Feedback and alerts | Zouhair Azam Khan | Complaint status workflow, 48-hour escalation, menu notices and delivery workers |

Current campus billing calculates meal charges from persistent attendance and enrollment, with final monthly invoices. The proposal described real-time ledger updates, deductions and late fees. The portal now uses the campus tariff with fixed Project Topi and internet fees and service and gas percentages. The general billing module still contains category and deduction rules. The physical scan Observer remains in the attendance module. The integrated invoice generator reads committed PostgreSQL data through an attendance port.
