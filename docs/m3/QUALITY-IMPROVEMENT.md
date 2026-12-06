# Milestone 3 refactoring and quality improvement

6 December 2026 · Digital Mess Management System · SE423 and SE431

## Executive summary

Three local commits make event audience requirements explicit, give feedback transitions a focused owner, and make the delivery pool own its worker capacity. A separate verified correction rejects NUL characters in notification fields before PostgreSQL receives them. The final run passed 87 Java domain and contract checks, the worker saturation check, and the standalone PostgreSQL suite, including five contention scenarios and two failure injections.

The published integrated baseline at `d4ca7ac` passed 383 Maven tests with 82.18% weighted Java line coverage. The user ran the full verification on `0483c22` on 6 December. All 385 tests passed, including both new Spring/PostgreSQL workflows. The candidate reached 83.01% overall Java line coverage and 92.21% on the documented core-package subset. The Maven PMD report was generated. [Verification evidence](quality-evidence/maven-verification-0483c22.txt)

## Baseline and scope

The isolated checkout `mess-m3-quality` starts at the exact upstream Git commit `d4ca7ac7c6b896a973fcaf51b552efe282fbec4b`, tree `f3428c7401013ccdb97dd8cddd8bce75311bb4d4`. All 271 tracked files matched their Git blobs before changes. The checkout is shallow and lacks the upstream parent history. Direct Git transport failed, while GitHub supplied the baseline object metadata and source comparison used to verify a local source copy. The two earlier HTTP workflows, three standalone SQL checks and integration evidence were carried forward at `9395f78`. The original feature branch and integration worktree were preserved. [Prior integration report](INTEGRATION-TESTING.md)

The published [Actions run](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/47046454302) ran 38 attendance, 327 billing and 18 campus tests with no failure, error or skip. Its checkout, Maven suites, PMD step, coverage gate and artifact upload passed. The candidate run passed 38 attendance, 327 billing and 20 campus tests with no failure, error or skip. Both added `CampusWorkflowTest` cases passed.

The portable checks used Windows, Python 3.10, JDK 21 and PostgreSQL 17.4 in single-user mode with a copied disposable cluster. The successful full build used Windows PowerShell 7, Oracle JDK 23.0.2, Maven 3.9.9 and a local PostgreSQL 17 test cluster. Running from the user's Windows terminal restored Maven Central and loopback access. Project CI uses JDK 22 and a disposable PostgreSQL 17 service.

## Code-quality audit and remediation order

| ID | Finding and location | Severity, maintainability and correctness implications | Effort | Disposition |
| --- | --- | --- | --- | --- |
| CAPA-04 | `AlertEvent` accepted NUL in database-bound text | Medium. Invalid payload could fail at persistence and require transaction recovery. The original Java test expectation failed. | Low | Corrected and verified at the contract boundary |
| RF-01 | Event audience was inferred by a list of three kinds in the record constructor | Medium maintenance impact. A new event kind would silently use the broadcast rule unless developers also edited a separate expression. | Low | Refactored and characterized |
| RF-03 | The scheduled poll loop and executor both hard-coded capacity as two | Medium maintenance impact. Changing one may underuse workers or increase rejected submissions. Current saturation behavior was sound. | Low | Refactored and checked with latches |
| RF-02 | A general-purpose `Rules` class owned feedback state transitions alongside text, rating, pagination and reminder checks | Low runtime impact, medium maintainability impact. Reviewing a change to the feedback lifecycle required inspecting a mixed-responsibility class. | Low | Refactored and checked across the transition matrix |
| QD-01 | `Delivery.runOne` combines claiming, JDBC mapping, the nested savepoint, retry calculation and progress recording | Medium maintenance impact. Changing the placement of retry updates can affect transaction recovery. | Medium | Open technical debt. Current transaction and recovery behavior passed the Spring/JDBC suite. |
| QD-02 | The cursor decision in `PostgresInbox.deliver` and `deliver_page.sql` each assume a 128-row page | Medium maintenance impact. The two values can drift and change fan-out completion. Current replay and fan-out passed baseline tests. | Medium | Open. Any change needs a JDBC binding check and partition boundary tests. |
| QD-03 | `MenuRepository.list` implements optional predicates and bindings in two places | Low to medium maintenance impact. A new filter can add a predicate without its parameter. Published-only filtering passed existing tests. | Medium | Open. A query rewrite would need runnable integration and query-plan checks. |

