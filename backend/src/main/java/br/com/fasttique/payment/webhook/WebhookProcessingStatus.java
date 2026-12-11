package br.com.fasttique.payment.webhook;

public enum WebhookProcessingStatus {
    RECEIVED,
    PROCESSED,
    DUPLICATE,
    IGNORED,
    REJECTED_SIGNATURE,
    MANUAL_REVIEW,
    FAILED,
    REDACTED
}
