package ph.civiccare.application.identity;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ph.civiccare.config.CivicCareProperties;
import ph.civiccare.domain.registration.IdCard;
import ph.civiccare.domain.registration.IdCardTokens;
import ph.civiccare.domain.registration.RegistrationService;

/**
 * QR codes as compact signed tokens (JWS, HMAC-SHA256) with their own key, separate from the login key.
 * The token holds only the card id, an audience marker and the card's validity: no name, birth date, card number or
 * disability. It expires at the end of the card's validUntil day (Philippine time), so a printed card works for as
 * long as the card does. Issuing is deterministic (the issue time is the card's), so the QR never changes.
 */
@Service
public class QrTokenService implements IdCardTokens {

    /** Marks the token as an ID-card QR code, so no other token signed with the same key could pass as one. */
    static final String AUDIENCE = "civiccare-id-card";

    /** Real tokens are about 200 characters; anything far longer is not worth parsing. */
    static final int MAX_LENGTH = 1000;

    private final JWSSigner signer;
    private final JWSVerifier verifier;

    public QrTokenService(CivicCareProperties properties) {
        byte[] key = properties.qr().signingKey().getBytes(StandardCharsets.UTF_8);
        try {
            this.signer = new MACSigner(key);
            this.verifier = new MACVerifier(key);
        } catch (JOSEException e) {
            throw new IllegalStateException("QR signing key is unusable", e);
        }
    }

    @Override
    public String issue(IdCard card) {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(card.id().toString())
                .audience(AUDIENCE)
                .issueTime(Date.from(card.issuedAt().truncatedTo(ChronoUnit.SECONDS)))
                .expirationTime(Date.from(endOf(card.validUntil())))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign the QR code", e);
        }
        return jwt.serialize();
    }

    @Override
    public Optional<Claims> read(String token) {
        if (token == null || token.isBlank() || token.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        try {
            SignedJWT jwt = SignedJWT.parse(token.strip());
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(verifier)) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            List<String> audience = claims.getAudience();
            Date expires = claims.getExpirationTime();
            if (audience == null || !audience.contains(AUDIENCE) || expires == null || claims.getSubject() == null) {
                return Optional.empty();
            }
            UUID cardId = UUID.fromString(claims.getSubject());
            return Optional.of(new Claims(cardId, lastValidDay(expires.toInstant())));
        } catch (ParseException | JOSEException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** First moment after the card's last valid day. */
    static Instant endOf(LocalDate validUntil) {
        return validUntil.plusDays(1).atStartOfDay(RegistrationService.PH_ZONE).toInstant();
    }

    private static LocalDate lastValidDay(Instant expiry) {
        return expiry.minusSeconds(1).atZone(RegistrationService.PH_ZONE).toLocalDate();
    }
}
