package com.example.demo.repository;

import com.example.demo.entity.StockPurchase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockPurchaseRepository extends JpaRepository<StockPurchase, Long> {
    List<StockPurchase> findAllByOrderByPurchasedAtDesc();
    List<StockPurchase> findBySymbolOrderByPurchasedAtDesc(String symbol);
    void deleteBySymbolIgnoreCase(String symbol);
}
