package ph.civiccare.domain.stats;

import java.math.BigDecimal;

/** System-wide totals for the government overview. Counts only, no personal data. */
public record RegistryStats(
        long pendingRegistrations,
        long activeSeniorIds,
        long activePwdIds,
        long rejectedRegistrations,
        long revokedRegistrations,
        long establishments,
        long discountsLogged,
        BigDecimal totalDiscountGiven,
        long claimsAwaitingReview,
        long claimsApproved,
        BigDecimal approvedClaimsTotal) {
}
