package ph.civiccare.web.me;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ph.civiccare.application.auth.AuthService;
import ph.civiccare.domain.common.NotFoundException;
import ph.civiccare.domain.registration.IdCard;
import ph.civiccare.domain.registration.IdCardTokens;
import ph.civiccare.domain.registration.RecordType;
import ph.civiccare.domain.registration.RegistrationService;
import ph.civiccare.web.auth.AuthDtos.AccountResponse;
import ph.civiccare.web.common.CurrentUser;
import ph.civiccare.web.registration.RegistrationDtos.RegistrationDetail;
import ph.civiccare.web.registration.RegistrationViews;

/** Endpoints about the logged-in user. */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final AuthService authService;
    private final RegistrationService registrations;
    private final RegistrationViews views;
    private final IdCardTokens tokens;

    public MeController(AuthService authService, RegistrationService registrations, RegistrationViews views,
                        IdCardTokens tokens) {
        this.authService = authService;
        this.registrations = registrations;
        this.views = views;
        this.tokens = tokens;
    }

    @GetMapping
    AccountResponse me(@AuthenticationPrincipal Jwt jwt) {
        return AccountResponse.from(authService.get(CurrentUser.id(jwt)));
    }

    /** The citizen's most recent registration and its status. 404 if they have not registered yet. */
    @GetMapping("/registration")
    @PreAuthorize("hasRole('CITIZEN')")
    RegistrationDetail myRegistration(@AuthenticationPrincipal Jwt jwt) {
        return registrations.findLatestForAccount(CurrentUser.id(jwt))
                .map(views::detail)
                .orElseThrow(() -> new NotFoundException("No registration yet"));
    }

    /** All of the citizen's registrations (Senior Citizen and/or PWD), newest first. Empty if none. */
    @GetMapping("/registrations")
    @PreAuthorize("hasRole('CITIZEN')")
    List<RegistrationDetail> myRegistrations(@AuthenticationPrincipal Jwt jwt) {
        return registrations.findAllForAccount(CurrentUser.id(jwt)).stream().map(views::detail).toList();
    }

    /**
     * The citizen's usable ID cards (approved, not revoked or expired), each with the signed code for its QR.
     * The code is only given to the card's owner. Empty if the citizen has no usable card.
     */
    @GetMapping("/id-cards")
    @PreAuthorize("hasRole('CITIZEN')")
    List<MyIdCard> myIdCards(@AuthenticationPrincipal Jwt jwt) {
        return registrations.activeCardsForAccount(CurrentUser.id(jwt)).stream()
                .map(card -> MyIdCard.from(card, tokens.issue(card)))
                .toList();
    }

    /** One of the citizen's own ID cards. qrToken is what the QR code on the card contains. */
    public record MyIdCard(UUID registrationId, RecordType recordType, String cardNumber,
                           Instant issuedAt, LocalDate validUntil, String qrToken) {

        static MyIdCard from(IdCard card, String qrToken) {
            return new MyIdCard(card.registration().id(), card.registration().recordType(), card.cardNumber(),
                    card.issuedAt(), card.validUntil(), qrToken);
        }
    }
}
