package ph.civiccare.web.claim;

import jakarta.validation.Valid;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.domain.claim.ClaimStatus;
import ph.civiccare.domain.claim.TaxClaimService;
import ph.civiccare.web.claim.ClaimDtos.ClaimView;
import ph.civiccare.web.claim.ClaimDtos.UnclaimedView;
import ph.civiccare.web.common.CurrentUser;
import ph.civiccare.web.common.PageResponse;
import ph.civiccare.web.registration.RegistrationDtos.ReasonRequest;

/** Establishments file tax-relief claims for their discounts; government admins review them. */
@RestController
@RequestMapping("/api/v1/tax-claims")
public class TaxClaimController {

    private static final int MAX_PAGE_SIZE = 100;

    private final TaxClaimService claims;

    public TaxClaimController(TaxClaimService claims) {
        this.claims = claims;
    }

    /** How much the caller could claim right now. */
    @GetMapping("/unclaimed")
    @PreAuthorize("hasRole('ESTABLISHMENT')")
    UnclaimedView unclaimed(@AuthenticationPrincipal Jwt jwt) {
        return UnclaimedView.from(claims.unclaimed(CurrentUser.id(jwt)));
    }

    /** Files all unclaimed discounts as one claim. 400 if there is nothing to claim. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ESTABLISHMENT')")
    ClaimView submit(@AuthenticationPrincipal Jwt jwt) {
        return ClaimView.from(claims.submit(CurrentUser.id(jwt)));
    }

    /** The caller's own claims, newest first. */
    @GetMapping("/mine")
    @PreAuthorize("hasRole('ESTABLISHMENT')")
    PageResponse<ClaimView> mine(@AuthenticationPrincipal Jwt jwt,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(page(page), size(size), Sort.by(Sort.Direction.DESC, "submittedAt"));
        return PageResponse.of(claims.listForEstablishment(CurrentUser.id(jwt), pageable), ClaimView::from);
    }

    /** Review queue. Pending claims are oldest first, everything else newest first. */
    @GetMapping
    @PreAuthorize("hasRole('GOV_ADMIN')")
    PageResponse<ClaimView> list(@RequestParam Optional<ClaimStatus> status,
                                 @RequestParam(defaultValue = "0") int page,
                                 @RequestParam(defaultValue = "20") int size) {
        Sort.Direction direction = status.filter(s -> s == ClaimStatus.SUBMITTED).isPresent()
                ? Sort.Direction.ASC : Sort.Direction.DESC;
        PageRequest pageable = PageRequest.of(page(page), size(size), Sort.by(direction, "submittedAt"));
        return PageResponse.of(claims.list(status, pageable), ClaimView::from);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('GOV_ADMIN')")
    ClaimView approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ClaimView.from(claims.approve(id, CurrentUser.id(jwt)));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('GOV_ADMIN')")
    ClaimView reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                     @Valid @RequestBody ReasonRequest body) {
        return ClaimView.from(claims.reject(id, CurrentUser.id(jwt), body.reason()));
    }

    private static int page(int page) {
        return Math.max(page, 0);
    }

    private static int size(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    }
}
