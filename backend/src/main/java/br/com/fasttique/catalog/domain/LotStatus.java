package br.com.fasttique.catalog.domain;

/**
 * Calculated lot state (never stored, data-model.md §5):
 * {@code UPCOMING -> ACTIVE -> SOLD_OUT} by sequence order, stock and deadline.
 */
public enum LotStatus {
    ACTIVE,
    SOLD_OUT,
    UPCOMING
}