The audit also reviewed the menu and feedback services, web exception mapping, alert contracts, repositories, executor, and unit and integration test call sites. The separate JDBC repositories and domain services had identifiable responsibilities. The reviewed classes did not present an inheritance hierarchy, a mutable collection exposed through a service, or a justified case for adding polymorphism. The menu announcement already depends on `EventPublisher`, and delivery on `AlertSubscriber`. The main remaining coupling is between transaction-sensitive code and Spring JDBC. The scope did not call for changing those boundaries.

## Before and after

### RF-01 · Explicit notification audiences · f555ae8

**Files and method.** `AlertEvent.java`, enum `Kind` and the compact record constructor. **Principle.** Information hiding and OCP. Declaring each constant now requires choosing its audience. The enum names, order, case, wire fields, and construction rules for all existing values were preserved.

Before

```java
public enum Kind { BILL, MENU, ANNOUNCEMENT, DUE, OVERDUE, SPECIAL_MEAL }
boolean individual = kind == Kind.BILL || kind == Kind.DUE || kind == Kind.OVERDUE;
```

After

```java
BILL(true), MENU(false), ANNOUNCEMENT(false), DUE(true), OVERDUE(true), SPECIAL_MEAL(false);
private final boolean requiresRecipient;
```

The constructor reads the selected kind's metadata. An exhaustive switch was considered. Enum metadata keeps the choice at the declaration and needs no new service or interface. All six kinds were characterized with the permitted audience and with forbidden missing, targeted or blank recipients. All 85 checks and the worker test passed before and after this commit. [Before](quality-evidence/characterization-before.txt) · [After](quality-evidence/rf-01.txt)

### RF-02 · Feedback lifecycle ownership · a61c7bf

**Files and methods.** `Rules.transition` moved to `CaseTransitions.allows`, called by `Feedback.move`. **Principle.** SRP and high cohesion. The transition matrix has one named owner that can be tested without Spring or JDBC. The service still rejects a missing source state before calling the policy and converts a failed compare-and-set update into a conflict.

Before

```java
if (from == null || !Rules.transition(from, to)) // reject invalid transition
```

After

```java
if (from == null || !CaseTransitions.allows(from, to)) // reject invalid transition
```

The three legal edges and default denial use the original switch. A typed state enum was considered. It would also change how HTTP and SQL strings are converted and increase the verification scope. The Git call-site audit found the feedback service and the characterization test as the callers of the old utility method. The test exercises 36 source/destination pairs and six null destinations. All 85 checks and the worker test passed before and after. The SQL stale-transition check preserved the resolution timestamp. The logged-in MockMvc transition case also passed against PostgreSQL. [After](quality-evidence/rf-02.txt) · [SQL](quality-evidence/final-postgres.txt)

### RF-03 · Delivery pool owns dispatch capacity · 66e4d31

**Files and methods.** `Workers.poll`, `DeliveryPool.offerDrains`, and `WorkerChecks`. **Principle.** Encapsulation and low coupling. The scheduler delegates one poll. The executor capacity and maximum number of attempted submissions now use the same `WORKER_COUNT`. The queue stays a `SynchronousQueue`. The first rejected submission still ends the poll.

Before

```java
for (int i = 0; i < 2; i++) {
    if (!pool.offer(this::drain)) return;
}
```

After

```java
pool.offerDrains(this::drain);
```

A getter for pool capacity would fix the duplicate literal while leaving the scheduler responsible for slot allocation. The selected change keeps that responsibility inside the pool. Before and after, latches proved two distinct background threads, bounded waiting, no caller-thread execution, and drain on release. The updated test also checks that a poll made while both workers are occupied never queues a later runnable. All 85 domain checks passed. [Before](quality-evidence/rf-02.txt) · [After](quality-evidence/rf-03.txt)

## Defect and CAPA disposition

| ID | Finding, action and verification | Disposition |
| --- | --- | --- |
| CAPA-04 | A Java notification summary containing an embedded NUL was accepted at `804e6c0`. PostgreSQL independently rejected the UTF-8 payload containing byte `0x00`. At `7a50e77`, constructor validation rejected NUL in both summary and recipient. The same suite then passed all 87 checks. | Closed for the tested inputs. The full Spring suite also passed on the candidate. |
| CAPA-01 | M2 added NUL rejection in `Rules.text`. The final run still rejects the original menu/feedback text fixture. | Prior closure reconfirmed for that fixture. CAPA-04 concerns the separate notification contract. |
| CAPA-02 / CAPA-03 | M2 addressed five Pylint findings in the PostgreSQL and HTTP scripts. Historical before/after logs show five to zero. The current Python installation has no Pylint module. | Prior closure retained for the recorded revision. Current lint recheck remains open. |
| M3-CAPA-01 | Earlier version of the team report retained the 378-test coverage numbers. The current integration report and its CI excerpt identify the two revisions separately. | Reconciled in the supplementary evidence. The historical XML is retained with its own provenance. |
| M3-CAPA-02 / M3-CAPA-03 | Menu edit and feedback resolution HTTP coverage was added during integration. Standalone SQL and domain scenarios passed. The two MockMvc workflows also passed on the candidate. | Closed for the covered workflows. |
| INS-M2-01 | Recorded Fagan inspection covers attendance and fingerprint flow. Attendance C01–C07 and the recorded fingerprint retest belong to that review. The project has no recorded attendance inspection evidence covering these three campus modules. | Existing attendance record preserved. Individual dispositions were not reopened or claimed here. |

