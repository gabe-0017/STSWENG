#!/usr/bin/env node
/**
 * CivicCareID PH smoke test: checks that a deployed copy of the system works end to end.
 *
 *   node scripts/smoke-test.mjs [baseUrl] [--full] [--no-claims]
 *
 * Read-only by default: public checks that create nothing (site, health, security of the API).
 *
 * --full also runs every role through its main task with SYNTHETIC data:
 *   citizen signs up and applies -> LGU approves -> citizen gets the ID's QR code -> shop scans it and logs a
 *   discount (twice with the same Idempotency-Key, recorded once) -> ledger entry confirmed and chain intact ->
 *   shop files a tax claim -> government admin approves it -> LGU revokes the test ID, which the shop then sees as
 *   NOT_ACTIVE both by QR code and by card number.
 *
 *   It needs three existing staff accounts, given as environment variables (never as arguments, never committed):
 *     SMOKE_LGU_EMAIL,   SMOKE_LGU_PASSWORD     an LGU_STAFF account
 *     SMOKE_SHOP_EMAIL,  SMOKE_SHOP_PASSWORD    an ESTABLISHMENT account used ONLY for smoke tests
 *     SMOKE_ADMIN_EMAIL, SMOKE_ADMIN_PASSWORD   a GOV_ADMIN account
 *   The shop account should be a dedicated one: filing a claim files ALL of that shop's unclaimed discounts.
 *   --no-claims skips the claim steps.
 *
 * Each full run leaves behind, all marked as smoke data: one citizen account (smoke-<run>@civiccare.test),
 * one REVOKED registration (name "Smoke Test <run>", ID number SMOKE-...), one discount, one approved claim,
 * and two ledger entries (the ledger is append-only by design).
 *
 * A full run logs in 5 times. Logins are rate limited to 10 per minute per address, so leave about a minute
 * between runs from the same machine (a 429 in the output means exactly that).
 *
 * Exit code 0 = every check passed, 1 = something failed, 2 = bad usage. In GitHub Actions the results are also
 * written to the run's summary page. Needs Node 18+ (built-in fetch), no npm packages.
 */

import { randomInt, randomUUID } from "node:crypto";
import { appendFileSync } from "node:fs";

// ---- settings ---------------------------------------------------------------------------------------------

const args = process.argv.slice(2);
const FULL = args.includes("--full");
const CLAIMS = !args.includes("--no-claims");
const BASE = (args.find((a) => !a.startsWith("--")) || process.env.SMOKE_BASE_URL || "http://localhost:8080")
  .replace(/\/+$/, "");
const API = `${BASE}/api/v1`;
const WAKE_TIMEOUT_MS = Number(process.env.SMOKE_WAKE_TIMEOUT_SECONDS || 180) * 1000; // Render free tier sleeps
const LEDGER_TIMEOUT_MS = 30_000;
const RUN = new Date().toISOString().replace(/\D/g, "").slice(0, 14) + "-" + randomInt(1000, 9999);

if (args.includes("--help") || args.includes("-h")) {
  console.log("Usage: node scripts/smoke-test.mjs [baseUrl] [--full] [--no-claims]   (see the comment at the top)");
  process.exit(0);
}

// ---- tiny test runner -------------------------------------------------------------------------------------

const results = [];
let failed = false;

class CheckFailed extends Error {}

function expect(condition, message) {
  if (!condition) throw new CheckFailed(message);
}

/** Runs one named check. A failed check stops the run: later checks depend on earlier ones. */
async function check(name, fn) {
  const started = Date.now();
  try {
    const note = await fn();
    const ms = Date.now() - started;
    results.push({ name, ok: true, ms, note });
    console.log(`  ✓ ${name} (${ms} ms)${note ? ` - ${note}` : ""}`);
  } catch (err) {
    const ms = Date.now() - started;
    const message = err instanceof CheckFailed ? err.message : `${err.name}: ${err.message}`;
    results.push({ name, ok: false, ms, note: message });
    console.log(`  ✗ ${name} (${ms} ms)\n      ${message}`);
    failed = true;
    throw err;
  }
}

function section(title) {
  console.log(`\n${title}`);
  results.push({ section: title });
}

// ---- HTTP helpers -----------------------------------------------------------------------------------------

