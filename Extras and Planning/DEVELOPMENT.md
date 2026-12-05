# Running CivicCareID PH locally

Needs **Java 21** and **Docker Desktop** (running). Gradle is not needed: use the `gradlew` wrapper.

## Start

```bash
docker compose up -d                                   # Postgres on localhost:5432
cd backend
./gradlew bootRun --args='--spring.profiles.active=dev'   # API on http://localhost:8080
```

On Windows PowerShell use `.\gradlew.bat bootRun --args='--spring.profiles.active=dev'`.

- Swagger UI: http://localhost:8080/swagger-ui.html (log in, then click **Authorize** and paste the token)
- Health: http://localhost:8080/actuator/health

The `dev` profile seeds **synthetic** demo accounts (password `Demo1234!`):

| Email | Role |
|---|---|
| `lgu@civiccare.test` | LGU_STAFF (2 sample registrations waiting in the queue) |
| `establishment@civiccare.test` | ESTABLISHMENT |
| `admin@civiccare.test` | GOV_ADMIN |
| `approved-senior@civiccare.test` | CITIZEN with an approved SC ID |
| `approved-pwd@civiccare.test` | CITIZEN with an approved PWD ID |
| `pending-senior@civiccare.test` | CITIZEN with an SC application waiting for LGU review |
| `pending-pwd@civiccare.test` | CITIZEN with a PWD application waiting for LGU review |

Reset the local database: `docker compose down -v` then start again.

## Run the frontend (second terminal)

```bash
cd frontend
npm install
npm run dev        # http://localhost:5173 (calls to /api are proxied to the backend on :8080)
```

## Run the single image locally (same as Render)

From the repository root (the folder that contains `frontend/` and `backend/`):

```bash
docker build -t civiccareid .
docker run --rm -p 8080:8080 --env-file .env civiccareid   # site AND API on http://localhost:8080
```

Use `SPRING_PROFILES_ACTIVE=dev` in `.env`, and point `SPRING_DATASOURCE_URL` at
`jdbc:postgresql://host.docker.internal:5432/civiccare` so the container can reach the compose Postgres.

## Test

```bash
cd backend
./gradlew test     # unit tests + integration tests (Testcontainers starts its own Postgres)
```

Smoke test of a running copy (local or deployed; Node 18+, no npm install). Every test is described in
`Extras and Planning/TESTING.md`.

```bash
node scripts/smoke-test.mjs https://civiccareid-ph.onrender.com      # read-only: creates nothing
# Full walkthrough of every role with synthetic data (needs three staff accounts):
SMOKE_LGU_EMAIL=... SMOKE_LGU_PASSWORD=... SMOKE_SHOP_EMAIL=... SMOKE_SHOP_PASSWORD=... SMOKE_ADMIN_EMAIL=... SMOKE_ADMIN_PASSWORD=... node scripts/smoke-test.mjs http://localhost:8080 --full
```

Locally with the `dev` profile the demo accounts work (`lgu@`, `establishment@`, `admin@civiccare.test`,
password `Demo1234!`). On GitHub: Actions tab -> **Smoke test** -> Run workflow (full mode reads the same names as
repository secrets).

## Try the flow with curl

```bash
B=http://localhost:8080/api/v1
TOKEN=$(curl -s -X POST $B/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"lgu@civiccare.test","password":"Demo1234!"}' | sed 's/.*"accessToken":"\([^"]*\)".*/\1/')
curl -s "$B/registrations?status=SUBMITTED" -H "Authorization: Bearer $TOKEN"
```

## Endpoints

