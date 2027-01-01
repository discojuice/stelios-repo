package com.example.demo.repository;

import com.example.demo.entity.StockSale;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockSaleRepository extends JpaRepository<StockSale, Long> {
    List<StockSale> findAllByOrderBySoldAtDesc();
    List<StockSale> findBySymbolIgnoreCaseOrderBySoldAtDesc(String symbol);
    void deleteBySymbolIgnoreCase(String symbol);
}
