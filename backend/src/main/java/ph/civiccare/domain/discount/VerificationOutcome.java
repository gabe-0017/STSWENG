package ph.civiccare.domain.discount;

/** Result of checking an ID at the counter. Only VALID IDs qualify for a discount. */
public enum VerificationOutcome {
    VALID,
    EXPIRED,
    /** The ID exists but its registration is not active (for example revoked). */
    NOT_ACTIVE,
    NOT_FOUND,
    /** A scanned QR code that this system did not issue, or that was altered: treat the card as fake. */
    NOT_GENUINE
}
