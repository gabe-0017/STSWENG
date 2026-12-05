package ph.civiccare.web.discount;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import ph.civiccare.domain.discount.DiscountCategory;
import ph.civiccare.domain.discount.DiscountService.CitizenDiscount;
import ph.civiccare.domain.discount.DiscountSummary;
import ph.civiccare.domain.discount.DiscountTransaction;
import ph.civiccare.domain.discount.IdReference;
import ph.civiccare.domain.discount.VerificationOutcome;
import ph.civiccare.domain.discount.VerificationResult;
import ph.civiccare.domain.registration.RecordType;

/** Request and response bodies for ID checks and discounts. */
public final class DiscountDtos {

    private DiscountDtos() {
    }

    /** Either qrToken (the scanned QR code) or cardNumber (typed by hand), not both. */
    public record VerifyIdRequest(@Size(max = 30) String cardNumber, @Size(max = 1000) String qrToken) {

        IdReference id() {
            return new IdReference(cardNumber, qrToken);
        }
    }

    /** Deliberately small: no name, birth date, address or disability. */
    public record VerificationResponse(
            VerificationOutcome outcome, RecordType recordType, Boolean seniorAgeConfirmed, LocalDate validUntil) {

        static VerificationResponse from(VerificationResult r) {
            return new VerificationResponse(r.outcome(), r.recordType(), r.seniorAgeConfirmed(), r.validUntil());
        }
    }

    /** The ID is given the same way as for a check: qrToken (scanned) or cardNumber (typed), not both. */
    public record LogDiscountRequest(
            @Size(max = 30) String cardNumber,
            @Size(max = 1000) String qrToken,
            @NotNull DiscountCategory category,
            @NotNull @DecimalMin("0.01") @Digits(integer = 9, fraction = 2) BigDecimal purchaseAmount) {

        IdReference id() {
            return new IdReference(cardNumber, qrToken);
        }
    }

    public record DiscountView(
            UUID id, RecordType recordType, DiscountCategory category,
            BigDecimal purchaseAmount, BigDecimal discountAmount, Instant createdAt) {

        static DiscountView from(DiscountTransaction t) {
            return new DiscountView(t.id(), t.recordType(), t.category(),
                    t.purchaseAmount(), t.discountAmount(), t.createdAt());
        }
    }

    public record DiscountSummaryView(long totalTransactions, long transactionsToday, BigDecimal totalDiscountGiven) {

        static DiscountSummaryView from(DiscountSummary s) {
            return new DiscountSummaryView(s.totalTransactions(), s.transactionsToday(), s.totalDiscountGiven());
        }
    }

    /** What a citizen sees about a discount on their ID. */
    public record CitizenDiscountView(
            UUID id, RecordType recordType, DiscountCategory category, BigDecimal purchaseAmount,
            BigDecimal discountAmount, Instant createdAt, String establishmentName) {

        static CitizenDiscountView from(CitizenDiscount d) {
            var t = d.transaction();
            return new CitizenDiscountView(t.id(), t.recordType(), t.category(), t.purchaseAmount(),
                    t.discountAmount(), t.createdAt(), d.establishmentName());
        }
    }

    public record CitizenSavingsView(BigDecimal totalSaved) {
    }
}
