package com.example.demo.dto;

import java.math.BigDecimal;

public record StockSaleRequest(
        String symbol,
        BigDecimal shares,
        BigDecimal totalAmount,
        String currency
) {}
