# Test Results Report: AT-3 Buy Items in Virtual Store

**BIL 481 Software Engineering - Project Assignment 3 (Fall 2026)**
**Group:** DINC
**Section of:** Test Results Report (to be merged into the final document)
**Version 1.0 · 29/11/2026**

## Contributors
- Nildeniz Efe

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
| 1 to 5. AT-3 run, results, issues, analysis | Nildeniz Efe | Ran AT-3 as an independent tester (the UC3 code was written by another member), recorded every step with its evidence |
| 6. Browser compatibility (NFR-7) | Nildeniz Efe | Layout check of the store at 1280, 1440, and 1920 px; checklist for the other browsers |
| 7. Logs and outputs | Nildeniz Efe | Screenshots, curl and SQL output, server log, `npm test` output |
| 8. Repeatable test script | Nildeniz Efe | `docs/test-results/at3/run-at3.js` |
| Server entry point used by the test run | Nildeniz Efe | `server/src/app.ts`, `server/src/index.ts`, `server/tests/app.test.ts` (commits 8f6e0a3 to a229f05) |

---

## 1. Test Run Information

| Field | Value |
| :--- | :--- |
| Test | AT-3: Buy Items in Virtual Store (Acceptance Tests and Acceptance Criteria, Section 4.3) |
| Scenario | 3: Use Case 3 (Factory Pattern), Design Document Section 3.3 |
| Requirements | FR-10, FR-9, NFR-3 |
| Criteria | AC-3.1 to AC-3.9 (and AC-4.5, which step 3 also checks) |
| Date | 29/11/2026 |
| Tester | Nildeniz Efe (independent of the UC3 implementation) |
| Tested commit | `a229f05` on `main` |
| Environment | Local build: server started with `npm start` (Node.js 22), client built with `npm run build` and served by the server at `http://localhost:3000`, PostgreSQL 16 created with `npm run db:reset` (8 seed items) |
| Browser | Google Chrome 153 (desktop, 1280 × 860 px window) |
| Execution | Every step of Section 4.3 in order, automated with `docs/test-results/at3/run-at3.js`: the store steps in the browser through the login page, the direct requests with `curl` as in Appendix B.5, and the checks with the SQL queries of Appendix B.3 |
| Test accounts | `atest_buyer_a` to `atest_buyer_e`, registered through `POST /api/auth/register`; balances set with Appendix B.2 |

**Entry criteria (Section 2.4).** UC3 is merged into `main`; `npm test` was run on the tested commit with a test database (`TEST_DATABASE_URL`): **18 test suites, 179 tests, 0 failures** (Section 7.4); the database was initialized and seeded, and the test accounts existed before step 1.

## 2. Test Results Overview

**Result: PASS (10 of 10 steps passed).**

| Step | Action (short) | Expected result | Observed result | Result | Evidence |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | A opens the store and uses the filters | 8 items; 5 furniture, 3 clothing; 500 pts, Tier 2; 500 / 1000 to Tier 3 | 8 items; Furniture shows 5, Clothing shows 3; top bar "500 pts", "Tier 2"; tier bar "Tier 2 500 / 1000 lifetime pts to Tier 3" | Pass | Fig. 1 to 3 |
| 2 | A checks every card | Cards as in the "Before step 3" column | 8 of 8 cards as expected (6 × Buy, Tier 4 required, Tier 3 required) | Pass | Fig. 1 |
| 3 | A buys the Wooden desk | Success message; 200 pts, Tier 2; cards as "After step 3"; SQL 200 / 500, one inventory row | "Purchased: Wooden desk, -300 pts. Added to your inventory."; top bar "200 pts", "Tier 2"; desk shows Owned, Armchair shows Not enough points, Sneakers (200) still shows Buy; SQL 200 / 500, one Wooden desk row | Pass | Fig. 4, Section 7.1 |
| 4 | Direct request: Wooden desk as A | Rejected; still 200 points and one row | `409 {"error":"ALREADY_OWNED"}`; SQL 200 / 500, one row | Pass | Section 7.1 |
| 5 | B: desk card and direct request | Not enough points; rejected; B 100 / 500, owns nothing | Card "Not enough points"; `409 {"error":"NOT_ENOUGH_POINTS"}`; SQL 100 / 500, no items | Pass | Fig. 5, Section 7.1 |
| 6 | C: Winter coat card and direct request | Tier 3 required; rejected (403); C 950 / 950, owns nothing | Card "🔒 Tier 3 required" although C has 950 points; `403 {"error":"TIER_LOCKED"}`; SQL 950 / 950, no items | Pass | Fig. 6, Section 7.1 |
| 7 | Two Bookshelf requests at once as D | Exactly one succeeds; D 30 / 150, one row | First `200`, second `409 ALREADY_OWNED`; SQL 30 / 150, one Bookshelf row | Pass | Section 7.2 |
| 8 | Floor lamp and Bookshelf at once as E | Exactly one succeeds; 70 or 30 points; one row | Bookshelf `200`, Floor lamp `409 NOT_ENOUGH_POINTS`; SQL 30 / 150, one row | Pass | Section 7.2 |
| 9 | Item ids `9999` and `"1 OR 1=1"` as A | Both rejected; A unchanged; 8 items | `404 ITEM_NOT_FOUND` and `400 INVALID_ITEM_ID`; SQL A 200 / 500, one row; `items` has 8 rows | Pass | Section 7.1 |
| 10 | Hoodie request without login | Rejected; no account changes | `401 {"error":"UNAUTHORIZED"}`; balances of all test accounts and the 3 inventory rows unchanged | Pass | Section 7.1 |

