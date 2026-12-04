# CivicCareID PH — Testing

Group 19 · last updated 2026-12-05 · **98 automated tests** (76 at v0.1.0 + 22 for QR codes and the expiry job on
`feature/qr-verification`)

This file lists every test and check the project uses: what each one is, how many there are, what it proves, and
where to find it. It also covers how the tests run automatically in CI and what is still planned. In this project,
testing is the backbone of the automation: CI uses these tests to decide whether a change is safe, and in the next
phase it will use them to decide whether a change may deploy.

---

## 1. At a glance

### By level (how much of the system one test exercises)

| Level | Count | Automated? | Where |
|---|---:|---|---|
| Unit tests (pure Java, no Spring, no database) | 32 | Yes, every push | `backend/src/test/java/ph/civiccare/{domain,application,config}/` |
| Unit tests with mocks (Mockito) | 12 | Yes, every push | `domain/registration/RegistrationServiceTest.java` |
| Integration tests: application startup and schema | 1 | Pull requests, `develop`, `main`, tags | `CivicCareApplicationTests.java` |
| Integration tests: API flows (HTTP → security → service → real Postgres) | 53 | Pull requests, `develop`, `main`, tags | `backend/src/test/java/ph/civiccare/web/*IntegrationTest.java` |
| **Total JUnit tests** | **98** | | |
| Code coverage (JaCoCo) | report | Every run of phase 4 | Run summary page + `coverage-report` artifact |
| Static analysis: ESLint + `npm audit` | report-only | Every run of phase 2 | `frontend/eslint.config.js` |
| Build check: frontend compiles and bundles, backend jar builds | 1 job | Every run of phase 3 | `.github/workflows/ci.yml` (`build` job) |
| Smoke check: Render health check on each deploy | 1 | Yes, every deploy | `render.yaml` (`healthCheckPath`) |
| Smoke test script: read-only | 6 checks | Yes: by hand from Actions or locally; after each deploy in the CI/CD phase | `scripts/smoke-test.mjs`, `.github/workflows/smoke.yml` (Section 5.3) |
| Smoke test script: full role walkthrough (synthetic data) | +15 checks | Same, needs the `SMOKE_*` secrets | same |
| User acceptance / role walkthrough | — | No, manual, **still to do** | Section 5.4 |

### By purpose (what a test protects)

Each of the 98 tests appears once here, under its main purpose. The codes are used in the catalogue in Section 4.

| | Purpose | Code | Unit | Integration | Total |
|---|---|---|---:|---:|---:|
| **Functional** | Business rules and workflows | `F-RULE` | 22 | 18 | **40** |
| | Validation and error handling (bad input gets a clean 4xx) | `F-VAL` | 5 | 7 | **12** |
| | Data integrity (duplicates, idempotency, tamper detection) | `F-DATA` | 8 | 6 | **14** |
| **Non-functional** | Security: authentication, roles, forgery of QR codes | `NF-SEC` | 4 | 15 | **19** |
| | Privacy: minimal disclosure of personal data | `NF-PRIV` | 3 | 3 | **6** |
| | Reliability and abuse protection (rate limits) | `NF-REL` | 2 | 1 | **3** |
| | Deployability and operability (starts, schema valid, site reachable) | `NF-OPS` | 0 | 4 | **4** |
| | **Total** | | **44** | **54** | **98** |

That is 66 functional and 32 non-functional tests. Performance (load) testing is planned but not built yet
(Section 7); static analysis runs report-only in phase 2.

### Regression

All 98 tests together are the **regression suite**. GitHub Actions runs the whole suite on every pull request, on `develop`, on `main`
and on every pull request, so a change that breaks something that used to work shows up as a red ✗ on that
commit. Section 6 covers this, including tests written to pin specific bugs that were fixed.

---

## 2. How the tests are built

