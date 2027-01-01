package com.example.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "screener_winners")
public class ScreenerWinner {
    @Id
    @Column(name = "period_key", length = 20)
    private String periodKey;

    @Column(nullable = false, length = 80)
    private String label;

    @Column(nullable = false, length = 20)
    private String symbol;

    @Column(nullable = false, length = 160)
    private String companyName;

    @Column(name = "return_percent", nullable = false, precision = 12, scale = 4)
    private BigDecimal returnPercent;

    @Column(name = "priced_stocks", nullable = false)
    private int pricedStocks;

    @Column(name = "universe_stocks", nullable = false)
    private int universeStocks;

    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;
}