CAPA-04 is a corrective behavior change for an unpersistable input. RF-01 through RF-03 are behavior-preserving changes and reduce the chance of future drift. The new Java tests use the existing `RulesTest` entry points and the standalone script. [Red](quality-evidence/capa-04-red.txt) · [Green](quality-evidence/capa-04-green.txt) · [PostgreSQL rejection](quality-evidence/nul-postgres.txt)

## Static analysis and build comparison

| Check | Before | After |
| --- | --- | --- |
| JDK 21 `javac --release 21 -Xlint:all -Werror` on offline production and test classes | Passed · 0 warnings or errors | Passed · 0 warnings or errors |
| JDK `jdeprscan --release 21` on offline classes | 0 deprecated Java SE uses reported | 0 reported |
| All campus Java sources parsed | 37 on published baseline | 39 including the carried-forward HTTP test and the new case policy |
| Syntax for JavaScript and Python | Historical JavaScript check passed | Node syntax and Python byte compilation passed |
| Maven PMD 3.26.0 | Reanalyzed compiled `d4ca7ac` offline with PMD 7.7.0. One priority-3 finding. | Two priority-3 findings. Report generation succeeded. |
| Billing SpotBugs | Published CI reports 0 bug instances and 0 errors | 0 bug instances and 0 errors |
| Pylint | Historical 5 warnings corrected. Local module missing. | Local module missing. |

Both PMD reports flag the existing empty loop body in `Workers.drain`. The loop's condition calls `delivery.runOne()` and bounds the drain to eight events. The candidate also reports `UnusedPrivateField` for `Kind.requiresRecipient`, which the enclosing `AlertEvent` constructor reads directly. That finding is a false positive. The source and PMD rules stayed intact for the verified build. The XRef and parent-menu warnings in the terminal output concern HTML report rendering. [PMD and test evidence](quality-evidence/maven-verification-0483c22.txt)

## Coverage comparison

The repository gate sums Java production-line counters from the three Maven reports. The narrower core indicator below sums package counters for attendance services, adapter, domain and observers, billing and payment rules and flows, and campus menus, feedback, notifications, contracts, domain and inventory. Controllers, generic persistence and application launchers sit outside that diagnostic subset. This package selection does not change CI. The inventory package contains some JDBC-backed business code. The full gate and total counters still include instrumentable lines in all excluded packages.

| Scope | Retained JaCoCo at 195417c line / branch | Published d4ca7ac | Local candidate |
| --- | --- | --- | --- |
| Overall Java production | 1,794/2,205 · 81.36% / 634/898 · 70.60% | 1,905/2,318 · 82.18% line / branch total unavailable in the CI log | 1,930/2,325 · 83.01% / 654/901 · 72.59% |
| Narrow core packages | 1,173/1,282 · 91.50% / 502/651 · 77.11% | Diagnostic counters unavailable in the CI log | 1,243/1,348 · 92.21% / 518/654 · 79.20% |
| Campus menu | 18/18 · 100.00% / 7/8 · 87.50% | — | 18/18 · 100.00% / 7/8 · 87.50% |
| Campus alerts | 72/84 · 85.71% / 17/28 · 60.71% | — | 75/86 · 87.21% / 21/28 · 75.00% |
| Campus feedback | 17/19 · 89.47% / 9/16 · 56.25% | — | 17/19 · 89.47% / 11/16 · 68.75% |
| Shared event contracts | 13/14 · 92.86% / 18/22 · 81.82% | — | 19/19 · 100.00% / 20/20 · 100.00% |

Overall line coverage increased by 0.83 percentage points compared with the published main run. Campus line coverage rose from 81.98% to 85.83%. JaCoCo measured the complete Maven run. The earlier offline IntelliJ results cover only `Rules`, `AlertEvent`, `BillingAdapter`, `DeliveryPool`, and the extracted `CaseTransitions`. That subset went from 40/43 covered lines at the published baseline to 47/50 at the candidate. [Retained XML breakdown](quality-evidence/retained-jacoco-breakdown.txt) · [Final offline counters](quality-evidence/final-offline-coverage.txt)

