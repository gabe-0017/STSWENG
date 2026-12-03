package ph.civiccare.domain.discount;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.domain.account.UserAccount;
import ph.civiccare.domain.account.UserAccountRepository;
import ph.civiccare.domain.audit.AuditAction;
import ph.civiccare.domain.audit.AuditTrail;
import ph.civiccare.domain.common.Require;
import ph.civiccare.domain.registration.NotEligibleException;
import ph.civiccare.domain.registration.RegistrationService;

/**
 * Records discounts given to verified IDs. The ID is checked again on the server here, so a request
 * cannot claim a discount for an ID that was never verified. Prototype rule: a flat 20% of the purchase.
 */
@Service
public class DiscountService {

    static final BigDecimal DISCOUNT_RATE = new BigDecimal("0.20");
    static final BigDecimal MAX_PURCHASE = new BigDecimal("1000000.00");

    private final IdVerificationService verification;
    private final DiscountTransactionRepository transactions;
    private final UserAccountRepository accounts;
    private final AuditTrail audit;
    private final Clock clock;

    public DiscountService(IdVerificationService verification, DiscountTransactionRepository transactions,
                           UserAccountRepository accounts, AuditTrail audit, Clock clock) {
        this.verification = verification;
        this.transactions = transactions;
        this.accounts = accounts;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public DiscountTransaction log(UUID establishmentId, String cardNumber, DiscountCategory category,
                                   BigDecimal purchaseAmount) {
        Require.notNull(category, "category");
        Require.notNull(purchaseAmount, "purchaseAmount");
        if (purchaseAmount.signum() <= 0) {
            throw new IllegalArgumentException("Purchase amount must be greater than zero");
        }
        if (purchaseAmount.compareTo(MAX_PURCHASE) > 0) {
            throw new IllegalArgumentException("Purchase amount is too large");
        }

        IdVerificationService.Lookup lookup = verification.lookup(cardNumber);
        if (lookup.result().outcome() != VerificationOutcome.VALID) {
            throw new NotEligibleException("This ID is not valid for a discount");
        }

        BigDecimal purchase = purchaseAmount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal discount = purchase.multiply(DISCOUNT_RATE).setScale(2, RoundingMode.HALF_UP);
        DiscountTransaction saved = transactions.save(new DiscountTransaction(
                lookup.cardId(), establishmentId, lookup.result().recordType(), category,
                purchase, discount, clock.instant()));
        audit.record(establishmentId, AuditAction.DISCOUNT_LOGGED, saved.id(), category.name());
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<DiscountTransaction> list(UUID establishmentId, Pageable pageable) {
        return transactions.findByEstablishmentId(establishmentId, pageable);
    }

    /** A discount on a citizen's own ID, with the name of the establishment that gave it. */
    public record CitizenDiscount(DiscountTransaction transaction, String establishmentName) {
    }

    /** The citizen's own discounts, so they can spot an entry they do not recognise. */
    @Transactional(readOnly = true)
    public Page<CitizenDiscount> listForCitizen(UUID accountId, Pageable pageable) {
        Page<DiscountTransaction> page = transactions.findForCitizen(accountId, pageable);
        Map<UUID, String> names = accounts
                .findAllById(page.getContent().stream().map(DiscountTransaction::establishmentId).distinct().toList())
                .stream().collect(Collectors.toMap(UserAccount::id, UserAccount::fullName));
        List<CitizenDiscount> rows = page.getContent().stream()
                .map(t -> new CitizenDiscount(t, names.getOrDefault(t.establishmentId(), "Establishment")))
                .toList();
        return new PageImpl<>(rows, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public BigDecimal totalSavedForCitizen(UUID accountId) {
        BigDecimal total = transactions.totalSavedForCitizen(accountId);
        return total == null ? BigDecimal.ZERO.setScale(2) : total;
    }

    @Transactional(readOnly = true)
    public DiscountSummary summary(UUID establishmentId) {
        LocalDate today = LocalDate.now(clock.withZone(RegistrationService.PH_ZONE));
        Instant startOfToday = today.atStartOfDay(RegistrationService.PH_ZONE).toInstant();
        BigDecimal total = transactions.totalDiscountGiven(establishmentId);
        return new DiscountSummary(
                transactions.countByEstablishmentId(establishmentId),
                transactions.countByEstablishmentIdAndCreatedAtGreaterThanEqual(establishmentId, startOfToday),
                total == null ? BigDecimal.ZERO.setScale(2) : total);
    }
}
