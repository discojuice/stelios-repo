package com.example.demo.dto;

import java.math.BigDecimal;

public record StockPurchaseRequest(
        String symbol,
        String name,
        BigDecimal shares,
        BigDecimal totalAmount,
        String currency
) {}