| Tool | What it is used for |
|---|---|
| **JUnit 5** | Test runner for every backend test (`./gradlew test`) |
| **AssertJ** | Readable assertions (`assertThat(...)`) |
| **Mockito** | Fake dependencies in `RegistrationServiceTest`, so the service is checked on its own |
| **Spring Boot Test + MockMvc** | Sends real HTTP requests through the full Spring stack (filters, security, JSON, error handler) without opening a port |
| **Testcontainers** | Starts a real **PostgreSQL 17** in Docker for the integration tests. Liquibase runs all 10 migrations and Hibernate validates every entity against them, exactly as on Render |
| **Real JWTs** | Tests sign up or log in through the API and send the returned token, so the real security rules apply |

### Test settings
- **`backend/src/test/resources/application-test.properties`**:
  - test-only secrets (never the real ones)
  - demo data **off**, so tests create their own data
  - the ledger background processor **off**; the ledger test drains the outbox by hand, so the result doesn't depend on timing
  - rate limiting **off**, so a busy test run isn't throttled; the limiter has its own unit tests
- **`TestcontainersConfiguration.java`**: declares the Postgres container (`postgres:17-alpine`) and connects the app to it automatically (`@ServiceConnection`).
- **`TestCivicCareApplication.java`**: not a test. It runs the app locally against a throwaway Postgres container (`./gradlew bootTestRun`).

### Techniques used
- **Test isolation without resetting the database:** every test creates its own accounts (random emails) and random government ID numbers, so tests never depend on one another or on the order they run in.
- **Boundary values:**
  - a senior on their 60th birthday vs the day before
  - purchase amounts of zero, negative, and above the ₱1,000,000 cap
  - the 60-hit rate-limit window
- **Equivalence classes:** valid / expired / revoked / unknown IDs; SC vs PWD; each of the four roles.
- **Negative tests:** about half the tests check that something is *refused*: the wrong role, bad input, a duplicate, a reused key.
- **Independent test oracle:** the HMAC test's expected value was computed separately in Python, not by the code being tested.
- **State-transition testing:** the registration life cycle (SUBMITTED → APPROVED → REVOKED; SUBMITTED → REJECTED), including the transitions that must be refused.

---

## 3. The test pyramid

```
                 ▲   Manual: role walkthrough on a phone (to do)
                ▲▲▲  Smoke: smoke-test script (6 / 21 checks), Render health check, contextLoads, frontend build
             ▲▲▲▲▲▲▲ Integration: 54 tests, real HTTP + security + Postgres (Testcontainers)
        ▲▲▲▲▲▲▲▲▲▲▲▲ Unit: 44 tests, milliseconds each, no database
```

The base is wide on purpose. The unit tests are fast and pin down exact rules (ages, status changes, ID number
formats). The integration tests prove the pieces work together on a real database, which matters here because
several rules live in the database itself: unique indexes, check constraints and the idempotency constraint.

---

## 4. Catalogue: every automated test

Paths are under `backend/src/test/java/ph/civiccare/`.

### 4.1 Unit tests (44)

#### `domain/registration/RegistrationTest.java` (11): the registration life cycle
Checks the status rules on the `Registration` entity directly.

| Test | Checks that… | Code |
|---|---|---|
| `newRegistrationIsSubmitted` | a new application starts as SUBMITTED | F-RULE |
| `approveMakesItActiveAndRecordsReviewer` | approval activates it and records who approved it | F-RULE |
| `rejectStoresReason` | a rejection keeps the reason | F-RULE |
| `rejectRequiresReason` | a rejection without a reason is refused | F-VAL |
| `revokeAfterApproval` | an approved ID can be revoked | F-RULE |
| `cannotApproveTwice` | an approved application can't be approved again | F-RULE |
| `cannotApproveRejected` | a rejected application can't be approved | F-RULE |
| `cannotRevokeBeforeApproval` | only an approved ID can be revoked | F-RULE |
| `idCardOnlyForActiveRegistration` | an ID card exists only for an active registration | F-RULE |
| `approvedIdCanExpire` | an approved ID can become EXPIRED and is no longer active | F-RULE |
| `onlyAnActiveIdCanExpire` | a pending or revoked registration cannot expire | F-RULE |

