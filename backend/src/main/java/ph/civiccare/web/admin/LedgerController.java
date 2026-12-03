package ph.civiccare.web.admin;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.application.ledger.LedgerIntegrityService;
import ph.civiccare.application.ledger.LedgerIntegrityService.EntryView;
import ph.civiccare.application.ledger.LedgerIntegrityService.Report;

/** Government view of the tamper-evident ledger. Hashes and counts only: no personal data. */
@RestController
@RequestMapping("/api/v1/admin/ledger")
@PreAuthorize("hasRole('GOV_ADMIN')")
public class LedgerController {

    private final LedgerIntegrityService integrity;

    public LedgerController(LedgerIntegrityService integrity) {
        this.integrity = integrity;
    }

    /** Re-checks every hash in the chain. */
    @GetMapping("/consistency")
    Report consistency() {
        return integrity.check();
    }

    @GetMapping("/entries")
    List<EntryView> entries(@RequestParam(defaultValue = "10") int size) {
        return integrity.latest(size);
    }
}
