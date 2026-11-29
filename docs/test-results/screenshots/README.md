# Screenshots of the Acceptance Tests AT-1, AT-2, and AT-4

**BIL 481 Software Engineering - Project Assignment 3 (Fall 2026)**
**Group:** DINC
**Section of:** Test Results Report, Logs and Outputs (to be merged into the final document)
**Version 1.0 · 29/11/2026**

## Contributors
- Nildeniz Efe

## Table of Contents
1. [Task Matrix (Contribution Table)](#task-matrix-contribution-table)
2. [1. Purpose and Scope](#1-purpose-and-scope)
3. [2. Capture Information](#2-capture-information)
4. [3. AT-1: Interact in Library](#3-at-1-interact-in-library)
5. [4. AT-2: Manage Study Timer](#4-at-2-manage-study-timer)
6. [5. AT-4: Calculate Points & Unlock Tiers](#5-at-4-calculate-points--unlock-tiers)
7. [6. Issue Found While Capturing](#6-issue-found-while-capturing)

## Task Matrix (Contribution Table)

| Section | Responsible Team Member | Contribution |
| :--- | :--- | :--- |
| All screenshots and this index | Nildeniz Efe | Captured the key screens of AT-1, AT-2, and AT-4 on `main` and described what each one shows |
| Section 6 | Nildeniz Efe | Reported the issue found while capturing |

---

## 1. Purpose and Scope

These screenshots are the visual evidence of the key steps of AT-1, AT-2, and AT-4 (Acceptance Tests and Acceptance Criteria, Section 4). The screenshots of AT-3 are in `../AT-3-Store.md`.

**They are not the official run of AT-1, AT-2, and AT-4.** The pass or fail result of each test is recorded by its owner in the Test Results Report. In particular:
- AT-1 step 15 (the 10 timing samples of NFR-1) needs the WebSocket frames in DevTools and is not covered here.
- AT-2 and AT-4 use real sessions of 20, 30, 14, and 15 minutes. Here the sessions lasted a few seconds, so they show the screens and states, not the planned durations or the earned points (+80, +150, +75).
- `at4-step05-store-tier2-prepared.png` shows a **prepared state**: the balance 225 / 225 was set with SQL to show the store view expected after the three sessions of AT-4. It was not earned in this capture.

## 2. Capture Information

| Field | Value |
| :--- | :--- |
| Date | 29/11/2026 |
| Commit | `625981a` on `main` (after PR #19) |
| Environment | Local build: server with `npm start`, client built and served by the server at `http://localhost:3000`, PostgreSQL 16 created with `npm run db:reset` |
| Browser | Google Chrome 153, window 1280 × 900 px; every user in a separate browser profile |
| Test accounts | `atest_reader_a/b/c` (AT-1), `atest_timer`, `atest_observer` (AT-2), `atest_scholar` (AT-4), as in Appendix B.1 |
| Hidden tab (AT-2 steps 4, 5, 7) | Another tab was opened in the same window and brought to the front; the StudyLoft tab then reported `visibilityState = hidden` |
| Browser console | No errors and no dialogs during the capture |

## 3. AT-1: Interact in Library

| File | Step and criteria | What the screenshot shows |
| :--- | :--- | :--- |
| `at1-step01-no-login.png` | AT-1 step 1 (AC-1.11) | without login the login page is shown; the library cannot be joined |
| `at1-step02-grid.png` | AT-1 step 2 (AC-1.1) | six tables with four seats each, all seats empty |
| `at1-step04-a-and-b-seated.png` | AT-1 steps 3-4 (AC-1.2, AC-1.3) | A at Table 1 and B at the adjacent Table 2, both AVAILABLE, seen by C |
| `at1-step05-occupied-seat.png` | AT-1 step 5 (AC-1.4) | C cannot take A's seat; A stays on it |
| `at1-step08-statuses.png` | AT-1 steps 6-8 (AC-1.2) | A IDLE (PAUSED), B STUDYING, C AVAILABLE on the screen of C |
| `at1-step10-chat-bubbles.png` | AT-1 steps 9-10 (AC-1.5) | text, emoji, and the 140-character message as bubbles and in the chat list on the screen of C |
| `at1-step11-141-characters.png` | AT-1 step 11 (AC-1.6) | the 141-character message stops at 140 characters in the input field |
| `at1-step12-script-as-text.png` | AT-1 step 12 (AC-1.10) | the script text is shown as plain text on the screen of A; no dialog opened |
| `at1-step14-c-left.png` | AT-1 step 14 (AC-1.8) | after C left the library, C's seat is empty on the screen of A |

## 4. AT-2: Manage Study Timer

| File | Step and criteria | What the screenshot shows |
| :--- | :--- | :--- |
| `at2-step01-not-seated.png` | AT-2 step 1 (AC-2.1) | the timer does not start while T is not seated |
| `at2-step02-idle.png` | AT-2 step 2 (AC-2.2) | seated, timer Idle, only Start is offered |
| `at2-step03-running.png` | AT-2 step 3 (AC-2.2) | Running, only Pause and Finish are offered |
| `at2-step04-auto-pause-observer.png` | AT-2 step 4 (AC-2.4) | T's tab hidden (visibilityState=hidden); O sees T as IDLE (PAUSED) |
| `at2-step05-resumed-observer.png` | AT-2 step 5 (AC-2.5) | T back on the tab, timer runs again without a click; O sees STUDYING |
| `at2-step06-paused.png` | AT-2 step 6 (AC-2.2) | manual pause, only Resume and Finish are offered |
| `at2-step07-manual-pause-stays.png` | AT-2 step 7 (AC-2.6) | after hiding and showing the tab, the manually paused timer stays Paused |
| `at2-step09-result.png` | AT-2 step 9 (AC-2.8) | result of a short session (under 15 min, 0 points); the full 20-minute run gives 16 min and +80 |
| `at2-step09-seat-released.png` | AT-2 step 9 (AC-2.8) | after Finish, T's seat is empty on the screen of O |

Stored row of the short session (Appendix B.3 query): study_sessions row for atest_timer: 5 s, paused_count 1, points 0. The pause count is 1: the automatic pause of step 4 is counted and the manual pause of step 6 is not (AC-2.7).

## 5. AT-4: Calculate Points & Unlock Tiers

| File | Step and criteria | What the screenshot shows |
| :--- | :--- | :--- |
| `at4-step02-under-15-minutes.png` | AT-4 step 2 (AC-4.2) | a session under 15 active minutes gives +0 points; the balance stays 0 |
| `at4-step05-store-tier2-prepared.png` | AT-4 step 5 (AC-3.2, AC-4.4), PREPARED STATE | balance set to 225/225 with SQL (not earned in this run): Tier 2, Sneakers Buy, Wooden desk Not enough points, Winter coat Tier 3 required |

## 6. Issue Found While Capturing

| ID | Severity (QA Plan) | Where | Description | Proposed solution | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| SCR-I1 | Minor | Client, study timer (`StudyTimerPanel.tsx`) | After Start without a seat, the message "Please take a seat in the library first." stays visible after the user takes a seat (`at2-step02-idle.png`). It disappears only at the next timer action. AC-2.1 and AC-2.2 still pass. | Clear the error when the user's seat in `room:state` changes from empty to a seat. | Reported to the owner of the timer (Z-1) |