#### `domain/registration/ValueObjectsTest.java` (7): small value types
| Test | Checks that… | Code |
|---|---|---|
| `seniorOnSixtiethBirthday` | someone is a senior on their 60th birthday (boundary) | F-RULE |
| `notSeniorTheDayBefore` | …and not the day before (boundary) | F-RULE |
| `notSeniorIfBornInTheFuture` | a future birth date is refused | F-VAL |
| `govIdNumberIgnoresSpacesDashesAndCase` | `ab-123` and `AB 123` count as the same ID number (needed for duplicate detection) | F-DATA |
| `govIdNumberRejectsSymbols` | ID numbers with symbols are refused | F-VAL |
| `govIdNumberHidesValueInToString` | an ID number never appears in logs | NF-PRIV |
| `idHmacRequires64HexChars` | a malformed fingerprint is refused | F-VAL |

#### `application/HmacServiceTest.java` (4): privacy-preserving duplicate detection
The system stores an HMAC fingerprint of each government ID number, never the number itself.

| Test | Checks that… | Code |
|---|---|---|
| `sameIdWrittenDifferentlyGivesSameFingerprint` | the same ID typed differently gives the same fingerprint | F-DATA |
| `differentIdsGiveDifferentFingerprints` | different IDs never collide | F-DATA |
| `fingerprintDependsOnSecretKey` | without the secret key, a fingerprint can't be recreated | NF-PRIV |
| `matchesIndependentHmacSha256Value` | the result matches a value computed separately in Python | F-DATA |

#### `application/QrTokenServiceTest.java` (8): the signed code in each ID card's QR
| Test | Checks that… | Code |
|---|---|---|
| `codeReadsBackToTheSameCardAndValidity` | a code reads back to the same card and validity date | F-RULE |
| `codeLastsExactlyAsLongAsTheCard` | the code expires at the end of the card's last valid day, Philippine time (boundary) | F-RULE |
| `sameCardAlwaysGetsTheSameCode` | the code never changes, so a printed card keeps working | F-DATA |
| `codeHoldsNoPersonalDataOrCardNumber` | the code contains no name, birth date, address, card number or ID fingerprint | NF-PRIV |
| `alteredCodeIsRejected` | a code edited to name another card, or with a changed signature, is refused | NF-SEC |
| `codeSignedWithAnotherKeyIsRejected` | a code signed with any other key is refused (forgery) | NF-SEC |
| `tokenForAnotherPurposeIsRejectedEvenWithTheRightKey` | a token without the ID-card audience is refused | NF-SEC |
| `unsignedAndMalformedCodesAreRejected` | unsigned (`alg: none`), garbage, empty and oversized input is refused | NF-SEC |

#### `config/ratelimit/SlidingWindowLimiterTest.java` (2): abuse protection
| Test | Checks that… | Code |
|---|---|---|
| `blocksAfterTheLimitAndAllowsAgainWhenTheWindowPasses` | requests over the limit are blocked, then allowed once the window passes | NF-REL |
| `keysAreIndependent` | one user hitting the limit doesn't block another | NF-REL |

#### `domain/registration/RegistrationServiceTest.java` (12): service with mocked dependencies
Checks that the service makes the right calls to its dependencies (repositories, ledger outbox, audit log).
The rules themselves are covered by `RegistrationTest`.

| Test | Checks that… | Code |
|---|---|---|
| `pwdRequiresClassification` | a PWD application needs a disability classification | F-VAL |
| `pwdHasNoMinimumAge` | PWD applicants can be any age | F-RULE |
| `existingCitizenCanAddSecondTypeWithSameId` | a senior can also apply for a PWD ID | F-RULE |
| `secondOpenRegistrationOfSameTypeIsDuplicate` | only one open application per type per person | F-DATA |
| `returningCitizenCannotSwitchToAnotherIdNumber` | a returning citizen can't swap to a different ID number | F-DATA |
| `submitSavesCitizenAndRegistrationAndAudits` | submitting saves both records and writes the audit log | F-RULE |
| `submitRejectsDuplicateIdNumber` | an ID number already registered is refused | F-DATA |
| `submitRejectsApplicantUnder60` | Senior ID applicants under 60 are refused, and nothing is saved | F-RULE |
| `approveIssuesCardAndQueuesLedgerWrite` | approval issues a card and queues a ledger entry | F-RULE |
| `rejectDoesNotTouchLedger` | a rejection writes nothing to the ledger | F-RULE |
| `revokeQueuesLedgerWrite` | a revocation queues a ledger entry | F-RULE |
| `expireDueExpiresQueuesLedgerWriteAndAudits` | the expiry job expires due IDs, queues a ledger entry and audits it as the system | F-RULE |

