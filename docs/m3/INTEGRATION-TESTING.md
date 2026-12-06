# Milestone 3 integration testing

Baseline verification date 3 December 2026. Candidate verification date 6 December 2026. Scope covers Menu Management, Notifications, and Feedback, plus their integration with shared accounts, attendance, billing, and inventory.

## Baselines and coverage

| Revision | Verification | Passed | Failed / errors / skipped | Weighted Java line coverage |
| --- | --- | ---: | --- | ---: |
| `6815c2f` · Menu-notifications-feedback | [Campus M2](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/44475235844) | 14 | 0 / 0 / 0 | Campus only. The Maven log confirms report generation. |
| `195417c` · milestone-3 | [Integrated verification](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/47041647924) | 378 | 0 / 0 / 0 | 1,794 / 2,205 · 81.36% |
| `d4ca7ac` · main | [Integrated verification](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/47046454302) | 383 | 0 / 0 / 0 | 1,905 / 2,318 · 82.18% |
| `0483c22` · milestone-3-quality | [Full local verification](quality-evidence/maven-verification-0483c22.txt) | 385 | 0 / 0 / 0 | 1,930 / 2,325 · 83.01% |

GitHub's branch and ancestry data place the original campus commit and the Milestone 3 branch in `main` at `d4ca7ac7c6b896a973fcaf51b552efe282fbec4b`. The change from the Milestone 3 branch to `main` includes the team's billing CAPA work. The candidate adds two passing campus workflows and raises campus line coverage from 81.98% to 85.83%.

| Main suite | Passed | Covered / instrumentable lines | Line coverage |
| --- | ---: | ---: | ---: |
| Attendance and login | 38 | 219 / 457 | 47.92% |
| Billing and payments | 327 | 1,281 / 1,367 | 93.71% |
| Campus and system integration | 18 | 405 / 494 | 81.98% |

