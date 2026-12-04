package ph.civiccare.domain.registration;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Signed codes for the QR on each ID card. A code names the card, never the person, and stays valid exactly as long
 * as the card does, so a printed card keeps working until its own expiry date. Revoking an ID needs no change to the
 * code: every scan checks the registration's current status.
 * The domain only knows this interface; the implementation (which holds the signing key) lives outside it.
 */
public interface IdCardTokens {

    /** The code to put in the card's QR. The same card always gets the same code. */
    String issue(IdCard card);

    /**
     * What a code says, if this system issued it and it was not altered. Empty for anything else (a forged, edited
     * or unrelated code). Expiry is not judged here: the caller compares validUntil with today.
     */
    Optional<Claims> read(String token);

    record Claims(UUID cardId, LocalDate validUntil) {
    }
}