### 4.2 Integration tests (54)

All of these start the real application against a real Postgres (Testcontainers) and call the API over HTTP
with real JWTs.

#### `CivicCareApplicationTests.java` (1): startup smoke test
| Test | Checks that… | Code |
|---|---|---|
| `contextLoads` | the app starts, all 10 Liquibase migrations apply, and Hibernate's schema validation passes for every entity | NF-OPS |

#### `web/RegistrationFlowIntegrationTest.java` (13): citizen registration and LGU review
| Test | Checks that… | Code |
|---|---|---|
| `fullRegistrationLifecycle` | end to end: sign up → submit → duplicate from another account refused → LGU sees it → approve (card issued, ledger PENDING) → approve again refused → revoke; the ledger payload holds no personal data; 3 audit entries | F-RULE |
| `rejectRequiresReason` | rejecting without a reason is a 400 | F-VAL |
| `applicantUnder60IsRejected` | a Senior ID applicant under 60 gets "Not eligible" | F-RULE |
| `youngPwdCanRegisterAndSeniorCanAlsoAddPwd` | PWD has no age minimum; one person can hold both an SC and a PWD ID; a second open PWD application is a 409 | F-RULE |
| `pwdWithoutClassificationIsRejected` | a PWD application without a classification is a 400 | F-VAL |
| `seniorCitizenCannotSeeReviewQueue` | citizens can't see the LGU queue (403) | NF-SEC |
| `seniorCitizenCannotApprove` | citizens can't approve (403) | NF-SEC |
| `requestsWithoutTokenAreUnauthorized` | no token → 401 | NF-SEC |
| `wrongPasswordIsUnauthorized` | a wrong password → 401 | NF-SEC |
| `healthIsPublic` | the health endpoint works without login (Render and monitors need it) | NF-OPS |
| `frontendFilesAreNotBehindLogin` | the website's files load without a token | NF-OPS |
| `headRequestsToFrontendAreNotBehindLogin` | the same for HEAD requests (used by uptime monitors) | NF-OPS |
| `otherPathsStillNeedLogin` | everything else still needs a token | NF-SEC |

#### `web/DiscountFlowIntegrationTest.java` (13): establishment ID checks and discounts
| Test | Checks that… | Code |
|---|---|---|
| `verifyThenLogDiscountThenSeeHistory` | check an ID (any case, stray spaces) → only minimal details come back → log a discount (flat 20%) → it shows in the history and summary | F-RULE |
| `pwdCheckHidesDisabilityAndAge` | a PWD check never reveals the disability or the age | NF-PRIV |
| `unknownIdIsNotFoundAndGetsNoDiscount` | an unknown card is NOT_FOUND and can't get a discount | F-RULE |
| `revokedIdIsNotActiveAndGetsNoDiscount` | a revoked card is NOT_ACTIVE and can't get a discount | F-RULE |
| `invalidAmountsAreRejected` | zero, negative and over-the-cap amounts are a 400 | F-VAL |
| `onlyEstablishmentsCanUseTheseEndpoints` | other roles get a 403 | NF-SEC |
| `historyIsPerEstablishment` | a shop never sees another shop's discounts | NF-SEC |
| `citizenSeesDiscountsOnTheirOwnIdWithShopName` | citizens see the discounts given on their own ID, and no one else's | F-RULE |
| `retryWithSameKeyLogsTheDiscountOnce` | sending the same `Idempotency-Key` twice returns the same discount and records it once | F-DATA |
| `sameKeyForADifferentDiscountIsRefused` | reusing a key for a different discount is a 409 | F-DATA |
| `keysAreScopedPerEstablishmentAndANewKeyLogsAgain` | two shops can use the same key; a new key logs a new discount | F-DATA |
| `missingOrMalformedKeyIsRejected` | no key, or a malformed one, is a 400 and records nothing | F-VAL |
| `replayStillAnswersAfterTheIdIsRevoked` | a retry of a discount given before a revocation still gets its answer | F-DATA |

