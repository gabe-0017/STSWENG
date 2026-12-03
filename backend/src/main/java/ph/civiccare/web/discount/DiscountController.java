package ph.civiccare.web.discount;

import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.domain.discount.DiscountService;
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

    private final IdVerificationService verification;
    private final DiscountService discounts;

    public DiscountController(IdVerificationService verification, DiscountService discounts) {
        this.verification = verification;
        this.discounts = discounts;
    }

    /** Always 200 for a well-formed request: the outcome says whether the ID is valid. */
    @PostMapping("/id-verifications")
    VerificationResponse verify(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody VerifyIdRequest body) {
        return VerificationResponse.from(verification.verify(CurrentUser.id(jwt), body.cardNumber()));
    }

    @PostMapping("/discounts")
    @ResponseStatus(HttpStatus.CREATED)
    DiscountView log(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody LogDiscountRequest body) {
        return DiscountView.from(discounts.log(
                CurrentUser.id(jwt), body.cardNumber(), body.category(), body.purchaseAmount()));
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
