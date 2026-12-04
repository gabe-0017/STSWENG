package ph.civiccare.web.discount;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.domain.discount.DiscountService;
import ph.civiccare.domain.discount.DiscountService.LoggedDiscount;
import ph.civiccare.domain.discount.IdReference;
import ph.civiccare.domain.discount.IdVerificationService;
import ph.civiccare.web.common.CurrentUser;
import ph.civiccare.web.common.PageResponse;
import ph.civiccare.web.discount.DiscountDtos.DiscountSummaryView;
import ph.civiccare.web.discount.DiscountDtos.DiscountView;
import ph.civiccare.web.discount.DiscountDtos.LogDiscountRequest;
import ph.civiccare.web.discount.DiscountDtos.VerificationResponse;
import ph.civiccare.web.discount.DiscountDtos.VerifyIdRequest;

/** Establishment endpoints: check an ID, log a discount, review your own discount history. */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasRole('ESTABLISHMENT')")
public class DiscountController {

    private static final int MAX_PAGE_SIZE = 100;
    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final IdVerificationService verification;
    private final DiscountService discounts;

    public DiscountController(IdVerificationService verification, DiscountService discounts) {
        this.verification = verification;
        this.discounts = discounts;
    }

    /** Always 200 for a well-formed request: the outcome says whether the ID is valid. */
    @PostMapping("/id-verifications")
    VerificationResponse verify(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VerifyIdRequest body) {
        return VerificationResponse.from(verification.verify(CurrentUser.id(jwt), body.id()));
    }

    /**
     * Requires an Idempotency-Key header (one new key per discount, reused on retries). A repeat of an earlier
     * request returns the same 201 response with Idempotent-Replayed: true, and nothing new is recorded.
     */
    @PostMapping("/discounts")
    ResponseEntity<DiscountView> log(@AuthenticationPrincipal Jwt jwt,
                                     @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
                                     @Valid @RequestBody LogDiscountRequest body) {
        UUID establishmentId = CurrentUser.id(jwt);
        IdReference id = body.id();
        LoggedDiscount logged;
        try {
            logged = discounts.log(establishmentId, idempotencyKey, id, body.category(), body.purchaseAmount());
        } catch (DataIntegrityViolationException e) {
            // Two identical requests arrived together and the other one stored the discount first
            logged = discounts.replay(establishmentId, idempotencyKey, id, body.category(), body.purchaseAmount())
                    .orElseThrow(() -> e);
        }
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (logged.replayed()) {
            response.header(REPLAYED_HEADER, "true");
        }
        return response.body(DiscountView.from(logged.transaction()));
    }

    /** The caller's own discounts, newest first. */
    @GetMapping("/discounts")
    PageResponse<DiscountView> list(@AuthenticationPrincipal Jwt jwt,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(
                Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.of(discounts.list(CurrentUser.id(jwt), pageable), DiscountView::from);
    }

    @GetMapping("/discounts/summary")
    DiscountSummaryView summary(@AuthenticationPrincipal Jwt jwt) {
        return DiscountSummaryView.from(discounts.summary(CurrentUser.id(jwt)));
    }
}