## Regression, concurrency and robustness

The final standalone PostgreSQL suite passed menu visibility and publication, stale write detection, rating boundaries, event replay and recipient deduplication, complaint escalation and the three follow-up SQL cases. The held-transaction suite passed competing menu edits, outbox claim and reclaim, duplicate inbox delivery, and resolution on both sides of escalation. The changed worker dispatch ran under a latch-controlled saturation test with no arbitrary sleep.

Two independent failures were injected in PostgreSQL during the final run. A rejected outbox insert rolled back a preceding menu update and its version increment. A recipient foreign-key violation left no inbox receipt, and a valid recipient on retry produced exactly one receipt. These exercises use the production SQL and intentionally separated transactions. The existing Spring baseline additionally exercised asynchronous retry and deadlock detection through Maven in CI. [SQL results](quality-evidence/final-postgres.txt) · [Contention](quality-evidence/final-locks.txt)

## Reproduction

From this checkout on a host with JDK 22+, Maven and disposable PostgreSQL, set `MESS_TEST_DB_URL`, `MESS_DB_USER` and `MESS_DB_PASSWORD` for the test database. Install both modules before building the campus project. The Windows `scripts/demo.ps1 -Action Verify` also provisions a private test database when the prerequisites are available.

```powershell
mvn -B -f digital-mess/pom.xml clean install
mvn -B -f billing-payment/pom.xml clean install
mvn -B clean verify pmd:pmd
python scripts/core-coverage.py
python scripts/quality-coverage.py digital-mess/target/site/jacoco/jacoco.xml billing-payment/target/site/jacoco/jacoco.xml target/site/jacoco/jacoco.xml
```

To reproduce the historical breakdown, pass the retained `docs/m3/attendance-jacoco.xml`, `docs/m3/billing-jacoco.xml` and `docs/m3/campus-jacoco.xml` in that order. To reproduce the local evidence, point at a stopped, disposable PostgreSQL 17 fixture and the installed IntelliJ coverage agent JAR.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$agentJar = 'D:\path\to\intellij-coverage-agent.jar'
$fixtureData = 'D:\path\to\disposable\pgdata'
$pgBin = 'C:\Program Files\PostgreSQL\17\bin'
pwsh -NoProfile -File scripts/offline-coverage.ps1 -AgentJar $agentJar
& "$env:JAVA_HOME/bin/jdeprscan.exe" --release 21 target/domain-check
& "$env:JAVA_HOME/bin/java.exe" scripts/SourceCheck.java
python scripts/postgres-check.py --pg-bin $pgBin --standalone-data $fixtureData
python scripts/postgres-check.py --pg-bin $pgBin --standalone-data $fixtureData --held-locks
```

## Milestone 3 evidence mapping

| Criterion | Status on this branch |
| --- | --- |
| Three distinct refactorings and before/after evidence | Three source commits, baseline characterization and scoped verification recorded |
| Defensive programming, corrective action and regression | CAPA-04 red and green commits recorded with actual failing and passing executions |
| 60% automated core coverage | The candidate passed the gate with 83.01% overall line coverage. The narrower core-package subset measured 92.21%. |
| Concurrency and two deliberate failures | Executed on the local PostgreSQL fixture, plus the worker saturation check |
| Automated build, regressions and static tools | Candidate Maven build passed with 385 tests. Both new HTTP workflows passed. JaCoCo and PMD reports were generated. A CI run of the candidate is pending. |
| Traceability and reproducibility | Commit IDs, case references and exact verification commands recorded. M2 vector-level coverage and outstanding CAPA tracking remain in the integration report. |

The 500-user mixed acceptance workload and real browser walkthrough from the integration phase remain open. The branch is verified locally. Candidate CI and the team submission package remain outstanding.

## AI usage log

6 December 2026 · OpenAI Codex. Verified the upstream commit and file identities, imported the earlier integration evidence into the isolated checkout, reviewed project sources and the Fagan, RTM, CAPA and static-analysis material, added characterization cases, implemented the three local refactorings and the NUL rejection, ran the recorded checks, and wrote the coverage analysis and report. The duplicate-cursor-size and transaction-boundary findings were left for a runnable Spring/JDBC suite.

6 December 2026 · The user ran the full Windows verification. Codex checked the Surefire, JaCoCo, PMD and SpotBugs reports, reanalyzed the compiled baseline with the same PMD version, and updated the evidence with the observed results.
