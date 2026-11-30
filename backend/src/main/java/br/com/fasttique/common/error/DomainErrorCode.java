package br.com.fasttique.common.error;

import org.springframework.http.HttpStatus;

/**
 * Stable error catalog exposed by the API (contracts/api-contracts.md §1).
 * The enum name is the public {@code code} value; the HTTP status and a
 * human-readable title travel with it.
 */
public enum DomainErrorCode {

    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "Dados inválidos"),
    INVALID_CPF(HttpStatus.BAD_REQUEST, "CPF inválido"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Não autenticado"),
    WEBHOOK_SIGNATURE_INVALID(HttpStatus.UNAUTHORIZED, "Assinatura do webhook inválida"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Acesso negado"),
    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Evento não encontrado"),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Pedido não encontrado"),
    TICKET_NOT_FOUND(HttpStatus.NOT_FOUND, "Ingresso não encontrado"),
    ALERT_NOT_FOUND(HttpStatus.NOT_FOUND, "Alerta não encontrado"),
    SALES_NOT_OPEN(HttpStatus.CONFLICT, "Vendas não abertas"),
    SOLD_OUT(HttpStatus.CONFLICT, "Esgotado"),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "Estoque insuficiente"),
    TOO_MANY_PENDING_ORDERS(HttpStatus.CONFLICT, "Pedidos pendentes demais"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "Conflito de idempotência"),
    DOOR_COUNT_BELOW_ZERO(HttpStatus.CONFLICT, "Contador de porta abaixo de zero"),
    STOCK_UNAVAILABLE(HttpStatus.CONFLICT, "Estoque indisponível"),
    INVALID_STATE(HttpStatus.CONFLICT, "Transição inválida"),
    PAYMENT_AMOUNT_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY, "Valor pago diferente do pedido"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Limite de requisições excedido"),
    GATEWAY_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "Gateway indisponível"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Erro inesperado");

    private final HttpStatus status;
    private final String title;

    DomainErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    public String type() {
        return "urn:fasttique:problem:" + name().toLowerCase().replace('_', '-');
    }
}