## 3. Results by Acceptance Criterion

A criterion passes when every step that checks it passes (Section 1.4 of the Acceptance Tests document).

| Criterion | Requirement | Steps | Measured value | Result |
| :--- | :--- | :--- | :--- | :--- |
| AC-3.1 Catalogue and filters | FR-10 | 1 | 8 items with name, cost, and tier; 5 furniture, 3 clothing | Pass |
| AC-3.2 Card states (owned, tier, points) | FR-9, FR-10 | 2, 3 | 8 / 8 cards before and 8 / 8 after the purchase | Pass |
| AC-3.3 Purchase deducts the cost | FR-10, FR-9 | 3 | 500 − 300 = 200; lifetime points 500 and Tier 2 unchanged; one inventory row | Pass |
| AC-3.4 Not enough points | FR-10 | 5 | Card disabled; `409 NOT_ENOUGH_POINTS`; no change | Pass |
| AC-3.5 Locked tier | FR-9, FR-10 | 6 | Card locked with 950 points; `403 TIER_LOCKED`; no change | Pass |
| AC-3.6 Owned item | FR-10 | 3, 4 | Card Owned; `409 ALREADY_OWNED`; still one row | Pass |
| AC-3.7 Simultaneous purchases | NFR-3 | 7, 8 | 1 of 2 succeeded in both cases; lowest balance 30; no duplicate row | Pass |
| AC-3.8 Invalid input | NFR-3, FR-10 | 9 | `404` and `400`; no change; 8 items | Pass |
| AC-3.9 Login required | NFR-3 | 10 | `401`; no change | Pass |
| AC-4.5 Spending never lowers the tier | FR-9 | 3 (here) | Lifetime points stay 500 and the tier stays 2 after spending 300 points | Pass (in AT-3; AT-4 step 6 also checks it) |

**Acceptance decision for Scenario 3:** all criteria AC-3.1 to AC-3.9 pass, so Use Case 3 is **accepted for the demo**.

## 4. Issues Encountered

No step failed, so no defect was opened for AT-3. The run found the following issues; they are not acceptance failures and are recorded for the bug tracker of the QA Plan.

| ID | Severity (QA Plan) | Where | Description | Proposed solution | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| AT3-I1 | Blocker (before the run) | Server | The repository had no server entry point, so the application could not be started and AT-3 could not be run. The REST router and the socket handlers existed but were not mounted. | Add `server/src/app.ts` (wires the REST API, Socket.io, the health check, and the client build on one HTTP server) and `server/src/index.ts` (reads `.env`, checks the database, starts the server), with `build`, `start`, and `dev` scripts. | Fixed in commits 8f6e0a3 to a229f05, before the run |
| AT3-I2 | Minor | Client, store cards | Every furniture card shows the same chair icon 🪑 (also the lamp and the piano), and every clothing card the same shirt icon 👕. The wireframe of Design Document 2.4 shows an image of each item. | Add one image or icon per item (for example an `image` column in `items`, or a map from item name to icon in the client). | Open |
| AT3-I3 | Minor | Client | The browser console shows one `404 Not Found` for `/favicon.ico`. It has no effect on the store. | Add a favicon to `client/public/` and link it in `client/index.html`. | Open |
| AT3-I4 | Note | Test environment | The run used a local build (Section 1). The demo deployment of the Deployment Plan was not ready at the time of the run. | Repeat AT-3 on the demo deployment with the script of Section 8 and add the run here (commit, address, date). | Open |

## 5. Test Results Analysis

**The server enforces every purchase rule itself.** Steps 4, 5, 6, 9, and 10 send requests directly with `curl`, without the disabled Buy buttons of the client. The server still rejected each of them with the expected code (409, 409, 403, 404 or 400, 401). The SQL checks show that a rejected request never changed a balance or an inventory row. The client is therefore only a convenience: the rules of `StoreService.canPurchase()` (owned, tier, points) run on the server for every request (Design Document 3.3, NFR-3).

