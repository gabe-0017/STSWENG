package ph.civiccare.web.admin;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.domain.stats.RegistryStats;
import ph.civiccare.domain.stats.RegistryStatsService;

/** Government admin endpoints. Totals only: no personal data and no disability details. */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('GOV_ADMIN')")
public class AdminController {

    private final RegistryStatsService stats;

    public AdminController(RegistryStatsService stats) {
        this.stats = stats;
    }

    @GetMapping("/overview")
    RegistryStats overview() {
        return stats.overview();
    }
}
