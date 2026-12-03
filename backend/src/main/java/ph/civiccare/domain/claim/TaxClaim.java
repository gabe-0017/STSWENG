package ph.civiccare.domain.claim;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import ph.civiccare.domain.common.ConflictException;
import ph.civiccare.domain.common.Require;

/** A tax-relief claim for a batch of an establishment's discounts. */
@Entity
@Table(name = "tax_claims")
public class TaxClaim {

    private static final int MAX_REASON = 500;

    @Id
    private UUID id;

    @Column(name = "establishment_id", nullable = false)
    private UUID establishmentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClaimStatus status;

    @Column(name = "transaction_count", nullable = false)
    private int transactionCount;

    @Column(name = "total_discount", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalDiscount;

    @Column(name = "submitted_at", nullable = false)
    private Instant submittedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column
    private String reason;

    @Version
    private Long version;

    protected TaxClaim() {
    }

    private TaxClaim(UUID establishmentId, int transactionCount, BigDecimal totalDiscount, Instant submittedAt) {
        this.id = UUID.randomUUID();
        this.establishmentId = Require.notNull(establishmentId, "establishmentId");
        if (transactionCount <= 0) {
            throw new IllegalArgumentException("A claim needs at least one discount");
        }
        this.transactionCount = transactionCount;
        this.totalDiscount = Require.notNull(totalDiscount, "totalDiscount");
        this.submittedAt = Require.notNull(submittedAt, "submittedAt");
        this.status = ClaimStatus.SUBMITTED;
    }

    public static TaxClaim submit(UUID establishmentId, int transactionCount, BigDecimal totalDiscount,
                                  Instant now) {
        return new TaxClaim(establishmentId, transactionCount, totalDiscount, now);
    }

    public void approve(UUID reviewerId, Instant now) {
        requireSubmitted();
        markReviewed(ClaimStatus.APPROVED, reviewerId, null, now);
    }

    public void reject(UUID reviewerId, String why, Instant now) {
        requireSubmitted();
        String cleaned = Require.maxLength(Require.notBlank(why, "reason"), MAX_REASON, "reason");
        markReviewed(ClaimStatus.REJECTED, reviewerId, cleaned, now);
    }

    private void requireSubmitted() {
        if (status != ClaimStatus.SUBMITTED) {
            throw new ConflictException("Only submitted claims can be reviewed (this one is " + status + ")");
        }
    }

    private void markReviewed(ClaimStatus newStatus, UUID reviewerId, String newReason, Instant now) {
        this.reviewedBy = Require.notNull(reviewerId, "reviewerId");
        this.reviewedAt = Require.notNull(now, "now");
        this.reason = newReason;
        this.status = newStatus;
    }

    public UUID id() {
        return id;
    }

    public UUID establishmentId() {
        return establishmentId;
    }

    public ClaimStatus status() {
        return status;
    }

    public int transactionCount() {
        return transactionCount;
    }

    public BigDecimal totalDiscount() {
        return totalDiscount;
    }

    public Instant submittedAt() {
        return submittedAt;
    }

    public Instant reviewedAt() {
        return reviewedAt;
    }

    public String reason() {
        return reason;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof TaxClaim other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "TaxClaim[id=" + id + ", status=" + status + "]";
    }
}
