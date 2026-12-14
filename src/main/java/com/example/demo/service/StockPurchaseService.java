package com.example.demo.service;

import com.example.demo.dto.StockPurchaseRequest;
import com.example.demo.entity.StockPurchase;
import com.example.demo.repository.StockPurchaseRepository;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

@Service
public class StockPurchaseService {
    private static final Logger log = LoggerFactory.getLogger(StockPurchaseService.class);
    private final StockPurchaseRepository repository;
    private final CurrencyExchangeService exchangeService;

    public StockPurchaseService(StockPurchaseRepository repository, CurrencyExchangeService exchangeService) {
        this.repository = repository;
        this.exchangeService = exchangeService;
    }

    @Transactional(readOnly = true)
    public List<StockPurchase> findAll() {
        return repository.findAllByOrderByPurchasedAtDesc();
    }

    @Transactional
    public StockPurchase create(StockPurchaseRequest request) {
        validate(request);
        String currency = request.currency().toUpperCase(Locale.ROOT);
        try {
            BigDecimal rate = exchangeService.rateToEur(currency);
            StockPurchase purchase = new StockPurchase();
            purchase.setSymbol(request.symbol().trim().toUpperCase(Locale.ROOT));
            purchase.setName(request.name().trim());
            purchase.setShares(request.shares());
            purchase.setTotalAmount(request.totalAmount());
            purchase.setCurrency(currency);
            purchase.setExchangeRateToEur(rate);
            purchase.setTotalAmountEur(request.totalAmount().multiply(rate).setScale(4, RoundingMode.HALF_UP));
            StockPurchase saved = repository.save(purchase);
            log.info("Saved stock purchase id={} symbol={} shares={} currency={} amountEUR={}",
                    saved.getId(), saved.getSymbol(), saved.getShares(), saved.getCurrency(), saved.getTotalAmountEur());
            return saved;
        } catch (RuntimeException ex) {
            log.error("Failed to save stock purchase for symbol {} in currency {}: {}",
                    request.symbol(), currency, ex.toString(), ex);
            throw ex;
        }
    }

    @Transactional
    public List<StockPurchase> importLegacy(List<StockPurchaseRequest> requests) {
        return requests.stream().map(this::create).toList();
    }

    @Transactional
    public void delete(Long id) {
        if (!repository.existsById(id)) throw new IllegalArgumentException("Purchase not found");
        repository.deleteById(id);
    }

    @Transactional
    public void deleteAllForSymbol(String symbol) {
        repository.deleteBySymbolIgnoreCase(symbol.trim());
    }

    private void validate(StockPurchaseRequest request) {
        if (request == null || request.symbol() == null || !request.symbol().trim().matches("[A-Za-z0-9.^=-]{1,15}")) {
            throw new IllegalArgumentException("A valid stock ticker is required");
        }
        if (request.name() == null || request.name().isBlank() || request.name().length() > 160) {
            throw new IllegalArgumentException("A valid stock name is required");
        }
        if (request.shares() == null || request.shares().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Shares must be greater than zero");
        }
        if (request.totalAmount() == null || request.totalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Purchase amount must be greater than zero");
        }
        if (request.currency() == null || !List.of("EUR", "USD").contains(request.currency().toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Purchase currency must be EUR or USD");
        }
    }
}
