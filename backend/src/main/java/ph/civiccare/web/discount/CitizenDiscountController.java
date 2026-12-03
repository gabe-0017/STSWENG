package ph.civiccare.web.discount;

import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.domain.discount.DiscountService;
import ph.civiccare.web.common.CurrentUser;
import ph.civiccare.web.common.PageResponse;
import ph.civiccare.web.discount.DiscountDtos.CitizenDiscountView;
import ph.civiccare.web.discount.DiscountDtos.CitizenSavingsView;

/** A citizen's view of the discounts given on their own IDs. */
@RestController
@RequestMapping("/api/v1/me/discounts")
@PreAuthorize("hasRole('CITIZEN')")
public class CitizenDiscountController {

    private static final int MAX_PAGE_SIZE = 100;

    private final DiscountService discounts;

    public CitizenDiscountController(DiscountService discounts) {
        this.discounts = discounts;
    }

    /** Newest first (the query sorts, so no sort parameter is accepted). */
    @GetMapping
    PageResponse<CitizenDiscountView> list(@AuthenticationPrincipal Jwt jwt,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
        return PageResponse.of(discounts.listForCitizen(CurrentUser.id(jwt), pageable), CitizenDiscountView::from);
    }

    @GetMapping("/summary")
    CitizenSavingsView summary(@AuthenticationPrincipal Jwt jwt) {
        return new CitizenSavingsView(discounts.totalSavedForCitizen(CurrentUser.id(jwt)));
    }
}
