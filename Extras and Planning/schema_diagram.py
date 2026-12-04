"""Draws the CivicCareID PH database schema (migrations 001-010) as a PNG.

Usage (from the repo root): python "Extras and Planning/schema_diagram.py" "Extras and Planning/database-schema.png"
Needs matplotlib. Update TABLES / FKS below when a new migration changes the schema.
"""
import sys

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import FancyBboxPatch, Rectangle

OUT = sys.argv[1]

W = 8.6          # table width
HDR = 0.85       # header height
ROW = 0.55       # row height

ORIG = "#1f4e79"     # header colour, migrations 001-004
NEW = "#2e7d32"      # header colour, migrations 005-009
FK_COL = "#c62828"
LOGICAL = "#888888"

# name: (x, top_y, is_new, [(column, type, key)])
TABLES = {
    "users": (1, 27, False, [
        ("id", "uuid", "PK"), ("email", "varchar(254)", "UQ"), ("password_hash", "varchar(100)", ""),
        ("full_name", "varchar(200)", ""), ("role", "varchar(30)", ""), ("enabled", "boolean", ""),
        ("created_at", "timestamptz", ""), ("version", "bigint", "")]),
    "password_reset_tokens": (1, 20.5, True, [
        ("id", "uuid", "PK"), ("user_id", "uuid", "FK"), ("token_hash", "varchar(64)", "UQ"),
        ("expires_at", "timestamptz", ""), ("used_at", "timestamptz", ""),
        ("created_at", "timestamptz", ""), ("version", "bigint", "")]),
    "access_requests": (1, 14.5, True, [
        ("id", "uuid", "PK"), ("email", "varchar(254)", ""), ("password_hash", "varchar(100)", ""),
        ("full_name", "varchar(200)", ""), ("role", "varchar(20)", ""), ("details", "varchar(300)", ""),
        ("status", "varchar(20)", ""), ("reason", "varchar(500)", ""), ("reviewed_by", "uuid", "~"),
        ("reviewed_at", "timestamptz", ""), ("created_at", "timestamptz", ""), ("version", "bigint", "")]),
    "citizens": (11.5, 27, False, [
        ("id", "uuid", "PK"), ("user_id", "uuid", "FK UQ"), ("full_name", "varchar(200)", ""),
        ("birth_date", "date", ""), ("address", "varchar(500)", ""), ("contact_number", "varchar(30)", ""),
        ("id_hmac", "varchar(64)", "UQ"), ("created_at", "timestamptz", ""), ("version", "bigint", "")]),
    "registrations": (11.5, 20, False, [
        ("id", "uuid", "PK"), ("citizen_id", "uuid", "FK"), ("record_type", "varchar(10)", ""),
        ("status", "varchar(20)", ""), ("disability_classification", "varchar(30)", ""),
        ("lgu_code", "varchar(20)", ""), ("submitted_at", "timestamptz", ""), ("reviewed_at", "timestamptz", ""),
        ("reviewed_by", "uuid", "FK"), ("reason", "varchar(500)", ""), ("version", "bigint", "")]),
    "id_cards": (22, 27, False, [
        ("id", "uuid", "PK"), ("registration_id", "uuid", "FK UQ"), ("card_number", "varchar(30)", "UQ"),
        ("issued_at", "timestamptz", ""), ("valid_until", "date", ""), ("version", "bigint", "")]),
    "chain_outbox": (22, 21.8, False, [
        ("id", "uuid", "PK"), ("registration_id", "uuid", "FK"), ("operation", "varchar(20)", ""),
        ("payload", "text", ""), ("status", "varchar(20)", ""), ("attempts", "int", ""),
        ("last_error", "text", ""), ("tx_hash", "varchar(80)", ""), ("created_at", "timestamptz", ""),
        ("next_attempt_at", "timestamptz", ""), ("version", "bigint", "")]),
    "ledger_entries": (22, 13.8, True, [
        ("seq", "bigint", "PK"), ("outbox_id", "uuid", "UQ ~"), ("registration_id", "uuid", "~"),
        ("operation", "varchar(20)", ""), ("payload", "text", ""), ("prev_hash", "varchar(64)", "UQ"),
        ("entry_hash", "varchar(64)", "UQ"), ("created_at", "timestamptz", "")]),
    "discount_transactions": (32.5, 27, True, [
        ("id", "uuid", "PK"), ("id_card_id", "uuid", "FK"), ("establishment_id", "uuid", "FK"),
        ("record_type", "varchar(10)", ""), ("category", "varchar(30)", ""),
        ("purchase_amount", "numeric(12,2)", ""), ("discount_amount", "numeric(12,2)", ""),
        ("created_at", "timestamptz", ""), ("version", "bigint", ""), ("claim_id", "uuid", "FK"),
        ("idempotency_key", "varchar(100)", "UQ*")]),
    "tax_claims": (32.5, 19.6, True, [
        ("id", "uuid", "PK"), ("establishment_id", "uuid", "FK"), ("status", "varchar(20)", ""),
        ("transaction_count", "int", ""), ("total_discount", "numeric(14,2)", ""),
        ("submitted_at", "timestamptz", ""), ("reviewed_at", "timestamptz", ""), ("reviewed_by", "uuid", "FK"),
        ("reason", "varchar(500)", ""), ("version", "bigint", "")]),
    "audit_log": (32.5, 12.2, False, [
        ("id", "uuid", "PK"), ("actor_id", "uuid", "~"), ("action", "varchar(40)", ""),
        ("target_id", "uuid", "~"), ("details", "varchar(500)", ""), ("created_at", "timestamptz", ""),
        ("version", "bigint", "")]),
}

