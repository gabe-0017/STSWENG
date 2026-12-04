# CivicCareID PH — Project Context (README)

> **Purpose of this file:** a compact context file for humans and AI agents working on this repo.
> Paste it into your agent's context / workspace instructions. The full rationale and detail live in
> `Extras and Planning/CivicCareID_Development-Plan.docx` — this file and that plan describe the **same** architecture.
> Where the code currently differs from the plan, this file says so (see "Status" notes). How to run the
> project and the full endpoint list: `Extras and Planning/DEVELOPMENT.md`. Every test: `Extras and Planning/TESTING.md`.
> Progress: `Extras and Planning/IMPLEMENTATION_CHECKLIST.txt`.

**Course:** STSWENG (Advanced Software Engineering) · **Team:** Group 19 · **Version:** 1.1 (Dec 2026)

---

## 1. What we're building

A nationwide platform where **Senior Citizens (SCs)** register **once** and receive **one standard SC ID**
(digital + printable, with a QR code). Approved records are anchored on a **blockchain** so that:

- duplicate/fake IDs are detected (one record per person nationwide),
- establishments can **verify eligibility without seeing private details**,
- establishments **log discounts** and **file tax relief claims** the government can validate.

Scope: **Senior Citizen (SC) and PWD IDs**. One person can hold both (`recordType = SC | PWD`); PWD registrations carry a disability classification that is only visible to the registrant and LGU staff and is never put on-chain.

### Users / roles
| Role | Can do |
|---|---|
| `CITIZEN` | Submit SC and/or PWD registrations, view own ID cards / QR |
| `LGU_STAFF` (LGU / OSCA) | Review queue, approve / reject / revoke registrations |
| `ESTABLISHMENT` | Scan & verify IDs, log discounts, file tax relief claims |
| `GOV_ADMIN` (NCSC, BIR) | Oversee registry, validate claims, run ledger consistency check |

---

## 2. Architecture (one paragraph)

**Modular monolith.** One **Spring Boot** API (also acts as the API gateway) serves an already-built
static frontend. **PostgreSQL** holds all personal data and workflows. A small **Solidity smart contract**
holds **only hashes + status** of approved records. The backend writes to the chain **asynchronously**
through an **outbox table**, so requests never wait on the blockchain. Verification reads hit an
in-memory **Caffeine** cache → Postgres; the chain is the tamper-evident source of truth for audits.

```
Browser ── HTTPS ──► ONE Docker web service on Render (single URL, no CORS needed)
                       ├── React frontend (built by Vite, served as static files by Spring Boot)
                       └── Spring Boot API at /api/v1/** (JWT; modular monolith, also the "gateway")
   ├── PostgreSQL (Neon)   personal data, accounts, workflows, discounts, claims, outbox
   ├── Caffeine (in-process cache)  verification lookups, read-only chain calls
   └── web3j ──► Smart contract     local Hardhat node (dev/CI) · Ethereum Sepolia (staging)
                                     stores idHmac → {status, recordType, validUntil}
```

**Decided (D9, 2026-12-05): Option A is final.** The ledger is an append-only, hash-chained `ledger_entries` table
in Postgres: `OutboxProcessor` moves `chain_outbox` rows into it, and `GET /admin/ledger/consistency` re-checks the
whole chain. **Option B (a Solidity smart contract) is kept as a possible future idea**, not planned work. It would
only replace the body of `OutboxProcessor.append` with a contract call; the domain `LedgerService` interface and the
rest of the app stay the same. The diagram above shows where the contract would sit. No Caffeine cache yet.

---

## 3. Tech stack

