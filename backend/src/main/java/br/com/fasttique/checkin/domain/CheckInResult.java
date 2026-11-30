package br.com.fasttique.checkin.domain;

public enum CheckInResult {
    ADMITTED,
    ALREADY_USED,
    NOT_FOUND,
    CANCELLED,
    CONFLICT_DUPLICATE,
    CONFLICT_UNKNOWN_TOKEN,
    CONFLICT_CANCELLED
}