MIGRATION = {
    "users": "001", "citizens": "002", "registrations": "002", "id_cards": "002",
    "chain_outbox": "003", "audit_log": "003", "discount_transactions": "005, 006, 010",
    "tax_claims": "006", "password_reset_tokens": "007", "ledger_entries": "008", "access_requests": "009",
}

# child table, child column, parent table
FKS = [
    ("citizens", "user_id", "users"),
    ("registrations", "citizen_id", "citizens"),
    ("registrations", "reviewed_by", "users"),
    ("id_cards", "registration_id", "registrations"),
    ("chain_outbox", "registration_id", "registrations"),
    ("password_reset_tokens", "user_id", "users"),
    ("discount_transactions", "id_card_id", "id_cards"),
    ("discount_transactions", "establishment_id", "users"),
    ("discount_transactions", "claim_id", "tax_claims"),
    ("tax_claims", "establishment_id", "users"),
    ("tax_claims", "reviewed_by", "users"),
]
# references without a database foreign key (drawn dashed)
LOGICAL_REFS = [
    ("ledger_entries", "outbox_id", "chain_outbox"),
]


def row_y(table, column):
    x, top, _, cols = TABLES[table]
    idx = [c[0] for c in cols].index(column)
    return top - HDR - ROW * idx - ROW / 2


def bottom(table):
    x, top, _, cols = TABLES[table]
    return top - HDR - ROW * len(cols)


fig, ax = plt.subplots(figsize=(21.5, 16))
ax.set_xlim(0, 43)
ax.set_ylim(0, 32)
ax.axis("off")
fig.patch.set_facecolor("white")

ax.text(21.5, 31.2, "CivicCareID PH - Database Schema (Liquibase migrations 001-010)",
        ha="center", va="center", fontsize=20, fontweight="bold", color="#222")
ax.text(21.5, 30.5,
        "PostgreSQL (Neon staging) · every table has row-level security enabled · drawn from main as of 2026-12-04",
        ha="center", va="center", fontsize=12, color="#555")

# --- tables -----------------------------------------------------------------
for name, (x, top, is_new, cols) in TABLES.items():
    h = HDR + ROW * len(cols)
    ax.add_patch(Rectangle((x, top - h), W, h, facecolor="white", edgecolor="#333", lw=1.4, zorder=5))
    ax.add_patch(Rectangle((x, top - HDR), W, HDR, facecolor=NEW if is_new else ORIG,
                           edgecolor="#333", lw=1.4, zorder=6))
    ax.text(x + 0.25, top - HDR / 2, name, color="white", fontsize=12.5, fontweight="bold",
            va="center", zorder=7)
    ax.text(x + W - 0.2, top - HDR / 2, MIGRATION[name], color="#e8f0e8", fontsize=8.5,
            va="center", ha="right", zorder=7)
    for i, (col, typ, key) in enumerate(cols):
        y = top - HDR - ROW * i
        if i % 2 == 1:
            ax.add_patch(Rectangle((x, y - ROW), W, ROW, facecolor="#f3f5f8", edgecolor="none", zorder=5.5))
        highlight = name == "registrations" and col == "disability_classification"
        if highlight:
            ax.add_patch(Rectangle((x, y - ROW), W, ROW, facecolor="#fff3c4", edgecolor="none", zorder=5.6))
        kcolor = {"PK": "#b8860b", "FK": FK_COL}.get(key.split()[0] if key else "", "#555")
        if key.startswith("~") or key.endswith("~"):
            kcolor = LOGICAL
        ax.text(x + 0.2, y - ROW / 2, key, fontsize=8, color=kcolor, fontweight="bold", va="center", zorder=7)
        ax.text(x + 1.35, y - ROW / 2, col, fontsize=10, va="center", zorder=7,
                fontweight="bold" if key.startswith("PK") else "normal")
        ax.text(x + W - 0.2, y - ROW / 2, typ, fontsize=8.5, color="#666", va="center", ha="right", zorder=7)


# --- relationship lines (orthogonal, drawn under the tables) -----------------
def draw_path(points, color, dashed=False):
    xs, ys = zip(*points)
    ax.plot(xs, ys, color=color, lw=1.5, ls=(0, (4, 3)) if dashed else "-", zorder=2,
            solid_joinstyle="miter")
    (x1, y1), (x2, y2) = points[-2], points[-1]
    ax.annotate("", xy=(x2, y2), xytext=(x1, y1),
                arrowprops=dict(arrowstyle="-|>", color=color, lw=1.5, mutation_scale=14), zorder=3)


