package br.com.fasttique.payment.webhook;

public enum ConfirmationResult {
    PAID,
    PAID_LATE,
    REFUNDED,
    ALREADY_PROCESSED,
    AMOUNT_MISMATCH,
    IGNORED
}