| Layer | Choice |
|---|---|
| Language / runtime | **Java 21** (LTS), **Spring Boot 4.1**, Gradle |
| Web / API | Spring Web (REST, JSON), springdoc-openapi (Swagger UI), RFC 7807 `ProblemDetail` errors |
| Auth | Spring Security + OAuth2 Resource Server (self-issued JWT), BCrypt passwords, `@PreAuthorize` per role |
| Validation | `spring-boot-starter-validation` |
| Persistence | Spring Data JPA (Hibernate), **PostgreSQL 16/17**, `ddl-auto=validate` |
| Migrations | **Liquibase** (`db/changelog` in `main/resources`) |
| Caching | Spring Cache + **Caffeine** (no Redis) — *not added yet* |
| Rate limiting | Built as a small in-house sliding-window `RateLimitFilter` (instead of Bucket4j) on ID checks, discounts, login, sign-up, password reset and access requests |
| Ledger | **Option A (built):** hash-chained `ledger_entries` table (SHA-256), outbox + integrity check |
| Blockchain (future idea only, D9) | Solidity + Hardhat + OpenZeppelin AccessControl; web3j; Slither; Sepolia testnet |
| QR | Signed token (JWS HMAC-SHA256, Nimbus JOSE, own key) · drawn with **qrcode.react**, scanned with **qr-scanner** |
| Health / metrics | Spring Boot Actuator |
| Container | Docker multi-stage, `eclipse-temurin:21-jre` |
| Hosting | **Render** (one Docker web service: React frontend + API) · **Neon** (Postgres) |
| CI/CD | **GitHub Actions** (`.github/workflows/ci.yml`), 5 phases, deploy via Render deploy hook — see §8 |
| Testing | JUnit 5, Mockito, **Testcontainers** (Postgres), **JaCoCo**, ESLint, smoke-test script; k6 (load) planned |

**Explicitly NOT used:** microservices, Kubernetes, separate API gateway product, Redis, Kafka/RabbitMQ,
IPFS, Hyperledger Fabric, Rust, personal data on a ledger, smart contracts for discounts/claims.

---

## 4. Code layout (DDD)

Repository layout (one repo, one branch, one deployable image):

```
frontend/              # React + Vite (built into the backend image by the root Dockerfile)
backend/               # Spring Boot + Gradle
Dockerfile             # builds frontend + backend into ONE image (build context = repo root)
docker-compose.yml     # local Postgres
render.yaml            # optional Render Blueprint (single web service)
```

Inside `backend/`:

```
src/main/java/ph/civiccare/
  domain/            # INSIDE: entities, value objects, repositories, domain services
    registration/    Citizen, Registration, RegistrationStatus, IdCard, IdCardTokens (QR port), BirthDate(VO), IdHmac(VO), GovIdNumber(VO)
    discount/        DiscountTransaction, DiscountService, IdVerificationService (what an establishment may learn), IdReference
    claim/           TaxClaim, ClaimStatus, TaxClaimService
    ledger/          LedgerService (interface: the domain does not know it is a blockchain)
  application/       # OUTSIDE: auth, QR tokens (QrTokenService), outbox + ledger, daily expiry job (ExpiryScheduler), demo seeder
  web/               # OUTSIDE: controllers, DTOs, GlobalExceptionHandler (@RestControllerAdvice)
  config/            # Security, CORS, cache, web3j, rate-limit beans
contracts/           # NOT built. Only if the smart contract (Option B) is ever taken up, see D9
```

Conventions: domain classes override `equals/hashCode/toString`; use business methods (`approve()`,
`revoke()`), not setters; validate all parameters; immutable value objects; ubiquitous language from §1.

---

## 5. Key implementation rules (agents: follow these)

1. **State machine:** `SUBMITTED → APPROVED → (AMENDED) → EXPIRED | REVOKED`, plus `SUBMITTED → REJECTED`.
   Only transitions out of `SUBMITTED` into `APPROVED`, and later `AMENDED/REVOKED/EXPIRED`, go to the ledger.
   *(Built: APPROVED, REJECTED, REVOKED and EXPIRED. AMENDED is reserved.)*
   Use JPA `@Version` (optimistic locking) on `Registration`.
2. **Duplicate detection:** `idHmac = HMAC-SHA256(secretKey, normalizedGovIdNumber)`. **Never a plain hash**
   (ID numbers are brute-forceable). Unique index in Postgres; same value is the on-chain key.
3. **QR = signed token**, not a raw record ID or card number: a JWS (HMAC-SHA256, key `QR_TOKEN_SIGNING_KEY`, separate
   from the JWT key) holding only the card id and an expiry. **The token lasts exactly as long as the card**
   (end of `validUntil`, Philippine time), so a printed card keeps working; revocation needs no new token because
   every scan checks the registry. Only the card's owner receives it (`GET /me/id-cards`).
