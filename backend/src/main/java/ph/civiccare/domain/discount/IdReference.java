package ph.civiccare.domain.discount;

/**
 * How an establishment points at an ID: the code read from its QR (the normal way) or the card number typed by hand
 * (fallback when a camera is not available). Exactly one of the two is given.
 */
public record IdReference(String cardNumber, String qrToken) {

    public IdReference {
        boolean hasNumber = cardNumber != null && !cardNumber.isBlank();
        boolean hasToken = qrToken != null && !qrToken.isBlank();
        if (!hasNumber && !hasToken) {
            throw new IllegalArgumentException("Scan the ID's QR code or type its card number");
        }
        if (hasNumber && hasToken) {
            throw new IllegalArgumentException("Send either the scanned QR code or the card number, not both");
        }
        cardNumber = hasNumber ? cardNumber : null;
        qrToken = hasToken ? qrToken.strip() : null;
    }

    public static IdReference ofCardNumber(String cardNumber) {
        return new IdReference(cardNumber, null);
    }

    public static IdReference ofQrToken(String qrToken) {
        return new IdReference(null, qrToken);
    }

    public boolean isQrCode() {
        return qrToken != null;
    }

    /** Keeps codes and card numbers out of logs. */
    @Override
    public String toString() {
        return isQrCode() ? "IdReference[qr]" : "IdReference[cardNumber]";
    }
}
