package ph.civiccare.domain.claim;

/** SUBMITTED -> APPROVED or REJECTED. A rejected claim releases its discounts so they can be filed again. */
public enum ClaimStatus {
    SUBMITTED,
    APPROVED,
    REJECTED
}