top_lane = [28.0]   # y of the next free lane above the tables
gutter_used = {}    # x of a gutter -> how many lines already use it


def gutter_x(base, direction):
    n = gutter_used.get(base, 0)
    gutter_used[base] = n + 1
    return base + direction * 0.28 * n


def route(child, col, parent, color, dashed=False):
    cx, _, _, _ = TABLES[child]
    px, _, _, _ = TABLES[parent]
    y0 = row_y(child, col)
    y1 = row_y(parent, TABLES[parent][3][0][0])  # parent's primary key row
    if cx == px:  # same column: loop round the right-hand side
        gx = gutter_x(cx + W + 0.45, +1)
        pts = [(cx + W, y0), (gx, y0), (gx, y1), (cx + W, y1)]
    elif cx - px < W + 3:  # neighbouring column: use the gutter between them
        gx = gutter_x(px + W + 0.5, +1)
        pts = [(cx, y0), (gx, y0), (gx, y1), (px + W, y1)]
    else:  # far away: up the child's left gutter, along a top lane, down the parent's right gutter
        lane = top_lane[0]
        top_lane[0] += 0.32
        g1 = gutter_x(cx - 0.5, -1)
        g2 = gutter_x(px + W + 0.5, +1)
        pts = [(cx, y0), (g1, y0), (g1, lane), (g2, lane), (g2, y1), (px + W, y1)]
    draw_path(pts, color, dashed)


PALETTE = ["#c62828", "#6a1b9a", "#1565c0", "#00838f", "#ef6c00", "#2e7d32",
           "#ad1457", "#4e342e", "#283593", "#9e9d24", "#d84315"]
for i, (child, col, parent) in enumerate(FKS):
    route(child, col, parent, PALETTE[i % len(PALETTE)])
for child, col, parent in LOGICAL_REFS:
    route(child, col, parent, LOGICAL, dashed=True)

# --- legend -----------------------------------------------------------------
lx, ly = 22, 7.3
ax.add_patch(FancyBboxPatch((lx, ly - 2.3), 8.6, 2.6, boxstyle="round,pad=0.15",
                            facecolor="#fafafa", edgecolor="#bbb", zorder=4))
ax.add_patch(Rectangle((lx + 0.2, ly - 0.25), 0.7, 0.35, facecolor=ORIG, zorder=5))
ax.text(lx + 1.1, ly - 0.08, "Migrations 001-004 (registry core)", fontsize=9.5, va="center", zorder=5)
ax.add_patch(Rectangle((lx + 0.2, ly - 0.85), 0.7, 0.35, facecolor=NEW, zorder=5))
ax.text(lx + 1.1, ly - 0.68, "Migrations 005-010 (added Dec 2-4)", fontsize=9.5, va="center", zorder=5)
ax.plot([lx + 0.2, lx + 0.9], [ly - 1.28] * 2, color=FK_COL, lw=1.5, zorder=5)
ax.text(lx + 1.1, ly - 1.28, "Foreign key (arrow points to parent)", fontsize=9.5, va="center", zorder=5)
ax.plot([lx + 0.2, lx + 0.9], [ly - 1.85] * 2, color=LOGICAL, lw=1.5, ls=(0, (4, 3)), zorder=5)
ax.text(lx + 1.1, ly - 1.85, "~ Reference without a database FK", fontsize=9.5, va="center", zorder=5)

# --- notes ------------------------------------------------------------------
notes = [
    "registrations: CHECK - PWD rows must have disability_classification, SC rows must not (highlighted). "
    "It is shown only to the registrant and LGU staff.",
    "registrations: UNIQUE (citizen_id, record_type) WHERE status IN (SUBMITTED, APPROVED, AMENDED) "
    "- one open SC and one open PWD per person.",
    "citizens.id_hmac = HMAC-SHA256 of the normalized government ID number (never the raw number); "
    "it detects duplicates nationwide.",
    "ledger_entries: append-only hash chain (Option A). Each entry_hash covers prev_hash, "
    "so any edit or deletion breaks the chain.",
    "Rows reach ledger_entries from chain_outbox (outbox pattern). "
    "password_reset_tokens stores only a SHA-256 hash of each link.",
    "access_requests become real users rows when a GOV_ADMIN approves them. "
    "audit_log.actor_id / target_id point at users / ID cards / registrations.",
    "discount_transactions: UQ* = UNIQUE (establishment_id, idempotency_key), so a retried request is never logged twice. "
    "Every entity table has a version column.",
]
ax.add_patch(FancyBboxPatch((11.5, 0.45), 30, 4.05, boxstyle="round,pad=0.15",
                            facecolor="#fffdf3", edgecolor="#d6c98c", zorder=4))
ax.text(11.75, 4.25, "Notes", fontsize=11, fontweight="bold", va="center", zorder=5)
for i, n in enumerate(notes):
    ax.text(11.75, 3.75 - i * 0.5, "• " + n, fontsize=9.2, va="center", zorder=5, color="#333")

fig.savefig(OUT, dpi=140, bbox_inches="tight", facecolor="white")
print("saved", OUT)
