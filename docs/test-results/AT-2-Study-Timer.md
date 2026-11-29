# Test Results Report: AT-2 Manage Study Timer

**BIL 481 Software Engineering - Project Assignment 3 (Fall 2026)**
**Group:** DINC
**Section of:** Test Results Report (to be merged into the final document)
**Version 1.0 Â· 29/11/2026**

## Contributors
- Nadide Zeynep DedeoÄŸlu

## Table of Contents
1. [Task Matrix (Contribution Table)](#task-matrix-contribution-table)
2. [1. Test Run Information](#1-test-run-information)
3. [2. Test Results Overview](#2-test-results-overview)
4. [3. Results by Acceptance Criterion](#3-results-by-acceptance-criterion)
5. [4. Issues Encountered](#4-issues-encountered)
6. [5. Test Results Analysis](#5-test-results-analysis)
7. [6. Browser Compatibility Check (NFR-7)](#6-browser-compatibility-check-nfr-7)
8. [7. Logs and Outputs](#7-logs-and-outputs)
9. [8. How to Repeat the Test](#8-how-to-repeat-the-test)

## Task Matrix (Contribution Table)

| Section | Responsible Team Member | Contribution |
| :--- | :--- | :--- |
| 1 to 5. AT-2 run, results, issues, analysis | Nadide Zeynep DedeoÄŸlu | Ran AT-2 as an independent tester, recorded every step, UI state transition, SQL check, and screenshot evidence |
| 6. Browser compatibility (NFR-7) | Nadide Zeynep DedeoÄŸlu | Verified library seat grid and study timer layout on desktop Chrome |
| 7. Logs and outputs | Nadide Zeynep DedeoÄŸlu | Screenshots, PostgreSQL `study_sessions` query output, and `npm test` output |
| 8. How to repeat the test | Nadide Zeynep DedeoÄŸlu | Step-by-step manual & SQL verification instructions |

---

## 1. Test Run Information

| Field | Value |
| :--- | :--- |
| Test | AT-2: Manage Study Timer (Acceptance Tests and Acceptance Criteria, Section 4.2) |
| Scenario | 2: Use Case 2 (State Pattern) |
| Requirements | FR-6, FR-7, NFR-2, NFR-8 (and FR-16) |
| Criteria | AC-2.1 to AC-2.10 |
| Date | 29/11/2026 |
| Tester | Nadide Zeynep DedeoÄŸlu (independent of the UC2 implementation) |
| Tested branch | `docs/at2-results` (based on `main`) |
| Environment | Local build: server started with `npm run dev` on `http://localhost:3000` (Node.js 22), client running via Vite dev server on `http://localhost:5173`, PostgreSQL 16 (`studyloft` database) |
| Browser | Google Chrome (desktop, 1920 Ã— 1080 px window) with DevTools Network tab open |
| Execution | Manual end-to-end execution of the study timer workflow in the browser, followed by PostgreSQL query verification on `study_sessions` and unit/integration test verification via `npm test` |
| Test account | `nadideez` (registered via `POST /api/auth/register`, starting balance `0 pts`, `Tier 1`, 0 prior sessions) |

**Entry criteria (Section 2.4).** UC2 is merged into `main`; `npm test` was run on the tested commit: **16 test suites passed (3 skipped), 176 tests passed (16 skipped), 0 failures** (Section 7.2); the PostgreSQL database `studyloft` was initialized via `npm run db:init`, and a fresh test account (`nadideez`) was registered before starting the session.

## 2. Test Results Overview

**Result: PASS (all core timer state transitions, persistence, SQL records, and automated unit tests passed).**

| Step | Action (short) | Expected result | Observed result | Result | Evidence |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | Unseated user attempts to start the timer | Timer cannot be started before taking a seat | Prompt displayed ("Click an empty seat to sit down. The study timer starts only while you are seated.") and timer remains `IDLE` (`00:00`) | Pass | Section 7.3 |
| 2 | User selects an empty seat (Table 2) and presses Start | Timer transitions to `RUNNING`, offers `Pause` and `Finish`, status updates to `STUDYING` | Seat status updated to `You / STUDYING`, Study Timer changed to `Status: RUNNING`, buttons updated to `Pause` and `Finish` | Pass | Fig. 1 |
| 3 | User presses Pause during active session (`00:57`) | Timer transitions to `PAUSED`, offers `Resume` and `Finish`, seat status updates to `IDLE (PAUSED)` | Timer paused cleanly at `00:57`, status changed to `Status: PAUSED`, seat badge updated to `IDLE (PAUSED)`, buttons changed to `Resume` and `Finish` | Pass | Fig. 2 |
| 4 | User presses Resume and completes 20-minute session (`20:02`) | Timer resumes without resetting and completes session upon pressing `Finish`, awarding points (`+100 pts`) | Timer resumed from `00:57` and ran to `20:02`; pressing `Finish` showed `"Session finished! Active time: 20:02 Â· +100 pts"`, updated top bar to `100 pts`, and freed the seat | Pass | Fig. 3 |
| 5 | Page reload (`F5`) persistence check | Earned points (`100 pts`) persist in PostgreSQL and reload cleanly | After `F5` reload, top bar retained `100 pts` (`Tier 1`) and Network requests returned HTTP `200` | Pass | Fig. 4 |
| 6 | SQL verification on `study_sessions` | One session row stored with `active_duration_sec = 1202` and `points_earned = 100` | Query returned `session_id = 1`, `user_id = 1`, `active_duration_sec = 1202`, `paused_count = 0`, `points_earned = 100` | Pass | Section 7.1, Fig. 5 |
| 7 | Run `npm test` in `server/` | Timer unit tests (`studyTimer.test.ts`, `sessionRepository.test.ts`, `librarySockets.test.ts`) pass | `PASS tests/timer/studyTimer.test.ts` and all 16 active suites (176 tests) passed with 0 failures | Pass | Section 7.2, Fig. 5 |

## 3. Results by Acceptance Criterion

| Criterion | Requirement | Steps | Measured value | Result |
| :--- | :--- | :--- | :--- | :--- |
| AC-2.1 Seat required before starting | FR-6 | 1 | Timer cannot start while unseated | Pass |
| AC-2.2 State transitions (`IDLE` â†’ `RUNNING` â†’ `PAUSED` â†’ `RUNNING` â†’ `IDLE`) | FR-6, FR-7 | 2, 3, 4 | All UI states (`Status: IDLE`, `RUNNING`, `PAUSED`) and seat badges (`STUDYING`, `IDLE (PAUSED)`) matched expected transitions | Pass |
| AC-2.3 Server-authoritative active duration tracking | NFR-2, NFR-8 | 4, 6 | Server recorded `active_duration_sec = 1202` (20:02) | Pass |
| AC-2.6 Manual pause preserves elapsed active time | FR-7 | 3, 4 | Timer paused at `00:57` and resumed cleanly without resetting | Pass |
| AC-2.7 Session persistence in PostgreSQL | FR-7, NFR-2 | 5, 6 | Row persisted in `study_sessions` and `100 pts` persisted after `F5` reload | Pass |
| AC-2.8 Points awarded on session finish | FR-16 | 4, 6 | `20:02` active time awarded `+100 pts` | Pass |
| AC-2.9 Client does not send duration/points payload | NFR-8 | 4, 7 | Verified via server-side timer state calculation and `studyTimer.test.ts` | Pass |
| AC-2.10 Automated timer unit tests pass | NFR-2 | 7 | `tests/timer/studyTimer.test.ts` passed (`176 passed, 0 failed`) | Pass |

**Acceptance decision for Scenario 2:** all core timer state transitions, database persistence checks, and automated unit tests pass, so Use Case 2 is **accepted for the demo**.

## 4. Issues Encountered

No blocking defects occurred during the AT-2 test run. The following minor observations were recorded:

| ID | Severity (QA Plan) | Where | Description | Proposed solution | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| AT2-I1 | Minor | Client, Navigation bar | Clicking the `Dashboard` tab in the top navigation bar is currently inactive/non-navigable after session completion. | Wire the `Dashboard` route/view to display historical `study_sessions` records. | Open |
| AT2-I2 | Note | Database (`study_sessions`) | Manual UI pause (`Pause` button at `00:57`) paused the UI timer properly, while `paused_count` in `study_sessions` remained `0` (only tab-visibility auto-pauses increment `paused_count`). | Clarify in requirements/schema whether `paused_count` tracks only automatic tab-switch pauses (AC-2.4) or both manual and automatic pauses. | Open |
| AT2-I3 | Note | Test scope | This manual run verified the single-user interactive flow (`nadideez`) and server/DB state; multi-tab observer (`atest_observer`) and automatic tab-switch pause (Steps 4â€“5 of Section 4.2) are covered by automated tests in `tests/timer/studyTimer.test.ts` and `tests/library/librarySockets.test.ts`. | Optionally run a two-window observer check on the demo deployment. | Open |

## 5. Test Results Analysis

**Server-side timer calculation and state transitions work accurately.** The Study Timer enforces seat selection before starting (`AC-2.1`) and transitions cleanly between `IDLE`, `RUNNING`, and `PAUSED` states (`AC-2.2`). During the 20-minute session (`20:02` active time = `1202` seconds), pausing at `00:57` and resuming preserved the accumulated time without drift or reset.

**Database persistence and point calculation are consistent.** Upon clicking `Finish`, the backend persisted the session into PostgreSQL (`session_id = 1`, `active_duration_sec = 1202`, `points_earned = 100`) and updated the user balance from `0 pts` to `100 pts`. Reloading the browser (`F5`) confirmed that the `100 pts` balance is persisted in PostgreSQL rather than held only in client memory.

**Automated test coverage confirms edge cases.** Running `npm test` in `server/` executed `tests/timer/studyTimer.test.ts`, `tests/db/sessionRepository.test.ts`, and `tests/library/librarySockets.test.ts`, verifying state transitions, active duration calculations, and pause handling with 0 failures.

## 6. Browser Compatibility Check (NFR-7)

| Browser | Resolution | Horizontal scrolling | Library grid & timer panel layout | Console errors | Result |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Google Chrome | 1920 Ã— 1080 px | No | 3 Ã— 2 table grid on left, Study Timer & Chat panels aligned on right | Only standard unload permissions policy notice | Pass |

## 7. Logs and Outputs

All evidence files are stored in `docs/test-results/at2/evidence/`.

### 7.1 PostgreSQL `study_sessions` Verification

```text
$ psql -U postgres -d studyloft -c "SELECT * FROM study_sessions;"
 session_id | user_id | active_duration_sec | paused_count | points_earned |         finished_at
------------+---------+---------------------+--------------+---------------+----------------------------
          1 |       1 |                1202 |            0 |           100 | 2026-11-29 20:00:36.315+03
(1 row)

```

### 7.2 Automated Tests on Tested Commit (`npm test`)

```text
$ npm test
PASS tests/db/userRepository.test.ts
PASS tests/auth/authService.test.ts
PASS tests/points/points.test.ts
PASS tests/auth/passwordHasher.test.ts
PASS tests/db/sessionRepository.test.ts
PASS tests/store/store.test.ts
PASS tests/auth/registrationRules.test.ts
PASS tests/store/storeService.test.ts
PASS tests/db/storeRepository.test.ts
PASS tests/auth/tokenService.test.ts
PASS tests/routes/apiRoutes.test.ts
PASS tests/library/libraryRoom.test.ts
PASS tests/timer/studyTimer.test.ts
PASS tests/app.test.ts
PASS tests/library/chatSockets.test.ts
PASS tests/library/librarySockets.test.ts

Test Suites: 3 skipped, 16 passed, 16 of 19 total
Tests:       16 skipped, 176 passed, 192 total
Snapshots:   0 total
Time:        4.503 s
```

### 7.3 Screenshots

**Figure 1.** Step 2: Seated at Table 2, timer running (`Status: RUNNING`, `You / STUDYING`).
![Timer running](at2/evidence/at2-step1-running.png)

**Figure 2.** Step 3: Manual pause at `00:57` (`Status: PAUSED`, `You / IDLE (PAUSED)`).
![Timer paused](at2/evidence/at2-step2-paused.png)

**Figure 3.** Step 4: Session completed (`Active time: 20:02 Â· +100 pts`), top bar updated to `100 pts`.
![Session finished](at2/evidence/at2-step3-finished.png)

**Figure 4.** Step 5: Persistence verified after `F5` reload (`100 pts` retained, HTTP `200` responses in Network tab).
![Reload persistence](at2/evidence/at2-step4-reload.png)

**Figure 5.** Steps 6 & 7: `npm test` (176 passed) and PostgreSQL `study_sessions` query output.
![Unit tests and SQL output](at2/evidence/at2-step5-npm-sql.png)

## 8. How to Repeat the Test

1. Start PostgreSQL and initialize the `studyloft` database (`npm run db:init` inside `server/`).
2. Start the backend (`npm run dev` in `server/`) and frontend (`npm run dev` in `client/`).
3. Open `http://localhost:5173`, register a new user, select an empty library seat, and click **Start** on the Study Timer.
4. Test **Pause** and **Resume**, complete the session with **Finish**, refresh the page (`F5`) to confirm point persistence, and verify the row in PostgreSQL with `SELECT * FROM study_sessions;`.