4. **ID checks return only the minimum.** `POST /id-verifications` `{qrToken}` (scanned) or `{cardNumber}` (typed
   fallback) → `{outcome, recordType, seniorAgeConfirmed, validUntil}` — never name, birth date, address, card number
   or disability. A forged or altered QR code gives `NOT_GENUINE`.
5. **Outbox pattern:** approval + `chain_outbox` insert happen in **one DB transaction**; a `@Scheduled`
   job moves pending rows into the hash-chained ledger (batched), marks `CONFIRMED`, retries on failure.
   UI shows "Approved – pending on-chain" until confirmed.
6. **Idempotent discounts tied to the scanned ID:** `POST /discounts` takes the same `{qrToken}` or `{cardNumber}` as
   the check; the server re-checks the ID and records the discount on that person's card automatically.
   It requires an `Idempotency-Key` header (unique column).
   Money is `BigDecimal` inside a `Money` value object. *(Built: unique `(establishment_id, idempotency_key)`, migration 010;
   a repeat returns the first result with `Idempotent-Replayed: true`. Money is plain `BigDecimal`, no `Money` type yet.)*
7. **Scheduled jobs:** outbox processor (10–30 s), daily expiry job, nightly chain-consistency check.
   *(Built: outbox processor runs right after each approval/revoke/expiry plus an hourly retry sweep, so the free Neon
   database can sleep; consistency check is on demand. Daily expiry job (`ExpiryScheduler`) at 00:05 Philippine time
   and once at every startup, because the free instance may be asleep at midnight.)*
8. **Cache invalidation:** evict a record's verification cache entry **immediately** on revoke/expire/amend. TTL 30–60 s.
9. **Reports/claims:** plain SQL/JPQL projections, not entity loading.
10. **Secrets** (JWT key, HMAC key, wallet private key, DB URL, RPC URL) only in env vars / GitHub secrets.
    **Never commit keys or real personal data.** All tests use synthetic SC records (Data Privacy Act of 2012).

---

## 6. API (v1, prefix `/api/v1`)

Summary of what is built (full list with request bodies: `Extras and Planning/DEVELOPMENT.md`).

| Method & path | Role | Notes |
|---|---|---|
| `POST /auth/login` | public | returns JWT; rate limited |
| `POST /auth/signup` | public | citizen self sign-up |
| `POST /auth/forgot-password`, `POST /auth/reset-password` | public | one-time reset link (only its hash is stored) |
| `POST /auth/access-request` | public | LGU staff / establishment asks for an account; a GOV admin approves |
| `GET /me` | any | own account |
| `GET /me/registration`, `GET /me/registrations` | CITIZEN | own registration(s) + ID card + `ledgerStatus` |
| `POST /registrations` | CITIZEN | SC or PWD; creates `SUBMITTED` |
| `GET /registrations?status=`, `GET /registrations/{id}` | LGU, GOV | paginated queue / details |
| `POST /registrations/{id}/approve` | LGU | issues ID card → outbox → ledger |
| `POST /registrations/{id}/reject` | LGU | reason required |
| `POST /registrations/{id}/revoke` | LGU, GOV | → outbox → ledger |
| `GET /me/id-cards` | CITIZEN | own usable ID cards, each with its signed `qrToken` |
| `POST /id-verifications` | ESTABLISHMENT | by scanned `qrToken` or typed `cardNumber`; minimal result; rate limited (30/min) |
| `POST /discounts`, `GET /discounts`, `GET /discounts/summary` | ESTABLISHMENT | flat 20% discount on the scanned (or typed) ID, re-checked; `Idempotency-Key` required |
| `GET /me/discounts`, `GET /me/discounts/summary` | CITIZEN | discounts on own IDs |
| `GET /tax-claims/unclaimed`, `POST /tax-claims`, `GET /tax-claims/mine` | ESTABLISHMENT | file unclaimed discounts as one claim |
| `GET /tax-claims`, `POST /tax-claims/{id}/approve` / `reject` | GOV | claim review |
| `GET /admin/overview` | GOV | registry and claim totals (no personal data) |
| `GET /admin/access-requests`, `POST .../{id}/approve` / `reject` | GOV | account requests |
| `GET /admin/ledger/consistency`, `GET /admin/ledger/entries` | GOV | re-checks the hash chain |

