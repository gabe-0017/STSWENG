package ph.civiccare.application.auth;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.HtmlUtils;

/**
 * Emails the reset link through Resend (https://resend.com) when civiccare.mail.resend-api-key is set.
 * Without a key this is demo mode: the link is written to the application log instead, so the feature
 * can be tried without an email account. Do not run production without a key.
 */
@Component
public class DefaultResetLinkSender implements ResetLinkSender {

    private static final Logger log = LoggerFactory.getLogger(DefaultResetLinkSender.class);

    private final String apiKey;
    private final String from;
    private final RestClient http = RestClient.create();

    public DefaultResetLinkSender(@Value("${civiccare.mail.resend-api-key:}") String apiKey,
                                  @Value("${civiccare.mail.from:CivicCareID <onboarding@resend.dev>}") String from) {
        this.apiKey = apiKey;
        this.from = from;
    }

    @Override
    public void send(String toEmail, String fullName, String link) {
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("DEMO MODE (no email service configured). Password reset link for {}: {}", toEmail, link);
            return;
        }
        String html = "<p>Hello " + HtmlUtils.htmlEscape(fullName) + ",</p>"
                + "<p>We received a request to reset your CivicCareID password. This link works once and expires in 30 minutes:</p>"
                + "<p><a href=\"" + link + "\">Reset my password</a></p>"
                + "<p>If you did not ask for this, you can ignore this email. Your password stays the same.</p>";
        http.post()
                .uri("https://api.resend.com/emails")
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("from", from, "to", List.of(toEmail),
                        "subject", "Reset your CivicCareID password", "html", html))
                .retrieve()
                .toBodilessEntity();
    }
}
