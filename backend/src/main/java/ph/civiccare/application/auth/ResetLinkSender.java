package ph.civiccare.application.auth;

/** Delivers a password reset link to its owner. */
public interface ResetLinkSender {

    void send(String toEmail, String fullName, String link);
}
