package ph.civiccare.domain.discount;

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
import ph.civiccare.domain.common.Require;
import ph.civiccare.domain.registration.RecordType;

/** One discount given by an establishment to a verified ID. Holds no personal data about the cardholder. */
@Entity
@Table(name = "discount_transactions")
public class DiscountTransaction {

    @Id
    private UUID id;

    @Column(name = "id_card_id", nullable = false)
    private UUID idCardId;

    @Column(name = "establishment_id", nullable = false)
    private UUID establishmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "record_type", nullable = false)
    private RecordType recordType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DiscountCategory category;

    @Column(name = "purchase_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal purchaseAmount;

    @Column(name = "discount_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** The tax claim this discount was filed under, or null while it is still unclaimed. */
    @Column(name = "claim_id")
    private UUID claimId;

    /** Client-supplied key that makes logging this discount safe to retry. Null on rows logged before keys existed. */
    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Version
    private Long version;

    protected DiscountTransaction() {
    }

    DiscountTransaction(UUID idCardId, UUID establishmentId, RecordType recordType, DiscountCategory category,
                        BigDecimal purchaseAmount, BigDecimal discountAmount, Instant createdAt,
                        String idempotencyKey) {
        this.id = UUID.randomUUID();
        this.idempotencyKey = Require.notBlank(idempotencyKey, "idempotencyKey");
        this.idCardId = Require.notNull(idCardId, "idCardId");
        this.establishmentId = Require.notNull(establishmentId, "establishmentId");
        this.recordType = Require.notNull(recordType, "recordType");
        this.category = Require.notNull(category, "category");
        this.purchaseAmount = Require.notNull(purchaseAmount, "purchaseAmount");
        this.discountAmount = Require.notNull(discountAmount, "discountAmount");
        this.createdAt = Require.notNull(createdAt, "createdAt");
    }

    public UUID id() {
        return id;
    }

    public UUID idCardId() {
        return idCardId;
    }

    public UUID establishmentId() {
        return establishmentId;
    }

    public RecordType recordType() {
        return recordType;
    }

    public DiscountCategory category() {
        return category;
    }

    public BigDecimal purchaseAmount() {
        return purchaseAmount;
    }

    public BigDecimal discountAmount() {
        return discountAmount;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public UUID claimId() {
        return claimId;
    }

    public String idempotencyKey() {
        return idempotencyKey;
    }

    /** True when a repeated request (same key) asks for exactly this discount again. */
    boolean sameRequestAs(UUID otherIdCardId, DiscountCategory otherCategory, BigDecimal otherPurchase) {
        return idCardId.equals(otherIdCardId) && category == otherCategory
                && purchaseAmount.compareTo(otherPurchase) == 0;
    }

    public void fileUnder(UUID claim) {
        if (this.claimId != null) {
            throw new IllegalStateException("Discount is already part of a claim");
        }
        this.claimId = Require.notNull(claim, "claim");
    }

    public void release() {
        this.claimId = null;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof DiscountTransaction other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "DiscountTransaction[id=" + id + ", category=" + category + "]";
    }
}
