package com.example.demo.service;

import com.example.demo.dto.StockSaleRequest;
import com.example.demo.entity.StockPurchase;
import com.example.demo.entity.StockSale;
import com.example.demo.repository.StockPurchaseRepository;
import com.example.demo.repository.StockSaleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

@Service
public class StockSaleService {
    private final StockPurchaseRepository purchaseRepository;
    private final StockSaleRepository saleRepository;
    private final CurrencyExchangeService exchangeService;

    public StockSaleService(StockPurchaseRepository purchaseRepository, StockSaleRepository saleRepository,
                            CurrencyExchangeService exchangeService) {
        this.purchaseRepository = purchaseRepository;
        this.saleRepository = saleRepository;
        this.exchangeService = exchangeService;
    }

    @Transactional(readOnly = true)
    public List<StockSale> findAll() {
        return saleRepository.findAllByOrderBySoldAtDesc();
    }

    @Transactional
    public StockSale create(StockSaleRequest request) {
        validate(request);
        String symbol = request.symbol().trim().toUpperCase(Locale.ROOT);
        List<StockPurchase> purchases = purchaseRepository.findBySymbolOrderByPurchasedAtDesc(symbol);
        List<StockSale> sales = saleRepository.findBySymbolIgnoreCaseOrderBySoldAtDesc(symbol);

        BigDecimal availableShares = purchases.stream().map(StockPurchase::getShares)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .subtract(sales.stream().map(StockSale::getShares).reduce(BigDecimal.ZERO, BigDecimal::add));
        if (request.shares().compareTo(availableShares) > 0) {
            throw new IllegalArgumentException("You cannot sell more shares than you currently hold");
        }

        BigDecimal remainingCost = purchases.stream().map(StockPurchase::getTotalAmountEur)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .subtract(sales.stream().map(StockSale::getCostBasisEur).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal costBasis = request.shares().compareTo(availableShares) == 0
                ? remainingCost
                : remainingCost.multiply(request.shares()).divide(availableShares, 4, RoundingMode.HALF_UP);

        String inputCurrency = request.currency().toUpperCase(Locale.ROOT);
        BigDecimal usdToEur = exchangeService.rateToEur("USD");
        BigDecimal amountUsd = "EUR".equals(inputCurrency)
                ? request.totalAmount().divide(usdToEur, 4, RoundingMode.HALF_UP)
                : request.totalAmount();
        BigDecimal proceedsEur = "EUR".equals(inputCurrency)
                ? request.totalAmount()
                : amountUsd.multiply(usdToEur).setScale(4, RoundingMode.HALF_UP);

        StockSale sale = new StockSale();
        sale.setSymbol(symbol);
        sale.setShares(request.shares());
        sale.setTotalAmount(amountUsd.setScale(4, RoundingMode.HALF_UP));
        sale.setCurrency("USD");
        sale.setExchangeRateToEur(usdToEur);
        sale.setTotalAmountEur(proceedsEur.setScale(4, RoundingMode.HALF_UP));
        sale.setCostBasisEur(costBasis);
        sale.setRealizedProfitEur(proceedsEur.subtract(costBasis).setScale(4, RoundingMode.HALF_UP));
        return saleRepository.save(sale);
    }

    @Transactional
    public void deleteAllForSymbol(String symbol) {
        saleRepository.deleteBySymbolIgnoreCase(symbol.trim());
    }

    private void validate(StockSaleRequest request) {
        if (request == null || request.symbol() == null || !request.symbol().trim().matches("[A-Za-z0-9.^=-]{1,15}")) {
            throw new IllegalArgumentException("A valid stock ticker is required");
        }
        if (request.shares() == null || request.shares().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Shares to sell must be greater than zero");
        }
        if (request.totalAmount() == null || request.totalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Sale proceeds must be greater than zero");
        }
        if (request.currency() == null || !List.of("EUR", "USD").contains(request.currency().toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Sale currency must be EUR or USD");
        }
    }
}
