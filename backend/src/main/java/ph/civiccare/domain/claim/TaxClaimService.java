package ph.civiccare.domain.claim;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import ph.civiccare.domain.common.NotFoundException;
import ph.civiccare.domain.discount.DiscountTransaction;
import ph.civiccare.domain.discount.DiscountTransactionRepository;
import ph.civiccare.domain.registration.NotEligibleException;

/**
 * Tax-relief claims. An establishment files all of its not-yet-claimed discounts as one claim;
 * a government admin approves or rejects it. Rejecting releases the discounts for a new claim.
 */
@Service
public class TaxClaimService {

    private final TaxClaimRepository claims;
    private final DiscountTransactionRepository discounts;
    private final UserAccountRepository accounts;
    private final AuditTrail audit;
    private final Clock clock;

    public TaxClaimService(TaxClaimRepository claims, DiscountTransactionRepository discounts,
                           UserAccountRepository accounts, AuditTrail audit, Clock clock) {
        this.claims = claims;
        this.discounts = discounts;
        this.accounts = accounts;
        this.audit = audit;
        this.clock = clock;
    }

    /** A claim together with the establishment's name, for display. */
    public record ClaimWithShop(TaxClaim claim, String establishmentName) {
    }

    /** Discounts that are not part of any claim yet. */
    public record Unclaimed(long count, BigDecimal totalDiscount) {
    }

    @Transactional(readOnly = true)
    public Unclaimed unclaimed(UUID establishmentId) {
        List<DiscountTransaction> open = discounts.findByEstablishmentIdAndClaimIdIsNull(establishmentId);
        return new Unclaimed(open.size(), total(open));
    }

    @Transactional
    public ClaimWithShop submit(UUID establishmentId) {
        List<DiscountTransaction> open = discounts.findByEstablishmentIdAndClaimIdIsNull(establishmentId);
        if (open.isEmpty()) {
            throw new NotEligibleException("There are no unclaimed discounts to file");
        }
        TaxClaim claim = claims.save(TaxClaim.submit(establishmentId, open.size(), total(open), clock.instant()));
        open.forEach(t -> t.fileUnder(claim.id()));
        audit.record(establishmentId, AuditAction.CLAIM_SUBMITTED, claim.id(), open.size() + " discounts");
        return withShop(claim);
    }

    @Transactional
    public ClaimWithShop approve(UUID claimId, UUID adminId) {
        TaxClaim claim = load(claimId);
        claim.approve(adminId, clock.instant());
        audit.record(adminId, AuditAction.CLAIM_APPROVED, claimId, null);
        return withShop(claim);
    }

    @Transactional
    public ClaimWithShop reject(UUID claimId, UUID adminId, String reason) {
        TaxClaim claim = load(claimId);
        claim.reject(adminId, reason, clock.instant());
        discounts.findByClaimId(claimId).forEach(DiscountTransaction::release);
        audit.record(adminId, AuditAction.CLAIM_REJECTED, claimId, claim.reason());
        return withShop(claim);
    }

    @Transactional(readOnly = true)
    public Page<ClaimWithShop> listForEstablishment(UUID establishmentId, Pageable pageable) {
        return withShopNames(claims.findByEstablishmentId(establishmentId, pageable), pageable);
    }

    /** Admin queue. Omit status to list every claim. */
    @Transactional(readOnly = true)
    public Page<ClaimWithShop> list(Optional<ClaimStatus> status, Pageable pageable) {
        Page<TaxClaim> page = status.map(s -> claims.findByStatus(s, pageable)).orElseGet(() -> claims.findAllBy(pageable));
        return withShopNames(page, pageable);
    }

    private ClaimWithShop withShop(TaxClaim claim) {
        String name = accounts.findById(claim.establishmentId()).map(UserAccount::fullName).orElse("Establishment");
        return new ClaimWithShop(claim, name);
    }

    private TaxClaim load(UUID claimId) {
        return claims.findById(claimId).orElseThrow(() -> new NotFoundException("Claim not found"));
    }

    private Page<ClaimWithShop> withShopNames(Page<TaxClaim> page, Pageable pageable) {
        Map<UUID, String> names = accounts
                .findAllById(page.getContent().stream().map(TaxClaim::establishmentId).distinct().toList())
                .stream().collect(Collectors.toMap(UserAccount::id, UserAccount::fullName));
        List<ClaimWithShop> rows = page.getContent().stream()
                .map(c -> new ClaimWithShop(c, names.getOrDefault(c.establishmentId(), "Establishment")))
                .toList();
        return new PageImpl<>(rows, pageable, page.getTotalElements());
    }

    private static BigDecimal total(List<DiscountTransaction> rows) {
        return rows.stream().map(DiscountTransaction::discountAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }
}
