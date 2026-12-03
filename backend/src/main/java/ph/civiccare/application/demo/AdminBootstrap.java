package ph.civiccare.application.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.account.UserAccount;
import ph.civiccare.domain.account.UserAccountRepository;

/**
 * Creates the very first Government admin from environment variables, so a real deployment (demo data off)
 * still has someone who can approve LGU staff and shop requests. Does nothing once that email exists,
 * so changing the password in the app (or via "Forgot password") is never overwritten.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final String email;
    private final String password;
    private final AuthService authService;
    private final UserAccountRepository accounts;

    public AdminBootstrap(@Value("${civiccare.bootstrap-admin.email:}") String email,
                          @Value("${civiccare.bootstrap-admin.password:}") String password,
                          AuthService authService, UserAccountRepository accounts) {
        this.email = email;
        this.password = password;
        this.authService = authService;
        this.accounts = accounts;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (password.length() < 8 || password.length() > 72) {
            log.warn("BOOTSTRAP_ADMIN_PASSWORD must be 8 to 72 characters; no admin account was created");
            return;
        }
        if (accounts.existsByEmail(UserAccount.normalizeEmail(email))) {
            return;
        }
        authService.createAccount(email, password, "Government Admin", Role.GOV_ADMIN);
        log.info("Created the first Government admin account for {}", email);
    }
}