| Method & path | Role | Notes |
|---|---|---|
| `POST /api/v1/auth/signup` | public | Citizen self sign-up `{email, password, fullName}` |
| `POST /api/v1/auth/forgot-password` | public | `{email}`. Always 202. Emails a one-time link (30 min); 1 per minute per account. Without `RESEND_API_KEY` the link is written to the server log (demo mode) |
| `POST /api/v1/auth/reset-password` | public | `{token, newPassword}`. 400 if the link is invalid, used or expired |
| `POST /api/v1/auth/access-request` | public | LGU staff / shop asks for an account `{email, password, fullName, role: LGU_STAFF or ESTABLISHMENT, details}`. Cannot log in until a Government admin approves. Logging in meanwhile explains where the request stands |
| `GET /api/v1/admin/access-requests` | GOV | `?status=PENDING\|APPROVED\|REJECTED`, paged. `GET .../pending-count` gives the number waiting |
| `POST /api/v1/admin/access-requests/{id}/approve` | GOV | Creates the account from the request |
| `POST /api/v1/admin/access-requests/{id}/reject` | GOV | `{reason}` shown to the requester when they try to log in |
| `GET /api/v1/admin/ledger/consistency` | GOV | Re-checks every hash in the ledger; `intact`, entry counts, `brokenAtSeq`, `problem` |
| `GET /api/v1/admin/ledger/entries` | GOV | Latest ledger entries (`?size=`, max 50): sequence, operation, hash, time. No personal data |
| `POST /api/v1/auth/login` | public | Returns `{accessToken, expiresAt, role}` |
| `GET /api/v1/me` | any | Own account |
| `GET /api/v1/me/registration` | CITIZEN | Latest own registration, ID card and ledger status (404 if none) |
| `GET /api/v1/me/registrations` | CITIZEN | All own registrations (SC and/or PWD), newest first |
| `GET /api/v1/me/id-cards` | CITIZEN | Own usable ID cards (approved, not revoked or expired): `[{registrationId, recordType, cardNumber, issuedAt, validUntil, qrToken}]`. `qrToken` is what the card's QR code contains: a signed code naming only the card, valid until the card's `validUntil` (end of that day, Philippine time). Only the owner gets it |
| `POST /api/v1/registrations` | CITIZEN | `{recordType: "SC"\|"PWD", disabilityClassification (PWD only), fullName, birthDate, address, contactNumber?, govIdNumber, lguCode}` |
| `GET /api/v1/registrations?status=&page=&size=` | LGU, GOV | Paginated queue, oldest first |
| `GET /api/v1/registrations/{id}` | LGU, GOV | Details (disability classification hidden from GOV) |
| `POST /api/v1/registrations/{id}/approve` | LGU | Issues ID card, queues chain write (`ledgerStatus: PENDING`) |
| `POST /api/v1/registrations/{id}/reject` | LGU | `{reason}` |
| `POST /api/v1/registrations/{id}/revoke` | LGU, GOV | `{reason}`, queues chain write |
| `POST /api/v1/id-verifications` | ESTABLISHMENT | `{qrToken}` (scanned QR code) **or** `{cardNumber}` (typed fallback), not both -> `{outcome: VALID\|EXPIRED\|NOT_ACTIVE\|NOT_FOUND\|NOT_GENUINE, recordType, seniorAgeConfirmed, validUntil}`; never returns name, birth date, address, card number or disability. `NOT_GENUINE` = a QR code this system did not issue, or one that was altered |
| `POST /api/v1/discounts` | ESTABLISHMENT | `{qrToken or cardNumber, category, purchaseAmount}` plus a required `Idempotency-Key` header. The ID is given the same way as for the check, and the discount is recorded on that person's card automatically (a new UUID per discount, reused when retrying). Re-checks the ID on the server and stores a flat 20% discount. Repeating a key returns the first result (201 with `Idempotent-Replayed: true`) without logging it again; the same key with a different discount is 409 |
| `GET /api/v1/discounts?page=&size=` | ESTABLISHMENT | Own discount history, newest first |
| `GET /api/v1/discounts/summary` | ESTABLISHMENT | `{totalTransactions, transactionsToday, totalDiscountGiven}` |
| `GET /api/v1/me/discounts?page=&size=` | CITIZEN | Discounts recorded on the citizen's own IDs, newest first, with the establishment name |
| `GET /api/v1/me/discounts/summary` | CITIZEN | `{totalSaved}` |
| `GET /api/v1/tax-claims/unclaimed` | ESTABLISHMENT | `{count, totalDiscount}` of discounts not yet in a claim |
| `POST /api/v1/tax-claims` | ESTABLISHMENT | Files all unclaimed discounts as one claim (400 if none) |
| `GET /api/v1/tax-claims/mine?page=&size=` | ESTABLISHMENT | Own claims, newest first |
| `GET /api/v1/tax-claims?status=&page=&size=` | GOV | Claim queue (pending oldest first) |
| `POST /api/v1/tax-claims/{id}/approve` | GOV | 409 if not pending |
| `POST /api/v1/tax-claims/{id}/reject` | GOV | `{reason}`; releases the discounts so the shop can refile |
| `GET /api/v1/admin/overview` | GOV | Registry and claim totals only (no personal data) |

Errors use RFC 7807 (`{title, status, detail}`; validation errors add `errors: {field: message}`).

## Deploying to Render (one service)

1. New > Web Service > connect the repo, branch `main`, **Runtime: Docker**, leave Root Directory empty,
   Dockerfile Path `./Dockerfile`. (Or use `render.yaml` as a Blueprint.)
2. Health Check Path: `/actuator/health`.
3. Environment variables: `SPRING_PROFILES_ACTIVE=staging`, `SPRING_DATASOURCE_URL`,
   `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `JWT_SIGNING_KEY`, `ID_HMAC_SECRET`,
   `QR_TOKEN_SIGNING_KEY` (signs ID-card QR codes; changing it later invalidates every QR code issued so far).
   For Neon, use the direct connection (host without `-pooler`) in JDBC form:
   `jdbc:postgresql://HOST/neondb?sslmode=require`, with the role (usually `neondb_owner`) as the username.
   Leave out `channel_binding=require`.
   Optional: `DEMO_DATA_ENABLED=true` with a strong `DEMO_PASSWORD` for the demo accounts.
