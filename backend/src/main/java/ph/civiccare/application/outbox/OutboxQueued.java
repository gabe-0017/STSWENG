package ph.civiccare.application.outbox;

/** Published when a write is queued; once the transaction commits, the ledger processor runs. */
public record OutboxQueued() {
}