#### `web/TaxClaimFlowIntegrationTest.java` (4): tax relief claims
| Test | Checks that… | Code |
|---|---|---|
| `shopFilesClaimAndAdminApproves` | a shop files its unclaimed discounts, the government admin approves, and a second filing with nothing left is refused | F-RULE |
| `rejectedClaimReleasesDiscountsForANewClaim` | after a rejection, those discounts can be filed again | F-RULE |
| `rolesAreEnforced` | only shops file and only government admins review | NF-SEC |
| `adminOverviewReturnsTotalsOnly` | the government overview shows totals, not personal records | NF-PRIV |

#### `web/AccessRequestIntegrationTest.java` (4): staff and shop accounts
| Test | Checks that… | Code |
|---|---|---|
| `approvedShopCanLogInOnlyAfterApproval` | no login until a government admin approves; a stranger checking the email learns nothing; deciding twice is refused | NF-SEC |
| `rejectedRequestExplainsWhy` | the person sees the rejection reason | F-RULE |
| `cannotRequestGovernmentOrCitizenAccessOrReuseAnEmail` | no one can request admin access this way, or reuse an email | NF-SEC |
| `onlyGovernmentSeesTheQueue` | only government admins see the requests | NF-SEC |

#### `web/LedgerIntegrationTest.java` (3): the hash-chained ledger (Option A)
| Test | Checks that… | Code |
|---|---|---|
| `approvalAndRevocationAreWrittenToTheLedger` | approvals and revocations reach the ledger, and the chain checks out | F-RULE |
| `onlyGovernmentCanSeeTheLedger` | other roles get a 403 | NF-SEC |
| `editingAnOldEntryBreaksTheChain` | changing an old ledger row directly in the database is detected by the integrity check | F-DATA |

#### `web/PasswordResetIntegrationTest.java` (4): forgot password
| Test | Checks that… | Code |
|---|---|---|
| `resetLinkChangesThePasswordOnceOnly` | the link changes the password and works only once | F-RULE |
| `unknownEmailLooksTheSameAndSendsNothing` | an unknown email gets the same reply, so it can't be used to discover accounts | NF-SEC |
| `secondRequestWithinAMinuteSendsNoSecondEmail` | repeated requests don't flood someone's inbox | NF-REL |
| `badTokensAndWeakPasswordsAreRejected` | bad links and weak passwords are refused, and failed tries don't use up the real link | F-VAL |

#### `web/QrCodeFlowIntegrationTest.java` (8): QR codes, scanning and discounts on the scanned ID
| Test | Checks that… | Code |
|---|---|---|
| `citizenGetsOneQrCodePerUsableCardAndOnlyTheirOwn` | a citizen gets a code for each approved card only (none for a pending one); others see none; shops get 403, no token 401 | NF-SEC |
| `scanShowsOnlyTheMinimumAndTheDiscountIsTiedToTheCard` | a scan shows only the minimal result; a discount sent with the scanned code is recorded on that card and the citizen sees it | F-RULE |
| `pwdScanHidesDisabilityAndAge` | scanning a PWD card never reveals the disability or the age | NF-PRIV |
| `revokedCardsCodeStopsWorkingAtOnce` | a code issued before a revocation checks as NOT_ACTIVE and gets no discount | F-RULE |
| `codeExpiresWithTheCard` | once the card's validity date has passed, its code checks as EXPIRED and gets no discount | F-RULE |
| `alteredOrForeignCodesAreNotGenuine` | altered and foreign codes check as NOT_GENUINE and get no discount | NF-SEC |
| `retryOfAScannedDiscountIsLoggedOnce` | a retried scanned discount (same `Idempotency-Key`) is recorded once | F-DATA |
| `exactlyOneOfQrCodeOrCardNumberIsAccepted` | sending both or neither is a 400; typing the card number still works | F-VAL |