**The client and the server apply the rules in the same order.** For every card, the state in the browser (step 2 and 3) matched the error code the server returned for the same item (steps 4 to 6). Because the client's `cardState()` and the server's `canPurchase()` check owned, tier, and points in the same order, the user never sees "Buy" for an item that the server would reject. Step 3 also covers the boundary case "cost equal to the points": after the purchase A has 200 points and the 200-point Sneakers card still shows Buy.

**Simultaneous purchases are serialized by the database.** In step 7 the two identical requests arrived at the same time; one succeeded and the other was answered `ALREADY_OWNED`. In step 8 the Bookshelf (120) succeeded and the Floor lamp (80) was answered `NOT_ENOUGH_POINTS`, because 150 points do not cover both. In both cases the second request saw the result of the first, which shows that `buyItem()` locks the user row inside its transaction (`SELECT ... FOR UPDATE` in `PgStoreRepository`) before it checks the rules. The integration test `storeRepository.db.test.ts` (QA Plan TC-05) checks the same with PostgreSQL and passed (Section 7.4). The order of the two requests in step 8 depends on timing; the criterion allows either result (70 or 30 points), and the run gave 30.

**Spending and tiers are separate.** In step 3 the points fell from 500 to 200 while the lifetime points stayed 500 and the tier stayed 2 (AC-4.5). The tier bar of the store is calculated from the lifetime points, so it still showed 500 / 1000 after the purchase.

**Response times.** The server log (Section 7.3) shows every purchase request answered within 11 ms on the local build. AT-3 has no time criterion; the times are recorded for comparison with the demo deployment.

**Limits of this run.** The run was made on a local build in Chrome (issue AT3-I4). It does not replace the run on the demo deployment, and it covers NFR-7 only for Chrome (Section 6). Neither limit changes the result of AC-3.1 to AC-3.9, which depend on the server and the database, not on where they run.

## 6. Browser Compatibility Check (NFR-7)

NFR-7 requires the latest Chrome, Firefox, Edge, and Safari on desktop screens of 1280 px or more. AT-3 itself runs in Chrome (Section 2.2 of the Acceptance Tests document); the other browsers belong to P5 (Section 6 of that document). The store screen was checked in Chrome at three widths:

| Browser | Width | Horizontal scrolling | All 8 cards inside the window | Layout | Console errors | Result |
| :--- | ---: | :--- | :--- | :--- | :--- | :--- |
| Chrome 153 | 1280 px | No | Yes | 2 rows of 4 cards; top bar on one line | `favicon.ico` 404 only (AT3-I3) | Pass |
| Chrome 153 | 1440 px | No | Yes | 2 rows of 4 cards | none | Pass |
| Chrome 153 | 1920 px | No | Yes | 2 rows of 4 cards | none | Pass |
| Safari, Firefox, Edge | ≥ 1280 px | Not yet run | | | | Planned for P5 |

Checklist for each further browser (same steps, any `atest_` account): the login page is shown; login works; the top bar shows points and tier; the store shows 8 cards with the right states; the Furniture and Clothing filters work; a purchase shows the success message and updates the top bar; there is no horizontal scrolling at 1280 px.

## 7. Logs and Outputs

All files are in `docs/test-results/at3/evidence/`.

| File | Content |
| :--- | :--- |
| `at3-run.log` | Full output of the run: every action, every `curl` command and answer, every SQL query and result (login tokens shortened) |
| `at3-results.json` | Pass or fail of every step, with the expected and the observed result |
| `server.log` | Server log of the test period (one line per REST request: method, path, status, time) |
| `npm-test.log` | `npm test` output on the tested commit |
| `at3-step*.png` | Screenshots of steps 1, 3, 5, and 6 (Figures 1 to 6) |
| `nfr7-chrome*.png`, `nfr7-chrome.log` | Screenshots and measurements of Section 6 |

### 7.1 Direct requests and SQL checks (excerpt of `at3-run.log`)

```text
== Step 3: A buys the Wooden desk  (after the click in the browser)
$ psql: B.3 A after purchase
   username    | points | lifetime_points
---------------+--------+-----------------
 atest_buyer_a |    200 |             500

== Step 4: direct purchase request for the Wooden desk as A
$ curl ... -X POST http://localhost:3000/api/store/buy ... --data '{"itemId": 3}'
{"error":"ALREADY_OWNED"} HTTP 409

== Step 5: B
$ curl ... --data '{"itemId": 3}'
{"error":"NOT_ENOUGH_POINTS"} HTTP 409

== Step 6: C
$ curl ... --data '{"itemId": 8}'
{"error":"TIER_LOCKED"} HTTP 403

== Step 9: invalid item ids as A
$ curl ... --data '{"itemId": 9999}'
{"error":"ITEM_NOT_FOUND"} HTTP 404
$ curl ... --data '{"itemId": "1 OR 1=1"}'
{"error":"INVALID_ITEM_ID"} HTTP 400

== Step 10: without login (no Authorization header)
$ curl ... --data '{"itemId": 6}'
{"error":"UNAUTHORIZED"} HTTP 401
```