async function http(method, url, { token, body, headers = {} } = {}) {
  const res = await fetch(url, {
    method,
    redirect: "manual",
    headers: {
      ...(body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(30_000),
  });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { /* not JSON */ }
  return { status: res.status, headers: res.headers, text, json };
}

/** Calls the API and insists on the expected status; on anything else shows the server's own explanation. */
async function call(method, path, expectedStatus, options) {
  const res = await http(method, `${API}${path}`, options);
  const reason = res.json?.detail || res.json?.title || res.text.slice(0, 200);
  expect(res.status === expectedStatus, `${method} ${path}: expected ${expectedStatus}, got ${res.status} (${reason})`);
  return res;
}

async function login(email, password, expectedRole) {
  const res = await call("POST", "/auth/login", 200, { body: { email, password } });
  expect(res.json?.accessToken, "login returned no access token");
  expect(res.json.role === expectedRole, `${email} has role ${res.json.role}, expected ${expectedRole}`);
  return res.json.accessToken;
}

function requireEnv(name) {
  const value = process.env[name];
  if (!value) {
    console.error(`\n--full needs the environment variable ${name} (see the comment at the top of this file).`);
    process.exit(2);
  }
  return value;
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

// ---- read-only checks -------------------------------------------------------------------------------------

async function publicChecks() {
  section("Public checks (read-only)");

  await check("Server is up (health check, waits for a sleeping instance to wake)", async () => {
    const deadline = Date.now() + WAKE_TIMEOUT_MS;
    let last = "no answer";
    while (Date.now() < deadline) {
      try {
        const res = await http("GET", `${BASE}/actuator/health/liveness`);
        if (res.status === 200 && res.json?.status === "UP") return "UP";
        last = `HTTP ${res.status}`;
      } catch (err) {
        last = err.message;
      }
      await sleep(5_000);
    }
    throw new CheckFailed(`not UP after ${WAKE_TIMEOUT_MS / 1000} s (last: ${last})`);
  });

  let indexHtml;
  await check("Website loads", async () => {
    const res = await http("GET", `${BASE}/`);
    expect(res.status === 200, `GET / returned ${res.status}`);
    expect(res.text.includes('id="root"'), "the page has no React root element");
    expect(res.headers.get("x-content-type-options") === "nosniff", "security header X-Content-Type-Options missing");
    indexHtml = res.text;
  });

  await check("Website scripts and styles load", async () => {
    const assets = [...indexHtml.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)].map((m) => m[1]);
    expect(assets.length > 0, "index.html references no /assets files");
    for (const asset of assets) {
      const res = await http("GET", `${BASE}${asset}`);
      expect(res.status === 200, `${asset} returned ${res.status}`);
    }
    return `${assets.length} files`;
  });

  await check("API refuses requests without a valid login (401)", async () => {
    for (const token of [undefined, "not-a-real-token"]) {
      const res = await http("GET", `${API}/me`, { token });
      expect(res.status === 401, `GET /me with ${token ? "a fake" : "no"} token returned ${res.status}`);
      expect((res.headers.get("www-authenticate") || "").startsWith("Bearer"), "no WWW-Authenticate: Bearer header");
    }
  });

  await check("Sensitive server details are not public", async () => {
    for (const path of ["/actuator/env", "/actuator/beans", "/actuator/configprops"]) {
      const res = await http("GET", `${BASE}${path}`);
      expect(res.status === 401 || res.status === 403 || res.status === 404, `${path} returned ${res.status}`);
    }
  });

  await check("Database answers (a wrong login is a clean 401 ProblemDetail, not a 500)", async () => {
    const res = await http("POST", `${API}/auth/login`,
      { body: { email: `nobody-${RUN}@civiccare.test`, password: "not-a-real-password" } });
    expect(res.status === 401, `login with an unknown account returned ${res.status}`);
    expect((res.headers.get("content-type") || "").includes("application/problem+json") && res.json?.title,
      `error is not ProblemDetail JSON (content-type ${res.headers.get("content-type")})`);
  });
}

// ---- full walkthrough (writes synthetic data) -------------------------------------------------------------

/** Read before any check runs, so a missing secret fails at once with a clear message. */
function staffAccounts() {
  return {
    lgu: { email: requireEnv("SMOKE_LGU_EMAIL"), password: requireEnv("SMOKE_LGU_PASSWORD") },
    shop: { email: requireEnv("SMOKE_SHOP_EMAIL"), password: requireEnv("SMOKE_SHOP_PASSWORD") },
    admin: { email: requireEnv("SMOKE_ADMIN_EMAIL"), password: requireEnv("SMOKE_ADMIN_PASSWORD") },
  };
}

async function fullWalkthrough({ lgu, shop, admin }) {
  const citizen = { email: `smoke-${RUN}@civiccare.test`, password: `Smoke-${randomUUID()}` };
  const state = {};

  section(`Citizen (synthetic account smoke-${RUN})`);

  await check("Citizen signs up and logs in", async () => {
    await call("POST", "/auth/signup", 201,
      { body: { email: citizen.email, password: citizen.password, fullName: `Smoke Test ${RUN}` } });
    state.citizenToken = await login(citizen.email, citizen.password, "CITIZEN");
    const me = await call("GET", "/me", 200, { token: state.citizenToken });
    expect(me.json.email === citizen.email, "GET /me returned another account");
  });

  await check("Citizen applies for a Senior Citizen ID", async () => {
    const res = await call("POST", "/registrations", 201, {
      token: state.citizenToken,
      body: {
        recordType: "SC",
        fullName: `Smoke Test ${RUN}`,
        birthDate: "1950-01-01",
        address: "Synthetic smoke-test address, not a real person",
        contactNumber: "09000000000",
        govIdNumber: `SMOKE-${randomInt(1e9, 1e10 - 1)}${randomInt(100, 999)}`,
        lguCode: "QC-OSCA",
      },
    });
    expect(res.json.status === "SUBMITTED", `status is ${res.json.status}`);
    state.registrationId = res.json.id;
  });

  section("LGU staff");

  await check("LGU staff log in and open the application", async () => {
    state.lguToken = await login(lgu.email, lgu.password, "LGU_STAFF");
    const res = await call("GET", `/registrations/${state.registrationId}`, 200, { token: state.lguToken });
    expect(res.json.status === "SUBMITTED", `status is ${res.json.status}`);
  });

  await check("LGU staff approve it and an ID card is issued", async () => {
    const res = await call("POST", `/registrations/${state.registrationId}/approve`, 200, { token: state.lguToken });
    expect(res.json.status === "APPROVED", `status is ${res.json.status}`);
    expect(/^SC-\d{4}-\d{8}$/.test(res.json.idCard?.cardNumber || ""), `card number ${res.json.idCard?.cardNumber}`);
    state.cardNumber = res.json.idCard.cardNumber;
    return state.cardNumber;
  });

  await check("Citizen sees the approved ID and its QR code", async () => {
    const res = await call("GET", "/me/registration", 200, { token: state.citizenToken });
    expect(res.json.status === "APPROVED", `status is ${res.json.status}`);
    expect(res.json.idCard?.cardNumber === state.cardNumber, "the citizen sees a different card number");
    const cards = await call("GET", "/me/id-cards", 200, { token: state.citizenToken });
    const card = cards.json.find((c) => c.registrationId === state.registrationId);
    expect(typeof card?.qrToken === "string" && card.qrToken.length > 50, "no QR code for the approved ID");
    state.qrToken = card.qrToken;
  });

  section("Establishment");

  await check("Shop scans the QR code and sees only the minimum (no name, birth date or address)", async () => {
    state.shopToken = await login(shop.email, shop.password, "ESTABLISHMENT");
    const res = await call("POST", "/id-verifications", 200,
      { token: state.shopToken, body: { qrToken: state.qrToken } });
    expect(res.json.outcome === "VALID", `outcome is ${res.json.outcome}`);
    expect(res.json.seniorAgeConfirmed === true, "senior age not confirmed");
    const allowed = ["outcome", "recordType", "seniorAgeConfirmed", "validUntil"];
    const extra = Object.keys(res.json).filter((k) => !allowed.includes(k));
    expect(extra.length === 0, `the check discloses more than it should: ${extra.join(", ")}`);
  });

  await check("Shop logs a 20% discount on the scanned ID", async () => {
    state.discountKey = randomUUID();
    const res = await call("POST", "/discounts", 201, {
      token: state.shopToken,
      headers: { "Idempotency-Key": state.discountKey },
      body: { qrToken: state.qrToken, category: "MEDICINE", purchaseAmount: 100.0 },
    });
    expect(Number(res.json.discountAmount) === 20, `discount is ${res.json.discountAmount}, expected 20.00`);
    state.discountId = res.json.id;
  });

  await check("Retrying the same discount (same Idempotency-Key) does not log it twice", async () => {
    const res = await call("POST", "/discounts", 201, {
      token: state.shopToken,
      headers: { "Idempotency-Key": state.discountKey },
      body: { qrToken: state.qrToken, category: "MEDICINE", purchaseAmount: 100.0 },
    });
    expect(res.headers.get("idempotent-replayed") === "true", "the retry was not marked Idempotent-Replayed");
    expect(res.json.id === state.discountId, "the retry created a different discount");
  });

  await check("Citizen sees the discount on their own ID", async () => {
    const res = await call("GET", "/me/discounts", 200, { token: state.citizenToken });
    const mine = (res.json.content || []).filter((d) => d.id === state.discountId);
    expect(mine.length === 1, "the discount is not in the citizen's history");
  });

  section("Ledger (hash chain)");

  await check("Approval reaches the ledger (status CONFIRMED)", async () => {
    const deadline = Date.now() + LEDGER_TIMEOUT_MS;
    let status;
    while (Date.now() < deadline) {
      const res = await call("GET", "/me/registration", 200, { token: state.citizenToken });
      status = res.json.ledgerStatus;
      if (status === "CONFIRMED") return status;
      expect(status !== "FAILED", "the ledger write FAILED");
      await sleep(2_000);
    }
    throw new CheckFailed(`ledger status still ${status} after ${LEDGER_TIMEOUT_MS / 1000} s`);
  });

  await check("Government admin logs in and the ledger chain is intact", async () => {
    state.adminToken = await login(admin.email, admin.password, "GOV_ADMIN");
    const res = await call("GET", "/admin/ledger/consistency", 200, { token: state.adminToken });
    expect(res.json.intact === true, `ledger NOT intact: ${res.json.problem}`);
    return `${res.json.entries} entries`;
  });

  if (CLAIMS) {
    section("Tax relief claim");

    await check("Shop files its unclaimed discounts as a claim", async () => {
      const unclaimed = await call("GET", "/tax-claims/unclaimed", 200, { token: state.shopToken });
      expect(unclaimed.json.count >= 1, "the new discount is not listed as unclaimed");
      const res = await call("POST", "/tax-claims", 201, { token: state.shopToken });
      expect(res.json.status === "SUBMITTED", `claim status is ${res.json.status}`);
      expect(res.json.transactionCount === unclaimed.json.count, "the claim does not cover every unclaimed discount");
      state.claimId = res.json.id;
      return `${res.json.transactionCount} discount(s), PHP ${res.json.totalDiscount}`;
    });

    await check("Government admin approves the claim", async () => {
      const res = await call("POST", `/tax-claims/${state.claimId}/approve`, 200, { token: state.adminToken });
      expect(res.json.status === "APPROVED", `claim status is ${res.json.status}`);
    });
  }

  await check("Government overview loads (totals only)", async () => {
    await call("GET", "/admin/overview", 200, { token: state.adminToken });
  });

  section("Clean up");

  await check("LGU staff revoke the test ID, and the shop now sees it as NOT_ACTIVE", async () => {
    const res = await call("POST", `/registrations/${state.registrationId}/revoke`, 200,
      { token: state.lguToken, body: { reason: `Automated smoke test ${RUN} - synthetic record` } });
    expect(res.json.status === "REVOKED", `status is ${res.json.status}`);
    const byQr = await call("POST", "/id-verifications", 200,
      { token: state.shopToken, body: { qrToken: state.qrToken } });
    expect(byQr.json.outcome === "NOT_ACTIVE", `a revoked ID's QR code checks as ${byQr.json.outcome}`);
    const byNumber = await call("POST", "/id-verifications", 200,
      { token: state.shopToken, body: { cardNumber: state.cardNumber } });
    expect(byNumber.json.outcome === "NOT_ACTIVE", `a revoked ID's card number checks as ${byNumber.json.outcome}`);
  });
}

// ---- report -----------------------------------------------------------------------------------------------

function writeGithubSummary() {
  const file = process.env.GITHUB_STEP_SUMMARY;
  if (!file) return;
  const passed = results.filter((r) => r.ok).length;
  const total = results.filter((r) => "ok" in r).length;
  const lines = [
    `## Smoke test ${failed ? "❌ failed" : "✅ passed"}`,
    "",
    `**${BASE}** · ${FULL ? "full role walkthrough" : "read-only"} · run \`${RUN}\` · ${passed}/${total} checks passed`,
    "",
    "| | Check | Time | Note |",
    "|---|---|---:|---|",
  ];
  for (const r of results) {
    if (r.section) lines.push(`| | **${r.section}** | | |`);
    else lines.push(`| ${r.ok ? "✅" : "❌"} | ${r.name} | ${r.ms} ms | ${(r.note || "").replace(/\|/g, "\\|")} |`);
  }
  appendFileSync(file, lines.join("\n") + "\n");
}

const staff = FULL ? staffAccounts() : null;
console.log(`CivicCareID PH smoke test - ${BASE} - ${FULL ? "full walkthrough" : "read-only"} - run ${RUN}`);
try {
  await publicChecks();
  if (FULL) await fullWalkthrough(staff);
} catch {
  // already reported by check(); the remaining checks depend on the one that failed
}
const passed = results.filter((r) => r.ok).length;
const total = results.filter((r) => "ok" in r).length;
console.log(`\n${failed ? "FAILED" : "PASSED"}: ${passed}/${total} checks passed`);
writeGithubSummary();
process.exit(failed ? 1 : 0);