The pipeline's `core-coverage.py` gate measures all instrumentable Java production lines across the three Maven modules, including infrastructure and controllers. The candidate's overall result passed the 60% gate. The separately defined core-package subset measured 92.21% line coverage. Frontend JavaScript is outside these JaCoCo metrics. [Core and per-module coverage](QUALITY-IMPROVEMENT.md#coverage-comparison)

GitHub Actions used Ubuntu, JDK 22, Maven, PostgreSQL 17, and JaCoCo 0.8.14. The attendance and billing installs, campus verify with PMD, coverage gate, and artifact upload all succeeded. Full CI reports are in the [workflow artifact](https://github.com/bareerasultan1/Mess-Management-System/actions/runs/47046454302/artifacts/15689429377). Selected lines from each job are retained in [evidence](evidence).

Initial local execution used Windows, JDK 21 for the dependency-free suite, JDK 23 for syntax checking, Python 3.10, and PostgreSQL 17.4. Git transport failed in that environment. A disposable copy of `main` was reconstructed from committed files and the GitHub comparison and checked against all 271 tracked blob IDs. Original branch files and uncommitted work were preserved. The initial work session had Maven Central and PostgreSQL loopback restrictions. On 6 December the user ran the full suite from a regular Windows terminal, with JDK 23.0.2 and the script's disposable PostgreSQL database. Browser acceptance remains separate from MockMvc verification.

## Traceability and outcomes

Case identifiers refer to the M2 RTM and the combined black-box and white-box design. All fixture records are synthetic. The results below give the executed layer for each case. Some multi-vector designs are represented by a subset of their inputs.

| Requirement / case | Implementation and inputs | Expected and observed result | Status |
| --- | --- | --- | --- |
| MENU-01, QA-05 / MN-01a | `PortalAccessTest.rolesCsrfAndDraftVisibility` and `MenuSliceTest.publishedMenuSurvivesReplayWithOneAlertPerStudent`. Staff creates a draft, authenticated students browse, then the menu is published. | Staff sees the draft. Students see the menu after publication. Anonymous browsing and a student on the staff route are denied. | Passed on `main` CI |
| MENU-02 / MN-02a | `DomainChecks` and `PortalAccessTest.rolesCsrfAndDraftVisibility`. Exercise invalid text and an authenticated CSRF-bearing request with blank dishes. | Domain validation rejects invalid text and the HTTP request returns 400. | Passed in the local JDK suite and `main` CI |
| MENU-02 / MN-02b, WM01-WM03 | Existing concurrent edits in `PostgresBehaviorTest`. Added `CampusWorkflowTest.menuEditsRespectVersionVisibilityAndNotificationRules` for staff versus student and admin, draft visibility, publication, stale version, and a published special-menu edit. | Existing concurrent checks confirm stale updates cannot overwrite committed dishes. HTTP returned 403 for unauthorized edits and 409 for stale version. The draft edit posted no event, and each successful publication or published edit sent one notice per student. | SQL and HTTP passed |
| MENU-02 / MN-02c, M3-DB-01, M3-DB-02 | `PostgresBehaviorTest.rollbackLeavesDraftAndNoEvent` and the extended `scripts/postgres-check.py`. Insert the same date and meal twice. Publish a draft and insert a targeted `MENU` event inside one subtransaction. | PostgreSQL rejects the duplicate and invalid event. The draft remains unpublished at version 0 and the rejected event is absent. | Passed on CI for service rollback and locally for new SQL cases |
| ALERT-01 / NT-02a–NT-02c | `DomainChecks`, `MenuSliceTest`, `PostgresBehaviorTest.twoWorkersFanoutAcrossPagesAndReplay`, and `retryAfterMissingRecipientAndPoisonLimit`. Replay a committed event, overlap two workers, and make a recipient unavailable. | Stable event identity, one receipt per event and recipient, delayed retry and recovery, and terminal state after five failed attempts for the persistently failing event. | Passed in `main` CI and corresponding local domain/SQL checks |
| ALERT-01 / NT-03a, NT-03b, WN01–WN03 | `DomainChecks` and `PostgresBehaviorTest.dueAndOverdueOnceWithSettlement`. Use the instant before local midnight, midnight, the last nanosecond of the due day, and the next midnight. Exercise settlement. | Empty, DUE, DUE, OVERDUE respectively. The saved bill has at most one of each reminder and settlement clears future reminders. | Passed locally for fixed-clock paths and in CI for persistence |
| FR-008, QA-05 / FB-01a, FB-01c | `DomainChecks` and `PortalAccessTest.publicTrackingAndStudentInboxAreMinimal`. Exercise text validation and track a known anonymous case. | Invalid text is rejected. Public tracking returns minimal progress fields and no message text or recipient. | Passed in local JDK checks and `main` CI for covered vectors |
| FR-008 / FB-01b, WF01-WF04, M3-DB-03 | New `CampusWorkflowTest.anonymousFeedbackCanBeResolvedWithoutDisclosingItsBodyInTracking` and extended SQL check. With a submitted feedback case, try a missing source state, a disallowed transition, a student on the staff route, a stale retry, and a valid resolution. SQL replays a stale transition against the resolved complaint. | HTTP returned 400, 400, 403, and 409 for the invalid operations and allowed the valid resolution. Tracking withheld the feedback body. SQL verified that the stale transition preserved resolution and the original timestamp. | SQL and HTTP passed |
| QA-COMP-01 / FB-02a | `PostgresBehaviorTest.boundaryAndOverlappingEscalationJobs` and standalone SQL. Check just before and exactly at the threshold, then recheck with feedback and closed/resolved cases present. | Eligible complaint escalates once. The overlap and exclusions preserve state. | Passed in `main` CI and locally in separate PostgreSQL scenarios |
| RATING-01 / FB-03a | `DomainChecks`, `PortalAccessTest.fractionalRatingIsRejectedAtTheHttpBoundary`, and PostgreSQL checks. Test scores -1, 0, 1, 3, 5, 6 by domain rule, SQL boundaries 0, 1, 5, 6, and draft score 3 or published HTTP score 5.9. | Accept 1–5 on published menus. Reject invalid, draft, and fractional ratings. | Passed in `main` CI and applicable local checks |
| Proposal system flows | `IntegratedMessTest` covers the PostgreSQL-backed login, meal windows, terminal, billing, inbox, and inventory paths. | Two independent terminals produce one accepted exit and one duplicate rejection. The bill has one meal line, reissuance sends one notice, simulated settlement clears reminders, and inventory charges an entry once. | Four tests passed in `main` CI |

Menu deletion, feedback tied to an identified student or menu, and the pre-cutoff reminder have no applicable acceptance workflow in the integrated baseline. Staff is the documented menu-management role. The added HTTP suite also expects 404 for a valid unknown tracking UUID and 400 for a malformed UUID. Full attendance case-by-case traceability, the real browser walkthrough, and the 500-user mixed workflow remain open for this pass.

## Concurrency and failure injection

Local PostgreSQL verification used private fixtures and independent backend transactions. Five held-lock scenarios passed on the reconstructed `main` source: competing menu edits, oldest-outbox skip and reclaim, duplicate delivery, resolution before escalation, and escalation before resolution. A lock timeout (`55P03`) marks the deliberate wait and progress was checked after release. Opposing lock order and deadlock detection (`40P01`) were exercised by `PostgresBehaviorTest` in the green CI run.

Two deliberately injected failures were independently executed locally. A missing recipient caused a foreign-key violation, left no inbox receipt, and delivered exactly once after adding the recipient and advancing to the retry time. An invalid targeted broadcast caused a check violation after the menu update and rolled back that update and its version increment. CI also exercised gateway outage with recovery and a persistent notification failure reaching the retry limit. The new MockMvc cases drive one worker turn at a time for deterministic assertions. Background-worker scheduling and overlap evidence comes from the existing worker and PostgreSQL suites.

## Findings and corrective actions

| ID | Severity | Finding and action |
| --- | --- | --- |
| M3-CAPA-01 | Medium · submission evidence | The archived XML describes the 378-test run. The published `main` CI log shows 383 and 82.18%. The local candidate shows 385 and 83.01%. Match the evidence to the commit selected for submission. |
| M3-CAPA-02 | Low · verification gap | The logged-in MockMvc test covers all three `Menus.edit` paths, and the SQL checks verify version conflicts and stored state. Closed for the covered paths after both passed. |
| M3-CAPA-03 | Low · verification gap | The logged-in MockMvc workflow exercises feedback submission through resolution, including validation, role checks and conflicts. It passed with the stale-transition SQL case. Closed for the covered workflow. |

The prior attendance timestamp defect has recorded red and green commits (`435d3c8`, `acb46ff`) and refactor `4e95184`, as documented in the team's Milestone 3 evidence. No new production defect was confirmed, so the follow-up changes are limited to tests and evidence. The new SQL test initially failed because the fixture discarded a PostgreSQL `RETURNING` result in PL/pgSQL. The fixture now binds it to a row with `INTO STRICT`, and the full standalone check passed.

## Reproduce

With JDK 22 or newer, Maven, and a disposable PostgreSQL test database, apply the test changes to `main` at `d4ca7ac`. Set `MESS_TEST_DB_URL`, `MESS_DB_USER`, and `MESS_DB_PASSWORD` for that database, then run the same sequence used by CI:

```powershell
mvn -B -f digital-mess/pom.xml clean install
mvn -B -f billing-payment/pom.xml clean install
mvn -B clean verify pmd:pmd
python scripts/core-coverage.py
```

To run the two new HTTP workflows after installing both modules, use `mvn -B -Dtest=CampusWorkflowTest test`. Test, coverage, and PMD outputs are under the relevant module's `target` directory. Local standalone checks can be repeated from the repo root with a stopped, disposable PostgreSQL 17 cluster:

```powershell
$fixtureData = 'D:\path\to\disposable\pgdata'
pwsh -NoProfile -File scripts/domain-check.ps1
python scripts/postgres-check.py --pg-bin 'C:\Program Files\PostgreSQL\17\bin' --standalone-data $fixtureData
python scripts/postgres-check.py --pg-bin 'C:\Program Files\PostgreSQL\17\bin' --standalone-data $fixtureData --held-locks
```

The 60% coverage gate, automated regression, representative concurrency and two failure injections are evidenced for the integrated system. Both new Spring workflows passed on `0483c22`. Traceability is partial at the individual M2-vector level. Browser acceptance and candidate CI remain open.

## AI usage log

3 December 2026 · OpenAI Codex. Inspected remote branches and Actions logs, validated a local copy against GitHub blob IDs, reran domain and database checks, added two logged-in Spring workflows and three PostgreSQL checks, and drafted this report. The contributor should review the traceability, fixture assumptions, and CI artifacts before submission.
