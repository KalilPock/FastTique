package br.com.fasttique.payment.webhook;

public enum WebhookOutcome {
    PROCESSED,
    DUPLICATE,
    IGNORED,
    MANUAL_REVIEW
}
