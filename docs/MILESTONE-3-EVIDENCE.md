# Milestone 3 Verification Evidence

## Proposal requirement traceability

Source is the Digital Mess Management System proposal dated 8 October 2026, section 1.5 on page 5 and section 3.1 on page 7.

| Construction minimum | Implementation and test evidence |
| --- | --- |
| Authentication and roles | PostgreSQL account lookup, salted password verification, and Spring role checks. AuthServiceTest, PortalAccessTest, and IntegratedMessTest. |
| Attendance validation | Reader Adapter, configured time windows, ordering, debounce, and one entry per meal. AttendanceTrackerTest and IntegratedMessTest. |
| Billing and ledgers | JDBC-backed ledger, tariff strategies, monthly invoices, and simulated payment reconciliation. BillingPaymentEndToEndIntegrationTest and IntegratedMessTest. |
| Inventory and alerts | Ingredient stock, demand from saved entries, seven-day average forecast, and persistent staff alerts below 15%. IntegratedMessTest verifies duplicate protection, the exact boundary, and the forecast. |
| Complaint management | Anonymous reference and status tracking, role-scoped staff review, and the configured 48-hour default escalation. PostgresBehaviorTest and PortalAccessTest. |
| Thread safety | Student row locking, database uniqueness, separate notification claims, and serialized inventory reconciliation. IntegratedMessTest, PostgresBehaviorTest, and IdempotencyConcurrencyTest. |
| Relational persistence | PostgreSQL repositories and migrations for accounts, attendance, billing, inventory, and campus services. PostgreSQL repository tests and integrated acceptance scenarios. |

## Red green refactor record

435d3c8 added the executable regression test and it failed with “Expected ScanRejectedException to be thrown, but nothing was thrown.” It ran one test with one failure.

acb46ff rejected older timestamps under the per-student decision lock. The same command ran one test with zero failures.

4e95184 grouped timestamp checks, removed repetitive demo seeding, and moved bill announcement responsibilities to the reminder service. The final test and coverage results below include these changes.

## Measured results

| Maven suite | Tests passed | Java line coverage |
| --- | --- | --- |
| Login and attendance | 38 | 219 / 457 (47.92%) |
| Billing and payments | 322 | 1,170 / 1,254 (93.30%) |
| Campus and system integration | 18 | 405 / 494 (81.98%) |
| Combined | 378 | 1,794 / 2,205 (81.36%) |

All three suites completed with zero failures, errors, or skipped tests on 3 December 2026 using PostgreSQL 17.12, Maven 3.9.11, and JaCoCo 0.8.14. The local host used JDK 25 to run the build, with the projects retaining their configured Java targets. SpotBugs was omitted in the local billing run because its pinned version failed to initialize under JDK 25. The GitHub workflow runs the configured build checks on JDK 22.

The attendance module report includes the console and JDBC sources. Campus tests exercise the attendance JDBC implementations, while the aggregation uses the attendance module's separately recorded JaCoCo results. The raw [attendance](m3/attendance-jacoco.xml), [billing](m3/billing-jacoco.xml), and [campus](m3/campus-jacoco.xml) XML reports preserve the measured line counters.

## Deliberately exercised failures

| Scenario | Checked outcome |
| --- | --- |
| Gateway unavailable | No successful settlement during outage. Retrying after recovery settles the bill. |
| Notification failure | Missing recipients are retried. A persistent failure reaches the terminal state after five attempts. |
| Opposing lock order | PostgreSQL selects one deadlock victim and the other transaction can complete. |
| Failed menu publication | The transaction rolls back and the draft survives without an outbox event. |

## Reproducing the evidence

Use JDK 22, Maven, PostgreSQL, and Python 3. Run the README verification steps. JaCoCo XML files are generated under target/site/jacoco in each module. The workflow publishes them with the Surefire reports. The weighted percentage divides total covered lines by total instrumentable lines across the three reports.

## CI provenance

The linked GitHub Actions runs in the report verified the original billing, billing-layout, and campus commits. The integrated workflow is configured on the Milestone 3 branch. Publishing and capturing integrated runs require repository write access.
