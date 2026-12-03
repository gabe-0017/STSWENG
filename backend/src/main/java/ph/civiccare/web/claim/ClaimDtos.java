package ph.civiccare.web.claim;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import ph.civiccare.domain.claim.ClaimStatus;
import ph.civiccare.domain.claim.TaxClaim;
import ph.civiccare.domain.claim.TaxClaimService.ClaimWithShop;
import ph.civiccare.domain.claim.TaxClaimService.Unclaimed;

/** Response bodies for /api/v1/tax-claims. */
public final class ClaimDtos {

    private ClaimDtos() {
    }

    public record ClaimView(
            UUID id, String establishmentName, ClaimStatus status, int transactionCount,
            BigDecimal totalDiscount, Instant submittedAt, Instant reviewedAt, String reason) {

        static ClaimView from(ClaimWithShop row) {
            TaxClaim c = row.claim();
            return new ClaimView(c.id(), row.establishmentName(), c.status(), c.transactionCount(),
                    c.totalDiscount(), c.submittedAt(), c.reviewedAt(), c.reason());
        }
    }

    public record UnclaimedView(long count, BigDecimal totalDiscount) {

        static UnclaimedView from(Unclaimed u) {
            return new UnclaimedView(u.count(), u.totalDiscount());
        }
    }
}