4. Open the service URL: the React site loads at `/`, the API answers at `/api/v1/**`, Swagger at `/swagger-ui.html`.

Note: Staging uses Neon, not Supabase. Supabase's pooler closed TLS connections coming from Render's free
instances, so the backend could never start. Neon's free database sleeps when idle, so the first request
after a quiet period can be slow, and an always-on uptime ping may use up its monthly compute allowance.

## Environment variables

See `.env.example`. In `dev` nothing is required. In `staging` the app refuses to start without
`SPRING_DATASOURCE_*`, `JWT_SIGNING_KEY`, `ID_HMAC_SECRET` and `QR_TOKEN_SIGNING_KEY` (each secret at least 32 characters).


## Ledger (Option A: hash-chained table)

Approving or revoking an ID writes a row to `chain_outbox` in the same transaction. A scheduled job
(`OutboxScheduler`: right after each approval, plus an hourly sweep for retries, so the free Neon database can still sleep) moves each row into `ledger_entries`, where every entry stores the hash of the
entry before it (`HashChain`). Editing or deleting any row breaks every later hash; `GET /admin/ledger/consistency`
(and the Government "Ledger" tab) recompute the whole chain and compare it with the outbox.
Failed writes are retried with a growing delay and marked `FAILED` after 8 attempts.
Set `LEDGER_PROCESSOR_ENABLED=false` to pause the job. To move to a public chain later, replace the body of
`OutboxProcessor.append` with a call to the contract; the rest of the app does not change.

## QR codes on ID cards

Each usable ID card gets a QR code on the citizen's **My Digital ID** page (`GET /me/id-cards`). The code is a signed
token (JWS, HMAC-SHA256 with `QR_TOKEN_SIGNING_KEY`) that holds only the card's id and its expiry: no name, birth date,
card number or disability. It lasts exactly as long as the card, so a printed card keeps working until its own expiry
date. Revoking or expiring an ID needs no new code: every scan is checked against the registry.

On the establishment's **Verify ID** screen, **Scan QR code** opens the camera (the page must be on https or
localhost); **Upload a photo** reads a picture of the code instead; **Type ID number** is the fallback. After a valid
scan, the discount is recorded on that card: the scanned code is sent again with the discount and checked again by
the server. The scanner library is only downloaded the first time the camera or a photo is used.

## Daily expiry job

`ExpiryScheduler` marks IDs whose `valid_until` date has passed as `EXPIRED` (an ID is valid through that day,
Philippine time), writes each one to the ledger (`EXPIRE`) and to the audit log. It runs at 00:05 Philippine time and
once at every startup, because the free Render instance may be asleep at midnight. ID checks already refuse expired
cards by date, so a late run never lets one through. An expired ID is no longer an open registration, so the citizen
can apply again to renew. `EXPIRY_JOB_ENABLED=false` turns it off (tests do).

## CI/CD: how staging is deployed

`.github/workflows/ci.yml` runs the five phases on every push and pull request (details at the top of the file).
Staging follows the `develop` branch but Render does not deploy by itself: after a merge into `develop`, once the
build and every test passed, phase 5 calls the Render **Deploy Hook**, waits until `/actuator/info` reports the new
commit, then runs the full smoke test.

One-time setup (repo owner):
1. Render → the service → Settings → Build & Deploy: **Branch** `develop`, **Auto-Deploy** Off; copy the **Deploy Hook**.
2. GitHub → Settings → Secrets and variables → Actions: secret `RENDER_DEPLOY_HOOK` (the hook URL) and the six
   `SMOKE_*` secrets. Optional repository variable `STAGING_URL` if the site moves.
3. Render → Environment: add `QR_TOKEN_SIGNING_KEY` (at least 32 random characters) **before** the first deploy of
   this version, or the app will not start.

Branch protection is not enforced (it needs a paid plan for private repositories), so the PR and review rules are a
team agreement; the deploy itself is still gated by the tests.

## First Government admin and staff accounts

With demo data off, set `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` on Render once. The account is created
at startup if that email does not exist yet (it never overwrites a changed password). LGU staff and shops use
**Request access** on the login page; the admin approves them under **Access Requests**.

## Rate limits

`RateLimitFilter` answers 429 when too many requests come in per minute: ID checks 30 per shop account, discount
records 60 per shop account, login 10 and sign-up 10 per address, password reset 5 and 10, access requests 5.
Set `RATE_LIMIT_ENABLED=false` to turn it off (tests do).
