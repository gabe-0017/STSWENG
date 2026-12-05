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

**Primary option = Option B (smart contract)** — matches our CI plan.
**Fallback = Option A:** replace the contract with an append-only, hash-chained `ledger_entry` table in
Postgres. Only the `ChainGateway` implementation changes; the domain `LedgerService` interface stays the same.

> **Status (2026-12-04): Option A is what is built.** `OutboxProcessor` moves `chain_outbox` rows into the
> hash-chained `ledger_entries` table; `GET /admin/ledger/consistency` re-checks the chain. No Caffeine cache yet.
> Whether to also build the smart contract (Option B) is an open team decision (D9 in the development logs);
> switching means replacing the body of `OutboxProcessor.append` with a contract call.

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
| Blockchain | **Solidity** + **Hardhat 3** + **OpenZeppelin AccessControl**; **web3j** Java wrapper; **Slither** static analysis |
| Chains | Local `npx hardhat node` (dev/CI) · **Sepolia testnet** via Alchemy/Infura (staging) |
| QR | Frontend library, or **ZXing** if generated server-side |
| Health / metrics | Spring Boot Actuator |
| Container | Docker multi-stage, `eclipse-temurin:21-jre` |
| Hosting | **Render** (one Docker web service: React frontend + API) · **Neon** (Postgres) |
| CI/CD | **GitHub Actions** (`.github/workflows/ci.yml`), 5 phases — see §8 |
| Testing | JUnit 5, Mockito, **Testcontainers** (Postgres), Hardhat Solidity/TS tests, JaCoCo, k6 (load) — *built: JUnit, Mockito,
  Testcontainers (76 tests) and a smoke-test script; JaCoCo and k6 planned; Hardhat only with Option B* |

**Explicitly NOT used:** microservices, Kubernetes, separate API gateway product, Redis, Kafka/RabbitMQ,
IPFS, Hyperledger Fabric, Rust, personal data on-chain, smart contracts for discounts/claims.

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
    registration/    Citizen, Registration, RegistrationStatus, IdCard, BirthDate(VO), IdHmac(VO), GovIdNumber(VO)
    discount/        DiscountTransaction, DiscountService, IdVerificationService (what an establishment may learn)
    claim/           TaxClaim, ClaimStatus, TaxClaimService
    ledger/          LedgerService (interface: the domain does not know it is a blockchain)
  application/       # OUTSIDE: auth (login, password reset, access requests), outbox + ledger (OutboxProcessor, hash-chained ledger), demo seeder
  web/               # OUTSIDE: controllers, DTOs, GlobalExceptionHandler (@RestControllerAdvice)
  config/            # Security, CORS, cache, web3j, rate-limit beans
