package com.example.demo.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class StockQuoteService {
    private static final Pattern VALID_SYMBOL = Pattern.compile("^[A-Z0-9.^=-]{1,15}$");
    private final RestClient restClient = RestClient.builder()
            .defaultHeader("User-Agent", "Mozilla/5.0 StockPortfolioTracker/1.0")
            .build();
    private final CurrencyExchangeService exchangeService;

    public StockQuoteService(CurrencyExchangeService exchangeService) {
        this.exchangeService = exchangeService;
    }

    public List<StockQuote> getQuotes(List<String> symbols) {
        List<StockQuote> quotes = new ArrayList<>();
        for (String raw : symbols) {
            String symbol = raw.toUpperCase(Locale.ROOT);
            if (VALID_SYMBOL.matcher(symbol).matches()) quotes.add(fetchQuote(symbol));
        }
        return quotes;
    }

    private StockQuote fetchQuote(String symbol) {
        String yahooSymbol = symbol.replace(".", "-");
        try {
            JsonNode root = restClient.get()
                    .uri("https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?range=1d&interval=1d", yahooSymbol)
                    .retrieve().body(JsonNode.class);
            JsonNode result = root == null ? null : root.path("chart").path("result").path(0);
            JsonNode meta = result == null ? null : result.path("meta");
            if (meta == null || meta.isMissingNode() || !meta.hasNonNull("regularMarketPrice")) {
                return StockQuote.unavailable(symbol, "Quote not available");
            }

            BigDecimal nativePrice = BigDecimal.valueOf(meta.path("regularMarketPrice").asDouble());
            String nativeCurrency = meta.path("currency").asText("USD").toUpperCase(Locale.ROOT);
            BigDecimal fxRate = exchangeService.rateToEur(nativeCurrency);
            BigDecimal priceEur = nativePrice.multiply(fxRate).setScale(6, RoundingMode.HALF_UP);

            double previousClose = meta.path("chartPreviousClose").asDouble(
                    meta.path("previousClose").asDouble(nativePrice.doubleValue()));
            double change = previousClose == 0 ? 0 :
                    ((nativePrice.doubleValue() - previousClose) / previousClose) * 100;
            long timestamp = meta.path("regularMarketTime").asLong(Instant.now().getEpochSecond());
            return new StockQuote(symbol, priceEur.doubleValue(), "EUR", change, timestamp, null);
        } catch (Exception ex) {
            return StockQuote.unavailable(symbol, "Market data or exchange rate temporarily unavailable");
        }
    }

    public record StockQuote(String symbol, Double price, String currency,
                             Double changePercent, Long updatedAt, String error) {
        static StockQuote unavailable(String symbol, String message) {
            return new StockQuote(symbol, null, "EUR", null, null, message);
        }
    }
}