### 7.2 Simultaneous requests (steps 7 and 8)

```text
== Step 7: two simultaneous purchase requests for the Bookshelf as D
$ curl ... --data '{"itemId": 2}' & curl ... --data '{"itemId": 2}' & wait
{"newBalance":30,"inventory":[{"id":2,"name":"Bookshelf","cost":120,"tier":1,...}]} HTTP 200
{"error":"ALREADY_OWNED"} HTTP 409
   username    | points | lifetime_points | items
 atest_buyer_d |     30 |             150 |     1

== Step 8: Floor lamp and Bookshelf at the same time as E
$ curl ... --data '{"itemId": 1}' & curl ... --data '{"itemId": 2}' & wait
{"newBalance":30,"inventory":[{"id":2,"name":"Bookshelf",...}]} HTTP 200
{"error":"NOT_ENOUGH_POINTS"} HTTP 409
   username    | points | lifetime_points | items
 atest_buyer_e |     30 |             150 |     1
```

### 7.3 Server log of the purchase requests (excerpt of `server.log`)

```text
[db] connected, store has 8 items
[server] StudyLoft listening on http://localhost:3000
[api] POST /api/store/buy 200 11ms     step 3, A buys the Wooden desk
[api] POST /api/store/buy 409 7ms      step 4
[api] POST /api/store/buy 409 6ms      step 5
[api] POST /api/store/buy 403 11ms     step 6
[api] POST /api/store/buy 200 3ms      step 7, first request
[api] POST /api/store/buy 409 5ms      step 7, second request
[api] POST /api/store/buy 200 4ms      step 8, Bookshelf
[api] POST /api/store/buy 409 4ms      step 8, Floor lamp
[api] POST /api/store/buy 404 4ms      step 9, 9999
[api] POST /api/store/buy 400 1ms      step 9, "1 OR 1=1"
[api] POST /api/store/buy 401 0ms      step 10
```

### 7.4 Automated tests on the tested commit (`npm-test.log`)

```text
$ TEST_DATABASE_URL=postgres://...@localhost:5432/studyloft_test npm test
PASS tests/db/storeRepository.db.test.ts
PASS tests/routes/apiRoutes.test.ts
PASS tests/store/storeService.test.ts
PASS tests/store/store.test.ts
PASS tests/app.test.ts
... (18 suites)
Test Suites: 18 passed, 18 total
Tests:       179 passed, 179 total
```

### 7.5 Screenshots

**Figure 1.** Step 1 and 2: store of `atest_buyer_a` (500 points, Tier 2) before the purchase.
![Store before the purchase](at3/evidence/at3-step1-store-all.png)

**Figure 2.** Step 1: Furniture filter (5 items).
![Furniture filter](at3/evidence/at3-step1-filter-furniture.png)

**Figure 3.** Step 1: Clothing filter (3 items).
![Clothing filter](at3/evidence/at3-step1-filter-clothing.png)

**Figure 4.** Step 3: after buying the Wooden desk: success message, 200 points, the desk is Owned and the Armchair shows Not enough points.
![After the purchase](at3/evidence/at3-step3-after-purchase.png)

**Figure 5.** Step 5: store of `atest_buyer_b` (100 points, Tier 2); the Wooden desk shows Not enough points.
![Buyer B](at3/evidence/at3-step5-buyer-b.png)

**Figure 6.** Step 6: store of `atest_buyer_c` (950 points, Tier 2); the Winter coat shows Tier 3 required.
![Buyer C](at3/evidence/at3-step6-buyer-c.png)

## 8. How to Repeat the Test

The script repeats Section 4.3 exactly and writes a new `evidence/` folder. It needs a running server with a seeded database, `psql`, Node.js, and Google Chrome.

```bash
cd docs/test-results/at3
npm install
DATABASE_URL=postgres://<user>:<password>@<host>:5432/<database> \
BASE_URL=http://<demo address> \
npm run at3
```

The script deletes and recreates the accounts `atest_buyer_a` to `atest_buyer_e`; other accounts are not touched. After the run, the test accounts can be removed with `DELETE FROM users WHERE username LIKE 'atest\_%';` (Appendix B.3).