contracts/           # Solidity: SeniorRegistry.sol, tests, Hardhat config (NOT built: only if Option B, see D9)
```

Conventions: domain classes override `equals/hashCode/toString`; use business methods (`approve()`,
`revoke()`), not setters; validate all parameters; immutable value objects; ubiquitous language from §1.

---

## 5. Key implementation rules (agents: follow these)

1. **State machine:** `SUBMITTED → APPROVED → (AMENDED) → EXPIRED | REVOKED`, plus `SUBMITTED → REJECTED`.
   Only transitions out of `SUBMITTED` into `APPROVED`, and later `AMENDED/REVOKED/EXPIRED`, go to the chain.
   Use JPA `@Version` (optimistic locking) on `Registration`.
2. **Duplicate detection:** `idHmac = HMAC-SHA256(secretKey, normalizedGovIdNumber)`. **Never a plain hash**
   (ID numbers are brute-forceable). Unique index in Postgres; same value is the on-chain key.
3. **QR = signed token**, not a raw record ID: `{recordId, exp, signature}` signed by the server. *(Not built yet.)*
4. **ID checks return only the minimum.** Built as `POST /id-verifications` `{cardNumber}` →
   `{outcome, recordType, seniorAgeConfirmed, validUntil}` — never name, birth date, address or disability.
5. **Outbox pattern:** approval + `chain_outbox` insert happen in **one DB transaction**; a `@Scheduled`
   job sends pending rows to the contract (batched), marks `CONFIRMED`, retries on failure.
   UI shows "Approved – pending on-chain" until confirmed.
6. **Idempotent discounts:** `POST /discounts` requires `Idempotency-Key` header (unique column).
   Money is `BigDecimal` inside a `Money` value object. *(Built: unique `(establishment_id, idempotency_key)`, migration 010;
   a repeat returns the first result with `Idempotent-Replayed: true`. Money is plain `BigDecimal`, no `Money` type yet.)*
7. **Scheduled jobs:** outbox processor (10–30 s), daily expiry job, nightly chain-consistency check.
   *(Built: outbox processor runs right after each approval/revoke plus an hourly retry sweep, so the free Neon
   database can sleep; consistency check is on demand. No daily expiry job yet.)*
8. **Cache invalidation:** evict a record's verification cache entry **immediately** on revoke/expire/amend. TTL 30–60 s.
9. **Reports/claims:** plain SQL/JPQL projections, not entity loading.
10. **Secrets** (JWT key, HMAC key, wallet private key, DB URL, RPC URL) only in env vars / GitHub secrets.
    **Never commit keys or real personal data.** All tests use synthetic SC records (Data Privacy Act of 2012).

---

## 6. API (v1, prefix `/api/v1`)

Summary of what is built (full list with request bodies: `Extras and Planning/DEVELOPMENT.md`). Rows marked *planned* do not exist yet.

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
| `POST /id-verifications` | ESTABLISHMENT | by card number; minimal result; rate limited (30/min) |
| `POST /discounts`, `GET /discounts`, `GET /discounts/summary` | ESTABLISHMENT | flat 20% discount, re-checks the ID; `Idempotency-Key` required |
| `GET /me/discounts`, `GET /me/discounts/summary` | CITIZEN | discounts on own IDs |
| `GET /tax-claims/unclaimed`, `POST /tax-claims`, `GET /tax-claims/mine` | ESTABLISHMENT | file unclaimed discounts as one claim |
| `GET /tax-claims`, `POST /tax-claims/{id}/approve` / `reject` | GOV | claim review |
| `GET /admin/overview` | GOV | registry and claim totals (no personal data) |
| `GET /admin/access-requests`, `POST .../{id}/approve` / `reject` | GOV | account requests |
| `GET /admin/ledger/consistency`, `GET /admin/ledger/entries` | GOV | re-checks the hash chain |
| `GET /me/id-card` | CITIZEN | *planned:* ID data + signed QR token |
| `POST /verify` (QR token) | ESTABLISHMENT | *planned:* verify by scanning the QR instead of typing the card number |

---

## 7. Smart contract (`SeniorRegistry.sol`)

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
| Local | `docker compose up` → Postgres + Hardhat node; Spring profile `dev` |
| CI | Testcontainers Postgres + Hardhat node; synthetic data only |
| Staging | Render + Neon + Sepolia; profile `staging` |

Branching: simplified GitFlow (`main`, `develop`, `feature/<id>-<name>`, `hotfix/<name>`); PR + 1 approval + green CI to merge.

> **Status (2026-12-04):** while the MVP foundation is being finished, the team commits directly to `main`
> (CI runs on every push: backend tests + frontend build). The GitFlow rules, branch protection and the full
> 5-phase pipeline start after the MVP, with the QR feature branch as the first one to go through them.

| CI phase | Tools |
|---|---|
| 1 Checkout & setup | setup-java (Temurin 21, Gradle cache), setup-node (npm cache) |
| 2 Code quality | Spotless/Checkstyle, ESLint, Slither, OWASP Dependency-Check / `npm audit` |
| 3 Build | `./gradlew build -x test`, `npx hardhat compile`, frontend build → artifacts |
| 4 Test | JUnit + Mockito, `npx hardhat test`, Testcontainers E2E (register→approve→verify, duplicate, expired), JaCoCo |
| 5 Deploy | Render deploy hook (secret); deploy contract to Sepolia only when changed |

Triggers: push to `feature/*` → 1–2 + unit tests · PR to `develop` → 1–4 · merge to `develop` → 1–5 (staging) · tag `v*` on `main` → release.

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
2. Signed QR token + `/verify` — **ID check by card number done**; signed QR token + scanning moved out of the
   MVP by team decision: built after v0.1.0 as the first feature through GitFlow + CI/CD (D13 in the development logs)
3. Contract + Hardhat tests + outbox → chain — **Option A hash-chained ledger done**; contract not built (D9)
4. Discounts → claims → government view — **done**
5. Caching, rate limiting, consistency check, staging polish, load test — rate limiting + consistency check done;
   caching and load test not yet
