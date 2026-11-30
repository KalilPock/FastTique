package br.com.fasttique.common.util;

/**
 * PII masking helpers shared by the door snapshot and search endpoints. The
 * full CPF never leaves the backend except on the buyer's own Magic Link
 * (contracts/api-contracts.md §9).
 */
public final class Mask {

    private Mask() {
    }

    public static String cpf(String cpf) {
        if (cpf == null || cpf.length() != 11) {
            return null;
        }
        return "***." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-**";
    }

    public static String email(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
