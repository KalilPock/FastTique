package br.com.fasttique.sales.domain;

public enum OrderStatus {
    PENDING_PAYMENT,
    PAID,
    EXPIRED,
    CANCELLED,
    PAID_LATE,
    REFUNDED
}
