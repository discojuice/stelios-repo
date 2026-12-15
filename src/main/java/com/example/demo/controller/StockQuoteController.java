package com.example.demo.controller;

import com.example.demo.service.StockQuoteService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/stocks")
@CrossOrigin(origins = {"http://localhost:4200", "https://myproject-1-vf3w.onrender.com"})
public class StockQuoteController {
    private final StockQuoteService stockQuoteService;

    public StockQuoteController(StockQuoteService stockQuoteService) {
        this.stockQuoteService = stockQuoteService;
    }

    @GetMapping("/quotes")
    public List<StockQuoteService.StockQuote> quotes(@RequestParam String symbols) {
        List<String> requested = Arrays.stream(symbols.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .distinct()
                .limit(30)
                .toList();
        return stockQuoteService.getQuotes(requested);
    }
}
