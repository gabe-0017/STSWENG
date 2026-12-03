package ph.civiccare.domain.stats;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.account.UserAccountRepository;
import ph.civiccare.domain.claim.ClaimStatus;
import ph.civiccare.domain.claim.TaxClaimRepository;
import ph.civiccare.domain.discount.DiscountTransactionRepository;
import ph.civiccare.domain.registration.RecordType;
import ph.civiccare.domain.registration.RegistrationRepository;
import ph.civiccare.domain.registration.RegistrationStatus;

@Service
public class RegistryStatsService {

    private static final Set<RegistrationStatus> ACTIVE =
            EnumSet.of(RegistrationStatus.APPROVED, RegistrationStatus.AMENDED);

    private final RegistrationRepository registrations;
    private final UserAccountRepository accounts;
    private final DiscountTransactionRepository discounts;
    private final TaxClaimRepository claims;

    public RegistryStatsService(RegistrationRepository registrations, UserAccountRepository accounts,
                                DiscountTransactionRepository discounts, TaxClaimRepository claims) {
        this.registrations = registrations;
        this.accounts = accounts;
        this.discounts = discounts;
        this.claims = claims;
    }

    @Transactional(readOnly = true)
    public RegistryStats overview() {
        return new RegistryStats(
                registrations.countByStatus(RegistrationStatus.SUBMITTED),
                registrations.countByRecordTypeAndStatusIn(RecordType.SC, ACTIVE),
                registrations.countByRecordTypeAndStatusIn(RecordType.PWD, ACTIVE),
                registrations.countByStatus(RegistrationStatus.REJECTED),
                registrations.countByStatus(RegistrationStatus.REVOKED),
                accounts.countByRole(Role.ESTABLISHMENT),
                discounts.count(),
                orZero(discounts.totalDiscountAllEstablishments()),
                claims.countByStatus(ClaimStatus.SUBMITTED),
                claims.countByStatus(ClaimStatus.APPROVED),
                orZero(claims.totalByStatus(ClaimStatus.APPROVED)));
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2) : value;
    }
}
