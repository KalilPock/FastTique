package br.com.fasttique.sales.service;

import br.com.fasttique.sales.domain.Order;

public record CheckoutResult(Order order, String lotName, boolean replayed) {
}
