package com.example.demo.entity;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class StockPurchaseEntityTest {
    @Test
    void prePersistSetsMissingTimestampAndPreservesAnExistingTimestamp() {
        StockPurchase purchase = new StockPurchase();
        purchase.onCreate();
        assertNotNull(purchase.getPurchasedAt());

        Instant original = Instant.parse("2024-01-01T00:00:00Z");
        purchase.setPurchasedAt(original);
        purchase.onCreate();
        assertSame(original, purchase.getPurchasedAt());
    }
}
