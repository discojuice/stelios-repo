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
@Table(name = "stock_purchases", indexes = {
        @Index(name = "idx_stock_purchases_symbol", columnList = "symbol"),
        @Index(name = "idx_stock_purchases_purchased_at", columnList = "purchased_at")
})
public class StockPurchase {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(nullable = false, length = 160)
    private String name;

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

    @Column(name = "purchased_at", nullable = false)
    private Instant purchasedAt;

    @PrePersist
    void onCreate() {
        if (purchasedAt == null) purchasedAt = Instant.now();
    }
}
