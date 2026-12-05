package ph.civiccare.application.outbox;

/** What a ledger entry records. Named after the matching smart-contract functions, should Option B be built. */
public enum OutboxOperation {
    REGISTER,
    REVOKE,
    EXPIRE
}
