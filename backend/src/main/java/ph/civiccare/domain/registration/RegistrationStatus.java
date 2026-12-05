package ph.civiccare.domain.registration;

/**
 * SUBMITTED -> APPROVED -> (AMENDED) -> EXPIRED | REVOKED, or SUBMITTED -> REJECTED.
 * EXPIRED is set by the daily expiry job once the card's validity date has passed. AMENDED is reserved for later.
 */
public enum RegistrationStatus {
    SUBMITTED,
    APPROVED,
    AMENDED,
    REJECTED,
    REVOKED,
    EXPIRED;

    /** An approved ID that still counts as valid (before expiry-date checks). */
    public boolean isActive() {
        return this == APPROVED || this == AMENDED;
    }
}
