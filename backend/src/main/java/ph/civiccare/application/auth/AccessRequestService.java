package ph.civiccare.application.auth;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.account.UserAccount;
import ph.civiccare.domain.account.UserAccountRepository;
import ph.civiccare.domain.audit.AuditAction;
import ph.civiccare.domain.audit.AuditTrail;
import ph.civiccare.domain.common.ConflictException;
import ph.civiccare.domain.common.NotFoundException;

/**
 * "Request access" for LGU staff and establishments. Citizens sign up on their own and government
 * admin accounts are never created here, so nobody can ask for more power than their job needs.
 */
@Service
public class AccessRequestService {

    private final AccessRequestRepository requests;
    private final UserAccountRepository accounts;
    private final PasswordEncoder passwordEncoder;
    private final AuditTrail audit;
    private final Clock clock;

    public AccessRequestService(AccessRequestRepository requests, UserAccountRepository accounts,
                                PasswordEncoder passwordEncoder, AuditTrail audit, Clock clock) {
        this.requests = requests;
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public AccessRequest submit(String email, String password, String fullName, Role role, String details) {
        if (role != Role.LGU_STAFF && role != Role.ESTABLISHMENT) {
            throw new IllegalArgumentException("Access can only be requested for LGU staff or an establishment");
        }
        String normalized = UserAccount.normalizeEmail(email);
        if (accounts.existsByEmail(normalized)) {
            throw new ConflictException("An account with this email already exists");
        }
        if (requests.existsByEmailAndStatus(normalized, AccessRequestStatus.PENDING)) {
            throw new ConflictException("A request for this email is already waiting for approval");
        }
        return requests.save(new AccessRequest(normalized, passwordEncoder.encode(password), fullName.strip(), role,
                details.strip(), clock.instant()));
    }

    @Transactional(readOnly = true)
    public Page<AccessRequest> list(Optional<AccessRequestStatus> status, Pageable pageable) {
        return status.map(s -> requests.findByStatus(s, pageable)).orElseGet(() -> requests.findAllBy(pageable));
    }

    @Transactional(readOnly = true)
    public long pendingCount() {
        return requests.countByStatus(AccessRequestStatus.PENDING);
    }

    @Transactional
    public AccessRequest approve(UUID requestId, UUID adminId) {
        AccessRequest request = load(requestId);
        if (accounts.existsByEmail(request.email())) {
            throw new ConflictException("An account with this email already exists");
        }
        request.approve(adminId, clock.instant());
        accounts.save(new UserAccount(request.email(), request.passwordHash(), request.fullName(), request.role(),
                clock.instant()));
        audit.record(adminId, AuditAction.ACCESS_APPROVED, requestId, request.role() + " " + request.email());
        return request;
    }

    @Transactional
    public AccessRequest reject(UUID requestId, UUID adminId, String reason) {
        AccessRequest request = load(requestId);
        request.reject(adminId, reason, clock.instant());
        audit.record(adminId, AuditAction.ACCESS_REJECTED, requestId, request.email());
        return request;
    }

    private AccessRequest load(UUID id) {
        return requests.findById(id).orElseThrow(() -> new NotFoundException("Access request not found"));
    }
}