#### `web/ExpiryIntegrationTest.java` (3): the daily expiry job
| Test | Checks that… | Code |
|---|---|---|
| `idPastItsValidityDateIsExpiredAndWrittenToTheLedger` | an ID past its date becomes EXPIRED, checks as EXPIRED, loses its QR code, is audited, reaches the ledger (chain intact), and can be renewed | F-RULE |
| `idsStillWithinTheirValidityAreLeftAlone` | an ID whose last valid day is today, and a new one, stay APPROVED (boundary) | F-RULE |
| `revokedIdsAreNotTouched` | a revoked ID past its date stays REVOKED | F-RULE |

#### `web/ApiPolishIntegrationTest.java` (1): clean errors
| Test | Checks that… | Code |
|---|---|---|
| `unknownSortFieldIsABadRequestNotAServerError` | a bad `sort` parameter is a 400, not a 500 | F-VAL |

---

## 5. Checks outside the JUnit suite

### 5.1 Frontend build check (automated)
- **Where:** `.github/workflows/ci.yml`, job `frontend`: `npm ci` then `npm run build`.
- **What it proves:** every frontend file compiles and bundles, and all imports resolve. A broken JSX file turns the run red.
- **Limit:** it doesn't test behaviour. **The frontend has no unit or UI tests yet** (Section 7).

### 5.2 Deployment health check (automated)
- **Where:** `render.yaml`, `healthCheckPath: /actuator/health/liveness`.
- **What it does:** on every deploy, Render waits for this endpoint to answer before sending traffic to the new version. A version that can't start (bad configuration, failed migration) is never switched in, and the previous one keeps serving.
- **Related test:** `healthIsPublic` keeps the endpoint reachable without a login.

### 5.3 Smoke test script (automated): `scripts/smoke-test.mjs`
A single Node file with no npm packages. It checks a **deployed** copy of the system from the outside, the way a
user would reach it. It has two modes:

**Read-only (default, creates nothing): 6 checks**

| # | Check |
|---|---|
| 1 | Server is up: the health check is UP (waits up to 3 min for a sleeping Render instance to wake) |
| 2 | Website loads: React root element present, security header `X-Content-Type-Options: nosniff` |
| 3 | Every JS/CSS file the page references loads |
| 4 | The API refuses no token and a fake token (401 with `WWW-Authenticate: Bearer`) |
| 5 | Sensitive actuator endpoints (`/env`, `/beans`, `/configprops`) are not public |
| 6 | The database answers: a wrong login is a clean 401 ProblemDetail, not a 500 |

**Full (`--full`): 6 + 15 checks, every role with synthetic data**

| # | Role | Check |
|---|---|---|
| 7 | Citizen | Signs up (fresh `smoke-<run>@civiccare.test` account) and logs in |
| 8 | Citizen | Applies for a Senior Citizen ID (synthetic name, `SMOKE-…` ID number) |
| 9 | LGU staff | Log in and open the application |
| 10 | LGU staff | Approve it; an ID card number is issued |
| 11 | Citizen | Sees the approved ID |
| 12 | Establishment | Checks the ID: `VALID`, and **no fields beyond** outcome / type / age confirmed / valid until (privacy) |
| 13 | Establishment | Logs a 20% discount |
| 14 | Establishment | Retries with the same `Idempotency-Key`: same discount, marked replayed, not logged twice |
| 15 | Citizen | Sees the discount on their own ID |
| 16 | Ledger | The approval reaches the hash-chained ledger (`CONFIRMED`) |
| 17 | Gov admin | Logs in; the ledger integrity check says `intact` |
| 18 | Establishment | Files its unclaimed discounts as a tax claim (skip with `--no-claims`) |
| 19 | Gov admin | Approves the claim (skipped with `--no-claims`) |
| 20 | Gov admin | The overview (totals only) loads |
| 21 | LGU staff | Clean up: revoke the test ID; the shop then sees it as `NOT_ACTIVE` |

