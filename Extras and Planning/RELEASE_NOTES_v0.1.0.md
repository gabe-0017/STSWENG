# CivicCareID PH v0.1.0 — MVP

The first release: the minimum viable product, live on staging at https://civiccareid-ph.onrender.com.
All data on staging is synthetic.

## What works
- **Citizens:** sign up, apply for a Senior Citizen or PWD ID, follow the status, see the digital ID and the discounts given on it.
- **LGU staff:** review queue; approve (issues an ID card number, valid 5 years), reject with a reason, or revoke.
- **Establishments:**
  - check an ID by card number; only valid / type / age confirmed / valid until is shown, no personal details
  - log a flat 20% discount; retries are never logged twice (`Idempotency-Key`)
  - see their history and file tax relief claims
- **Government admins:** registry overview (totals only), tax claim review, approving staff and shop accounts, and the ledger tab with an integrity check.
- **Ledger (Option A):** every approval and revocation is written to an append-only, hash-chained table; any edit to an old entry is detected.
- **Security:**
  - JWT login with BCrypt passwords and role checks on every endpoint
  - duplicate detection by HMAC of the government ID number (the number itself is never stored)
  - rate limits and an audit log
  - one-time password reset links

## Quality
- 76 automated tests (33 unit, 43 integration on a real PostgreSQL), run by GitHub Actions on every push.
- Smoke test (`scripts/smoke-test.mjs`): 6 read-only checks, plus 15 more that run every role end to end with synthetic data.
- Details: `Extras and Planning/TESTING.md`.

## Known limitations
- **No QR codes yet.** IDs are checked by typing the card number. Card numbers could be typed or guessed; rate limits and the audit log reduce this risk. Signed QR codes are deliberately left out of this release by team decision (development logs, D13). They are the first feature of the next release and go through the full GitFlow + CI/CD workflow.
- **Render deploys every push to `main` without waiting for CI.** The CI/CD phase adds a deploy that runs only after the tests pass, followed by the smoke test.
- **Not built yet:** the daily job that marks expired IDs as EXPIRED, and amending an application.
- **Rate limits are kept in memory,** so they reset when the server restarts.
- **The frontend has no automated tests yet;** CI only checks that it builds.
- **Hosting is on the free tier,** so the first visit after a quiet period can take about a minute while the server wakes up.

## Next (v0.2.0)
- The GitFlow branching model (`develop` and feature branches) with branch protection.
- A five-phase CI/CD pipeline with a deploy only after the tests pass, followed by the smoke test.
- Signed QR codes on the digital ID, with scan-to-verify.
