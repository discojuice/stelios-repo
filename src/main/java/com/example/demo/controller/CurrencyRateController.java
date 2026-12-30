package com.example.demo.controller;

import com.example.demo.service.CurrencyExchangeService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/currency")
@CrossOrigin(origins = {"http://localhost:4200", "https://myproject-1-vf3w.onrender.com"})
public class CurrencyRateController {
    private final CurrencyExchangeService exchangeService;

    public CurrencyRateController(CurrencyExchangeService exchangeService) {
        this.exchangeService = exchangeService;
    }

    @GetMapping("/usd-eur")
    public ExchangeRate usdToEur() {
        return new ExchangeRate("USD", "EUR", exchangeService.refreshRateToEur("USD"));
    }

    public record ExchangeRate(String base, String quote, BigDecimal rate) {}
}