The run stops at the first failure, because later steps depend on earlier ones. Exit code 0 = passed, 1 = failed,
2 = a missing secret. In GitHub Actions the results also appear as a table on the run's summary page.

**How it runs**

| Where | How |
|---|---|
| Your machine | `node scripts/smoke-test.mjs https://civiccareid-ph.onrender.com` (read-only), or add `--full` with the `SMOKE_*` variables set |
| GitHub Actions, by hand | Actions tab → **Smoke test** → Run workflow → pick the URL and mode (`.github/workflows/smoke.yml`) |
| GitHub Actions, after each deploy (CI/CD phase) | The deploy job calls the same workflow (`workflow_call`) right after Render deploys |

**Full mode needs three staff accounts** as environment variables, or GitHub secrets of the same names. They are never passed as arguments or committed:

| Variables | Role |
|---|---|
| `SMOKE_LGU_EMAIL`, `SMOKE_LGU_PASSWORD` | LGU_STAFF |
| `SMOKE_SHOP_EMAIL`, `SMOKE_SHOP_PASSWORD` | ESTABLISHMENT, **used only for smoke tests** (filing a claim files all of that shop's unclaimed discounts) |
| `SMOKE_ADMIN_EMAIL`, `SMOKE_ADMIN_PASSWORD` | GOV_ADMIN |

**What a full run leaves on the server**, all marked as smoke data:
- one citizen account
- one *revoked* registration
- one discount
- one approved claim
- two ledger entries; the ledger is append-only by design, so these can't be removed

**Limits:**
- Logins are rate limited (10 per minute per address) and a full run uses 5, so leave about a minute between runs.
- It checks the API, not the screens.

**Verified 2026-12-04** against a local copy of the app (same single-jar build as Render, demo data, a throwaway
Postgres):
- read-only: 6/6 passed
- full: 21/21 passed
- a missing secret stops with exit code 2
- running it too often is refused by the rate limiter, as designed

Writing it caught two wrong assumptions, both in the script and not in the app:
- the 401 for a missing token has no body (normal Spring Security behaviour)
- claims start as `SUBMITTED`, not `PENDING`

**Earlier manual check (2026-12-04, read-only, live site):**
- the same public checks all passed, and the live site was running the latest commit
- finding: Swagger (`/swagger-ui.html`, `/v3/api-docs`) is public. That's fine for a demo, but the team should decide it on purpose; it's listed as an open issue in the development logs

### 5.4 Role walkthrough / acceptance test (manual, to do)
Every role completes its main task on the live site, on a phone:
- a citizen registers
- LGU staff approve
- a shop checks the ID and logs a discount
- the shop files a claim
- a government admin approves the claim and checks the ledger

The smoke script's full mode now covers the API side of this walkthrough automatically. What remains is the
human part: whether the screens, buttons and messages work on a real phone.

---

## 6. Regression testing and CI

### How it runs
| Trigger | What runs | Where to see it |
|---|---|---|
| Push to `feature/**`, `bugfix/**`, `hotfix/**` | Phases 1–4 with the 44 unit tests only (fast feedback) | GitHub → **Actions** tab → the run |
| Pull request into `develop` or `main` | Phases 1–4 with all 98 tests; test table + coverage on the run page | PR page, "Checks" section |
| Push to `develop` (after a merge) | Phases 1–5: all 98 tests, then deploy to staging and the full smoke test | Actions tab → the run's summary |
| Push to `main`, tag `v*` | Phases 1–4 with all 98 tests (release build) | Actions tab |
| Locally | `cd backend && ./gradlew test` (needs Docker running) | `backend/build/reports/tests/test/index.html` (per-test HTML report) |

As counted on 2026-12-04, CI had run 31 times: 26 green and 5 red, and the latest commit was green. Each red run is the regression suite flagging a broken push, which a later push then fixed.

### Tests that pin a specific fixed problem
These were added after a real problem was found, so it can't come back unnoticed.

| Problem found | Fix | Test that guards it |
|---|---|---|
| Uptime monitors send HEAD requests, and the site refused them (it only let GET through without login) | dd2a68e (2026-11-25) | `headRequestsToFrontendAreNotBehindLogin`, added in 2ac9480 |
| A double tap or network retry could log the same discount twice, and it then counted toward a tax claim | 2026-12-04, migration 010 | the 5 `Idempotency-Key` tests in `DiscountFlowIntegrationTest` |

Other tests guard known risks rather than bugs that actually happened. For example, `unknownSortFieldIsABadRequestNotAServerError` keeps a bad `sort` parameter from turning into a 500.

### Deploy gate
Phase 5 calls Render's deploy hook only after every test passed, then waits for the new commit and runs the smoke
test. This takes effect once Render follows `develop` with auto-deploy off and `RENDER_DEPLOY_HOOK` is set
(`DEVELOPMENT.md`, "CI/CD"). Until then Render still deploys every push to `main` by itself.
Branch protection is not enforced (paid feature for private repositories), so "no merge while red" is a team
agreement; the deploy gate does not depend on it.

---

## 7. Planned testing (not built yet)

| Planned | Type | CI phase | Notes |
|---|---|---|---|
| Run the smoke script automatically after each deploy | Smoke (automated) | 5 Deploy | **Built** in `ci.yml`; needs the `SMOKE_*` and `RENDER_DEPLOY_HOOK` secrets |
| Spotless / Checkstyle | Static analysis | 2 Code quality | Java formatting; ESLint is built (report-only) |
| OWASP dependency check | Security (dependencies) | 2 Code quality | `npm audit` is built (report-only); Java libraries not checked yet |
| Make ESLint / `npm audit` blocking | Static analysis | 2 Code quality | Once the existing warnings are fixed |
| Frontend tests (Vitest + React Testing Library) | Unit / component | 4 Test | The frontend has no tests today |
| Concurrent-edit test (two staff edit one registration) | Data integrity | 4 Test | Optimistic locking is built (`@Version`) but has no test of its own |
| Rate-limit filter over HTTP (a 429 after the limit) | Reliability | 4 Test | The limiter logic is unit-tested; the filter is switched off in tests |
| k6 load test on ID verification | Performance | Separate run | From the plan; keep before/after numbers |
| Browser end-to-end tests (e.g. Playwright) | End-to-end | Optional | Would automate most of the role walkthrough |
| Hardhat tests + Slither | Smart-contract | Contract jobs | Not planned: D9 chose Option A; only if the contract is ever built |

---

## 8. Running the tests

```bash
# Backend: all 98 tests (Docker must be running for Testcontainers)
cd backend
./gradlew test                       # Windows: gradlew.bat test
# Report: backend/build/reports/tests/test/index.html

# One class or one test
./gradlew test --tests "ph.civiccare.web.DiscountFlowIntegrationTest"
./gradlew test --tests "*DiscountFlowIntegrationTest.retryWithSameKeyLogsTheDiscountOnce"

# Frontend build check (same as CI)
cd frontend
npm ci && npm run build
```

### Adding a test
- **Pure rule** (an age, a status change, a format): add a unit test next to the class in `domain/`.
- **Anything that crosses HTTP, security or the database:** add it to the matching `web/*IntegrationTest.java`, or create a new one with the same four annotations (`@SpringBootTest`, `@AutoConfigureMockMvc`, `@Import(TestcontainersConfiguration.class)`, `@ActiveProfiles("test")`).
- **Fixing a bug:** write the test that reproduces it first, see it fail, then fix the code. Add it to the table in Section 6.
- **Keep this file current:** update the counts in Section 1 and the catalogue in Section 4.
