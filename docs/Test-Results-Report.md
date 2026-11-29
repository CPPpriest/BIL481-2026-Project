# Test Results Report

**BIL 481 Software Engineering - Project Assignment 3 (Fall 2026)**  
**Group:** DİNÇ  
**Version 0.1 (draft) · 29/11/2026**

## Contributors
- Çınar Aktaş (QA lead, report integration, analysis)
- Delfin Kütükcü
- Işıkalp Karakaş
- Nadide Zeynep Dedeoğlu
- Nildeniz Efe

## Table of Contents
1. [Task Matrix (Contribution Table)](#task-matrix-contribution-table)
2. [Change Record](#change-record)
3. [1. Introduction](#1-introduction)
4. [2. Test Environment](#2-test-environment)
5. [3. Summary of Results](#3-summary-of-results)
6. [4. Detailed Results](#4-detailed-results)
7. [5. Timing Results](#5-timing-results)
8. [6. Issues Found](#6-issues-found)
9. [7. Analysis](#7-analysis)
10. [8. Logs and Outputs](#8-logs-and-outputs)

## Task Matrix (Contribution Table)

| Document Section | Responsible Team Member(s) | Contribution |
| :--- | :--- | :--- |
| 1. Introduction, 2. Test Environment | Çınar Aktaş | Purpose, scope, test environment and tested commit |
| 3. Summary of Results | Çınar Aktaş | Pass/Fail summary of the four acceptance tests |
| 4.1 AT-1 Interact in Library | Delfin Kütükcü | Step results, evidence, issues of AT-1 |
| 4.2 AT-2 Manage Study Timer | Nadide Zeynep Dedeoğlu | Step results, evidence, issues of AT-2 |
| 4.3 AT-3 Buy Items in Virtual Store | Nildeniz Efe | Step results, evidence (screenshots, browser check), issues of AT-3; screenshots of AT-1, AT-2, AT-4 key steps |
| 4.4 AT-4 Calculate Points & Unlock Tiers | Işıkalp Karakaş | Step results, evidence, issues of AT-4 |
| 5. Timing Results | Delfin Kütükcü, Nadide Zeynep Dedeoğlu, Işıkalp Karakaş | Timing samples (AT-1) and lap times (AT-2, AT-4) |
| 6. Issues Found | Çınar Aktaş | Collected issues with cause and proposed solution |
| 7. Analysis | Çınar Aktaş | Overall analysis as QA lead |
| 8. Logs and Outputs | Çınar Aktaş | `npm test` output, server log, SQL outputs |

## Change Record

| Version | Date | Updated Section | Description of Changes | Updated By |
| :--- | :--- | :--- | :--- | :--- |
| 0.1 | 29/11/2026 | Initial Document | Report structure with the steps of AT-1 to AT-4 from the Acceptance Tests and Criteria document | Çınar Aktaş |
| 0.2 | 29/11/2026 | 3 (AT-4 row), 4.4, 5 (AT-4 rows), 6 (I-AT4-1), 8 (AT-4 files) | Results of the AT-4 run on commit `6a634ad`, with evidence, active times, the issue found, and the AT-4 logs | Işıkalp Karakaş |
| 0.3 | 29/11/2026 | 3 (AT-3 row), 4.3, 6 (AT3-I2, AT3-I3, SCR-I1), 8 (AT-3 and screenshot files) | Results of the AT-3 run on commit `a229f05`, with evidence and the issues found | Nildeniz Efe |

---

## 1. Introduction

This report gives the results of the four acceptance tests AT-1 to AT-4 defined in [Acceptance-Tests-and-Criteria.md](Acceptance-Tests-and-Criteria.md). The tests were run on the demo build (`main` branch). For each test, every step is recorded as Pass or Fail with its evidence. A step that does not work is reported as Fail, with its cause and a plan to fix it; failed steps are not hidden.

## 2. Test Environment

| Item | Value |
| :--- | :--- |
| Tested commit (hash of `main`) | TODO |
| Date and time of the test run | TODO |
| Server | Node.js TODO, started with `npm start` (see [Deployment Plan](Deployment-Plan.md)) |
| Database | PostgreSQL TODO, created with `npm run db:init` and `npm run db:seed` (8 store items) |
| Browser | Google Chrome TODO, desktop screen of at least 1280 px |
| Unit and integration tests | `npm test` on the tested commit (output in Section 8) |

## 3. Summary of Results

| Test | Scenario | Tester | Steps passed | Result | Issues |
| :--- | :--- | :--- | :--- | :--- | :--- |
| AT-1 | Interact in Library | Delfin Kütükcü | TODO / 15 | TODO (Pass / Fail) | TODO |
| AT-2 | Manage Study Timer | Nadide Zeynep Dedeoğlu | TODO / 12 | TODO (Pass / Fail) | TODO |
| AT-3 | Buy Items in Virtual Store | Nildeniz Efe | 10 / 10 | Pass | AT3-I2, AT3-I3 (minor, not failures) |
| AT-4 | Calculate Points & Unlock Tiers | Işıkalp Karakaş | 6 / 7 | Fail (only step 2: missing note) | I-AT4-1 |

A test is Pass only if all of its steps pass.

## 4. Detailed Results

How to fill: write what you saw in *Observed result*, then `Pass` or `Fail`, and name the evidence file (for example `evidence/at3-step3.png`). If a step fails, add a row to Section 6 and write its ID in *Issue*. The full steps, test data, and SQL checks are in the Acceptance Tests document (Section 4 and Appendix B).


### 4.1 AT-1: Interact in Library

**Tester:** Delfin Kütükcü · **Code owner:** Delfin Kütükcü · **Date:** TODO · **Result:** TODO

| Step | Expected result (short) | Observed result | Pass / Fail | Evidence | Issue |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | The library cannot be joined (for example, the login page is shown) | | | | |
| 2 | Each client shows six tables with four seats each | | | | |
| 3 | A's avatar appears on that seat with the status AVAILABLE on all three clients, and the seat is occupied | | | | |
| 4 | B's avatar appears there with AVAILABLE on all clients; A and B see each other at adjacent tables | | | | |
| 5 | C cannot take it: the seat cannot be selected, or C is told that it is not available | | | | |
| 6 | C's avatar appears with AVAILABLE on all clients | | | | |
| 7 | A's status changes to STUDYING on B and C | | | | |
| 8 | A's status changes to IDLE (PAUSED) on B and C | | | | |
| 9 | Both appear as chat bubbles above A's avatar on B and C | | | | |
| 10 | It appears above B's avatar on A and C | | | | |
| 11 | The message is not sent: the input stops at 140 characters, or an error is shown | | | | |
| 12 | A and B see the text exactly as typed; no dialog opens and no script runs | | | | |
| 13 | No voice or video controls exist, and the browser never asks for microphone or camera access | | | | |
| 14 | C's seat becomes empty and C's avatar disappears on A and B | | | | |
| 15 | Every sample is 200 ms or less | | | | |

### 4.2 AT-2: Manage Study Timer

**Tester:** Nadide Zeynep Dedeoğlu · **Code owner:** Nadide Zeynep Dedeoğlu · **Date:** TODO · **Result:** TODO

| Step | Expected result (short) | Observed result | Pass / Fail | Evidence | Issue |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | The timer cannot be started (Start is not available, or T is asked to take a seat first) | | | | |
| 2 | The timer is Idle and offers only Start | | | | |
| 3 | The timer is Running and offers only Pause and Finish | | | | |
| 4 | Within 1 s, O sees T as IDLE (PAUSED) | | | | |
| 5 | Without any click, T's timer is Running again, and O sees STUDYING | | | | |
| 6 | The timer is Paused and offers only Resume and Finish | | | | |
| 7 | The timer is still Paused; it does not continue on its own | | | | |
| 8 | The timer is Running; O sees STUDYING | | | | |
| 9 | A result dialog shows an active time of 16 min and +80 points | | | | |
| 10 | No frame contains a duration or a point value | | | | |
| 11 | One row: `active_duration_sec` equals the active time from the laps ± 2 s (planned 960 s), `paused_count` = 1, `points_earned` = 80 | | | | |
| 12 | The timer unit tests (state transitions, active duration, pause count) run and pass | | | | |

### 4.3 AT-3: Buy Items in Virtual Store

**Tester:** Nildeniz Efe · **Code owner:** Işıkalp Karakaş (store server and client, by the commits; the Project Plan assigns the store to Çınar Aktaş, task C-3) · **Date:** 29/11/2026 · **Result:** Pass, 10 of 10 steps passed

**How the test was run.** System test (acceptance level, validation) on a local build of commit `a229f05` of `main`, repeated on `e791e67` with the same result: the server was started with `npm start`, the built client was served by the server at `http://localhost:3000`, and the PostgreSQL 16 database was created with `npm run db:reset` (8 store items). The store steps were done in Google Chrome 153 (1280 px window) through the login page, the direct requests with `curl` as in Appendix B.5, and the checks with the SQL queries of Appendix B.3. The steps were run in order with the script `docs/test-results/at3/run-at3.js`, which anyone can run again on the demo deployment. Full report with every output: [`test-results/AT-3-Store.md`](test-results/AT-3-Store.md).

| Step | Expected result (short) | Observed result | Pass / Fail | Evidence | Issue |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | 8 items with name, cost, and tier; 5 furniture and 3 clothing items | 8 items; Furniture shows 5, Clothing shows 3; top bar 500 pts, Tier 2; tier bar 500 / 1000 to Tier 3 | Pass | `test-results/at3/evidence/at3-step1-*.png` | |
| 2 | The cards match the "Before step 3" column | 8 of 8 cards as expected | Pass | `at3-step1-store-all.png` | |
| 3 | A success message is shown (for example "Purchased: Wooden desk") | "Purchased: Wooden desk, -300 pts"; top bar 200 pts, Tier 2; desk Owned, Armchair Not enough points; SQL 200 / 500, one inventory row | Pass | `at3-step3-after-purchase.png`, `at3-run.log` | |
| 4 | The request is rejected with an error | `409 ALREADY_OWNED`; SQL still 200 points and one row | Pass | `at3-run.log` | |
| 5 | The card shows Not enough points | Card Not enough points; direct request `409 NOT_ENOUGH_POINTS`; B unchanged (100 / 500, no items) | Pass | `at3-step5-buyer-b.png`, `at3-run.log` | |
| 6 | The card shows Tier 3 required, although C has 950 points | Card Tier 3 required; direct request `403 TIER_LOCKED`; C unchanged (950 / 950, no items) | Pass | `at3-step6-buyer-c.png`, `at3-run.log` | |
| 7 | Exactly one request succeeds | One `200`, one `409 ALREADY_OWNED`; D 30 / 150, one Bookshelf row | Pass | `at3-run.log` | |
| 8 | Exactly one request succeeds, because together they cost 200 points | Bookshelf `200`, Floor lamp `409 NOT_ENOUGH_POINTS`; E 30 / 150, one row | Pass | `at3-run.log` | |
| 9 | Both requests are rejected with an error | `9999` gives `404 ITEM_NOT_FOUND`, `"1 OR 1=1"` gives `400 INVALID_ITEM_ID`; A unchanged; `items` has 8 rows | Pass | `at3-run.log` | |
| 10 | The request is rejected; no test account changes | `401 UNAUTHORIZED`; all test accounts and inventory rows unchanged | Pass | `at3-run.log` | |

**Notes**
- **Criteria:** AC-3.1 to AC-3.9 passed, and AC-4.5 (spending does not lower the tier) in step 3.
- **Server-side rules:** steps 4 to 10 send requests directly, without the client's disabled buttons; the server rejected each one and no rejected request changed any data. Simultaneous requests (steps 7, 8) are serialized by the row lock (`SELECT ... FOR UPDATE`) in `PgStoreRepository`.
- **Browser check (NFR-7):** Chrome at 1280, 1440, and 1920 px without horizontal scrolling; Safari, Firefox, and Edge are planned for P5 (`AT-3-Store.md`, Section 6).
- **Issues:** no step failed. Two minor issues were found (AT3-I2, AT3-I3 in Section 6).
- **Environment:** the run used a local build, not the demo deployment (`AT-3-Store.md`, issue AT3-I4).

### 4.4 AT-4: Calculate Points & Unlock Tiers

**Tester:** Işıkalp Karakaş · **Code owners:** Delfin Kütükçü (points and tiers, `points/`), Nadide Zeynep Dedeoğlu (study timer), Işıkalp Karakaş (session saving `PgSessionRepository`, store screen) · **Date:** 29/11/2026, about 16:05 to 17:30 · **Result:** Fail, 6 of 7 steps passed (step 2: a note in the result is missing; the points and the saved data are correct)

**How the test was run.** System test (acceptance level, validation) on a local build of commit `6a634ad` of `main`: the server was started with `npm run dev`, the client with `npm run dev` (Vite) in Google Chrome on macOS, and the local PostgreSQL database `studyloft` was checked with DBeaver. The steps of Section 4.4 of the Acceptance Tests document were followed in order with real sessions of 30, 14, and 15 active minutes, timed with a stopwatch; the browser tab stayed visible during every session. The account `atest_scholar` was registered through the application before step 1 and started with 0 points, 0 lifetime points, and Tier 1 (`evidence/at4-step0-start.jpg`). The server process was built from commit `6ecc22d`, which has the same `server/` code as `6a634ad` (`git diff 6ecc22d 6a634ad -- server` is empty).

| Step | Expected result (short) | Observed result | Pass / Fail | Evidence | Issue |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | The result shows an active time of 30 min and +150 points, without a tier message | "Session finished! Active time: 30:35 · +150 pts", no tier message. Top bar 150 pts, Tier 1. The seat was released after the finish | Pass | `evidence/at4-step1.jpg` | |
| 2 | The result shows an active time of 14 min and +0 points, with a note that at least 15 active minutes are needed | "Active time: 14:30 · +0 pts". Top bar 150 pts, Tier 1 (balances unchanged). **No note about the 15-minute minimum is shown** | Fail | `evidence/at4-step2.jpg` | I-AT4-1 |
| 3 | The result shows an active time of 15 min, +75 points, and "Tier 2 unlocked". Top bar: 225 points, Tier 2 | "Active time: 15:30 · +75 pts · Tier 2 unlocked!". Top bar 225 pts, Tier 2 | Pass | `evidence/at4-step3.jpg` | |
| 4 | `users`: 225 points and 225 lifetime points; `study_sessions`: (1830 ± 2, 0, 150), (870 ± 2, 0, 0), (930 ± 2, 0, 75), equal to the values shown in steps 1 to 3 | `users`: 225 / 225. Sessions 27, 28, 29 in this order: (1835, 0, 150), (870, 0, 0), (930, 0, 75). Every stored value equals the value shown in the result (30:35 = 1835 s, 14:30 = 870 s, 15:30 = 930 s). Session 1 is 5 s longer than planned (note D-1) | Pass | `evidence/at4-step4-users.jpg`, `evidence/at4-step4-sessions.jpg`, `evidence/sql-at4.txt` | |
| 5 | The tier bar shows Tier 2 and 225 / 1000 lifetime points to Tier 3 | Tier bar "Tier 2 225 / 1000 lifetime pts to Tier 3". Sneakers (200) Buy, Wooden desk (300) Not enough points, Winter coat Tier 3 required; also Floor lamp, Bookshelf, and Hoodie Buy, Armchair Not enough points, Grand piano Tier 4 required | Pass | `evidence/at4-step5.jpg` | |
| 6 | Top bar: 25 points and Tier 2. SQL: 25 points and 225 lifetime points | "Purchased: Sneakers, -200 pts. Added to your inventory." Top bar 25 pts, Tier 2; Sneakers Owned; tier bar still 225 / 1000. SQL: 25 / 225 | Pass | `evidence/at4-step6.jpg`, `evidence/at4-step6-sql.png` | |
| 7 | `tests/points/points.test.ts` passes and contains the TC-04 cases (14 min 59 s gives 0 points, 27 min 45 s gives 135 points, 30 min gives 150 points) and the tier thresholds | `npm test` in `server/` on `6a634ad`: 15 suites passed, 3 skipped (the database tests, because `TEST_DATABASE_URL` was not set); 165 tests passed, 16 skipped, 0 failed. `points.test.ts` passed; it contains the "QA Plan TC-04" cases and the tier thresholds | Pass | `evidence/at4-step7-npm-test.jpg` | |

**Notes**
- **D-1 (test execution, not a defect):** in session 1 the stopwatch plan was Finish at 35:30 (active 30 min 30 s); the application showed and stored 30:35 (1835 s), so Finish was clicked about 5 s late. The stored value equals the shown value, and the whole number of active minutes (30) and the points (+150) are the planned ones. The 30 s margin of the session plan exists for this case.
- **Criteria:** AC-4.1 (30 min gives +150, 15 min gives +75), AC-4.4 (Tier 1 at 150, Tier 2 at 225 with the unlock message once, Sneakers Buy), AC-4.5 (after spending: 25 points, lifetime points 225 and Tier 2 unchanged), AC-4.6 (three rows with duration, pause count, and points; the `finished_at` column is outside the saved screenshot), AC-4.7 (every shown value equals the stored value), AC-4.8 (0 failures), and AC-2.7 (the manual pause of session 1 left `paused_count` at 0) were met. AC-4.2 and AC-4.3 met their thresholds (14:30 gave +0 with unchanged balances and a saved row; 15:30 gave +75), but they are recorded as Fail because step 2 also checks them and failed for the missing note (rule of Section 1.4 of the Acceptance Tests document).
- **Independence:** the tester wrote the session saving and the store screen used in steps 4 to 6; the point strategy and the timer were written by other members.
- **Log:** the server log (`evidence/server-at4.log`, user 32) shows the registration, the login, one socket connection for the whole test (no reconnection), and the purchase (`POST /api/store/buy 200`). Timer events are not written to the server log; the sessions are verified with SQL.

## 5. Timing Results

Method and tables are in Appendix C of the Acceptance Tests document. Copy the results here.

**AT-1 timing samples** (limit: 200 ms for every sample, AC-1.9)

| Sample | Step | Sent by, time | Received by, time | Latency (ms) |
| :--- | :--- | :--- | :--- | ---: |
| 1 | 3 | | | |

**AT-2 and AT-4 lap times**

| Test | Session | Action | Planned time | Lap time |
| :--- | :--- | :--- | :--- | :--- |
| AT-2 | 1 | Tab hidden | 6:00 | |
| AT-4 | 1 | Finish (after Pause at 20:00 and Resume at 25:00) | 35:30 | Lap not recorded; shown and stored active time 30:35 (1835 s), see D-1 |
| AT-4 | 2 | Finish | 14:30 | Lap not recorded; shown and stored active time 14:30 (870 s) |
| AT-4 | 3 | Finish | 15:30 | Lap not recorded; shown and stored active time 15:30 (930 s) |

## 6. Issues Found

Every Fail in Section 4 gets one row. Write failures honestly; a clear cause and fix plan is better than a hidden failure.

| ID | Test / step | Severity (QA Plan labels) | What happened | Cause | Proposed solution | GitHub Issue |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| I-1 | | | | | | |
| I-AT4-1 | AT-4 / 2 | Minor | The result of a session under 15 active minutes shows "+0 pts" without the note that at least 15 active minutes are needed | The note is not implemented in `client/src/components/StudyTimerPanel.tsx`; the server result is correct (0 points, balances unchanged, session saved) | Show "At least 15 active minutes are needed to earn points." when `earnedPoints` is 0 and `activeDurationSec` is below 900, then repeat AT-4 step 2 | To be opened |
| AT3-I2 | AT-3 / 1 | Minor | Every furniture card shows the same chair icon and every clothing card the same shirt icon | One icon per item type in `StorePage.tsx` | One image or icon per item | To be opened |
| AT3-I3 | AT-3 (browser check) | Minor | The browser console shows `404 Not Found` for `/favicon.ico` | No favicon in `client/` | Add a favicon to `client/public/` and link it in `client/index.html` | To be opened |
| SCR-I1 | AT-2 / 2 | Minor | After Start without a seat, "Please take a seat in the library first." stays visible after the user takes a seat | The error of `StudyTimerPanel.tsx` is cleared only at the next timer action | Clear the error when the user's seat in `room:state` changes from empty to a seat | To be opened |

## 7. Analysis

*Written by the QA lead after all results are in. Short points are enough.*

- **Overall result:** how many of the 4 tests and how many of the 44 steps passed.
- **What works well:** for example, the Observer, State, Factory, and Strategy parts that passed their tests.
- **What does not work:** each failed step in one line, with its cause (not implemented yet, bug, test setup).
- **Risks for the demo:** which failed or untested parts can break the demo and how we will avoid them.
- **Plan:** what is fixed next and who owns it (P5 Testing and Stabilization, 06/12/2026 to 16/12/2026).

## 8. Logs and Outputs

| Item | File | Notes |
| :--- | :--- | :--- |
| `npm test` output of the tested commit | `evidence/npm-test.txt` | number of tests passed and failed |
| Server log of the test period | `evidence/server.log` | |
| SQL outputs (Appendix B.3 queries) | `evidence/sql-at3.txt`, `evidence/sql-at4.txt` | |
| Screenshots | `evidence/at<N>-step<M>.png` | one per important step |
| WebSocket frames (AT-1, AT-2) | `evidence/ws-at1.png`, `evidence/ws-at2.png` | |
| AT-4 SQL outputs | `evidence/sql-at4.txt` | steps 4 and 6, with the screenshots `at4-step4-users.jpg`, `at4-step4-sessions.jpg`, `at4-step6-sql.png` |
| AT-4 server log | `evidence/server-at4.log` | server log of the test day; the AT-4 account is user 32 |
| AT-4 screenshots | `evidence/at4-step0-start.jpg` to `evidence/at4-step7-npm-test.jpg` | one or two per step |
| AT-3 run output, SQL, and curl | `test-results/at3/evidence/at3-run.log`, `at3-results.json` | every step with its request, answer, and SQL check |
| AT-3 server log and `npm test` | `test-results/at3/evidence/server.log`, `npm-test.log` | commit `a229f05` |
| AT-3 screenshots and browser check | `test-results/at3/evidence/at3-step*.png`, `nfr7-chrome*.png` | Figures 1 to 6 of `AT-3-Store.md` |
| Screenshots of AT-1, AT-2, AT-4 key steps | `test-results/screenshots/` | index with the step and criteria of each file in `README.md` |
