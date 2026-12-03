package ph.civiccare.web.admin;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.application.auth.AccessRequest;
import ph.civiccare.application.auth.AccessRequestService;
import ph.civiccare.application.auth.AccessRequestStatus;
import ph.civiccare.domain.account.Role;
import ph.civiccare.web.common.CurrentUser;
import ph.civiccare.web.common.PageResponse;
import ph.civiccare.web.registration.RegistrationDtos.ReasonRequest;

/** Government admins decide who may become LGU staff or an establishment. */
@RestController
@RequestMapping("/api/v1/admin/access-requests")
@PreAuthorize("hasRole('GOV_ADMIN')")
public class AccessRequestController {

    private static final int MAX_PAGE_SIZE = 100;

    private final AccessRequestService requests;

    public AccessRequestController(AccessRequestService requests) {
        this.requests = requests;
    }

    public record AccessRequestView(UUID id, String email, String fullName, Role role, String details,
                                    AccessRequestStatus status, String reason, Instant createdAt,
                                    Instant reviewedAt) {
        static AccessRequestView from(AccessRequest r) {
            return new AccessRequestView(r.id(), r.email(), r.fullName(), r.role(), r.details(), r.status(),
                    r.reason(), r.createdAt(), r.reviewedAt());
        }
    }

    public record PendingCount(long pending) {
    }

    /** Pending requests are oldest first, everything else newest first. */
    @GetMapping
    PageResponse<AccessRequestView> list(@RequestParam Optional<AccessRequestStatus> status,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        Sort.Direction direction = status.filter(s -> s == AccessRequestStatus.PENDING).isPresent()
                ? Sort.Direction.ASC : Sort.Direction.DESC;
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(direction, "createdAt"));
        return PageResponse.of(requests.list(status, pageable), AccessRequestView::from);
    }

    @GetMapping("/pending-count")
    PendingCount pendingCount() {
        return new PendingCount(requests.pendingCount());
    }

    @PostMapping("/{id}/approve")
    AccessRequestView approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return AccessRequestView.from(requests.approve(id, CurrentUser.id(jwt)));
    }

    @PostMapping("/{id}/reject")
    AccessRequestView reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                             @Valid @RequestBody ReasonRequest body) {
        return AccessRequestView.from(requests.reject(id, CurrentUser.id(jwt), body.reason()));
    }
}
