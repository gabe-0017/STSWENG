package ph.civiccare.application.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.civiccare.domain.account.UserAccount;
import ph.civiccare.domain.account.UserAccountRepository;
import ph.civiccare.domain.audit.AuditAction;
import ph.civiccare.domain.audit.AuditTrail;

/**
 * "Forgot password". A random one-time token is emailed as a link; only its hash is stored.
 * Asking for a reset never reveals whether an email has an account.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    static final Duration TOKEN_LIFETIME = Duration.ofMinutes(30);
    /** One reset email per account per minute, so the endpoint cannot be used to flood someone's inbox. */
    static final Duration COOLDOWN = Duration.ofMinutes(1);
    private static final String INVALID_LINK = "This reset link is invalid or has expired. Please request a new one.";

    private final UserAccountRepository accounts;
    private final PasswordResetTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final ResetLinkSender sender;
    private final AuditTrail audit;
    private final Clock clock;
    private final String publicBaseUrl;
    private final SecureRandom random = new SecureRandom();

    public PasswordResetService(UserAccountRepository accounts, PasswordResetTokenRepository tokens,
                                PasswordEncoder passwordEncoder, ResetLinkSender sender, AuditTrail audit,
                                Clock clock,
                                @Value("${civiccare.public-base-url:http://localhost:5173}") String publicBaseUrl) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.sender = sender;
        this.audit = audit;
        this.clock = clock;
        this.publicBaseUrl = publicBaseUrl.endsWith("/")
                ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
    }

    /** Always returns normally: the caller must not learn whether the email exists. */
    @Transactional
    public void requestReset(String email) {
        Optional<UserAccount> found = accounts.findByEmail(UserAccount.normalizeEmail(email));
        if (found.isEmpty() || !found.get().isEnabled()) {
            return;
        }
        UserAccount account = found.get();
        Instant now = clock.instant();

        Optional<PasswordResetToken> latest = tokens.findFirstByUserIdOrderByCreatedAtDesc(account.id());
        if (latest.isPresent() && latest.get().createdAt().plus(COOLDOWN).isAfter(now)) {
            return;
        }
        // Only the newest link works
        tokens.findByUserIdAndUsedAtIsNull(account.id()).forEach(t -> t.markUsed(now));

        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        tokens.save(new PasswordResetToken(account.id(), hash(token), now.plus(TOKEN_LIFETIME), now));

        try {
            sender.send(account.email(), account.fullName(), publicBaseUrl + "/#/reset-password?token=" + token);
        } catch (RuntimeException e) {
            // Never tell the caller: that would reveal that the account exists
            log.error("Could not send the password reset email: {}", e.getClass().getSimpleName());
        }
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        Instant now = clock.instant();
        PasswordResetToken stored = tokens.findByTokenHash(hash(token == null ? "" : token.strip()))
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> new IllegalArgumentException(INVALID_LINK));
        UserAccount account = accounts.findById(stored.userId())
                .orElseThrow(() -> new IllegalArgumentException(INVALID_LINK));

        account.changePasswordHash(passwordEncoder.encode(newPassword));
        tokens.findByUserIdAndUsedAtIsNull(account.id()).forEach(t -> t.markUsed(now));
        audit.record(account.id(), AuditAction.PASSWORD_RESET, account.id(), null);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