---

## 7. Smart contract (`SeniorRegistry.sol`): future idea only

Not built and not planned (D9: Option A is final). Kept here as the design to start from if it is ever taken up.

```
struct Record { uint8 status; uint8 recordType; uint64 validUntil; uint64 updatedAt; }
mapping(bytes32 => Record) records;            // key = idHmac
register(idHmac, type, validUntil)  onlyRole(ISSUER_ROLE)
registerBatch(bytes32[] ...)        onlyRole(ISSUER_ROLE)
amend / revoke / expire(idHmac)     onlyRole(ISSUER_ROLE)
isEligible(idHmac) view → bool      // free read
events: Registered, Amended, Revoked, Expired
```
Only the backend wallet holds `ISSUER_ROLE`. Discounts/claims stay off-chain (optional: periodic Merkle-root anchor).

---

## 8. Environments & CI

| Env | Stack |
|---|---|
| Local | `docker compose up` → Postgres; Spring profile `dev` |
| CI | Testcontainers Postgres; synthetic data only |
| Staging | Render (follows `develop`, deployed by CI) + Neon; profile `staging` |

Branching: simplified GitFlow (`main`, `develop`, `feature/<id>-<name>`, `hotfix/<name>`); PR + 1 approval + green CI to merge.

> **Status (2026-12-05):** v0.1.0 (the MVP) is tagged on `main`; `develop` exists and is the default branch.
> The 5-phase pipeline and the QR feature arrive together on `feature/qr-verification` (one PR into `develop`, D13).
> **Limitation:** branch protection is not enforced. GitHub only enforces it on private repositories with a paid plan,
> so "PR + 1 approval + green CI" is a team agreement. Deployment is still gated automatically: phase 5 only runs
> after every test passed.

| CI phase | Tools |
|---|---|
| 1 Checkout & setup | setup-java (Temurin 21, Gradle cache), setup-node (npm cache) |
| 2 Code quality | ESLint, `npm audit` (report-only for now). *Spotless/Checkstyle and OWASP Dependency-Check: later* |
| 3 Build | frontend build + `./gradlew build -x test` → single jar kept as an artifact |
| 4 Test | JUnit + Mockito + Testcontainers; test table and JaCoCo coverage on the run page, reports as artifacts |
| 5 Deploy | Render deploy hook (secret) → wait until `/actuator/info` shows the new commit → smoke test (`smoke.yml`) |

Triggers: push to `feature/**`, `bugfix/**`, `hotfix/**` → 1–4 with unit tests only · PR to `develop`/`main` → 1–4 ·
push to `develop` (after a merge) → 1–5 (staging) · push to `main` / tag `v*` → 1–4 (release build).

---

## 9. Performance rules

- **Bottleneck is I/O** (DB, RPC, ~12 s Sepolia blocks), not CPU → **no Rust**, no second language.
- Measure first: Actuator metrics + **k6** load test on `/verify`; keep before/after numbers.
- Indexes on filtered columns; no N+1 (`JOIN FETCH` / DTO projections); paginate every list; Hikari pool 5–10.
- Chain stays **off the request path** (outbox); **batch** chain writes.
- `spring.threads.virtual.enabled=true` (Java 21 virtual threads).
- Caffeine cache for verification + chain reads.
- Render free (512 MB): `JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"`, lean deps, enable CDS.
  Free instance sleeps after 15 min idle → **warm up before demos**. Stretch: GraalVM native image.

---

## 10. Build order

1. Auth/roles + SC registration + LGU approval (Postgres only) — **done** (plus PWD, password reset, access requests)
2. Signed QR token + scan-to-verify — **done on `feature/qr-verification`** (after v0.1.0, the first feature through
   GitFlow + CI/CD, D13), together with the daily expiry job
3. Outbox → ledger — **Option A hash-chained ledger done and final** (D9); smart contract is a future idea only
4. Discounts → claims → government view — **done**
5. Caching, rate limiting, consistency check, staging polish, load test — rate limiting + consistency check done;
   caching and load test not yet
