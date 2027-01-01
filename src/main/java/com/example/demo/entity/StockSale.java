package com.example.demo.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "stock_sales", indexes = {
        @Index(name = "idx_stock_sales_symbol", columnList = "symbol"),
        @Index(name = "idx_stock_sales_sold_at", columnList = "sold_at")
})
public class StockSale {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal shares;

    @Column(name = "total_amount", nullable = false, precision = 20, scale = 4)
    private BigDecimal totalAmount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "exchange_rate_to_eur", nullable = false, precision = 20, scale = 10)
    private BigDecimal exchangeRateToEur;

    @Column(name = "total_amount_eur", nullable = false, precision = 20, scale = 4)
    private BigDecimal totalAmountEur;

    @Column(name = "cost_basis_eur", nullable = false, precision = 20, scale = 4)
    private BigDecimal costBasisEur;

    @Column(name = "realized_profit_eur", nullable = false, precision = 20, scale = 4)
    private BigDecimal realizedProfitEur;

    @Column(name = "sold_at", nullable = false)
    private Instant soldAt;

    @PrePersist
    void onCreate() {
        if (soldAt == null) soldAt = Instant.now();
    }
}
