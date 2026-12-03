package ph.civiccare.domain.discount;

/** Result of checking an ID at the counter. Only VALID IDs qualify for a discount. */
public enum VerificationOutcome {
    VALID,
    EXPIRED,
    /** The ID exists but its registration is not active (for example revoked). */
    NOT_ACTIVE,
    NOT_FOUND
}
