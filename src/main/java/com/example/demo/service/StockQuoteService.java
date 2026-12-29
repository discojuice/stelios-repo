package com.example.demo.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
    private static final Logger log = LoggerFactory.getLogger(StockQuoteService.class);
    private static final Pattern VALID_SYMBOL = Pattern.compile("^[A-Z0-9.^=-]{1,15}$");
    private final RestClient restClient;
    private final CurrencyExchangeService exchangeService;

    @Autowired
    public StockQuoteService(CurrencyExchangeService exchangeService) {
        this(exchangeService, createRestClient());
    }

    StockQuoteService(CurrencyExchangeService exchangeService, RestClient restClient) {
        this.exchangeService = exchangeService;
        this.restClient = restClient;
    }

    private static RestClient createRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        return RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "Mozilla/5.0 StockPortfolioTracker/1.0")
                .build();
    }

    public List<StockQuote> getQuotes(List<String> symbols) {
        List<StockQuote> quotes = new ArrayList<>();
        for (String raw : symbols) {
            String symbol = raw.toUpperCase(Locale.ROOT);
            if (VALID_SYMBOL.matcher(symbol).matches()) {
                quotes.add(fetchQuote(symbol));
            } else {
                quotes.add(StockQuote.unavailable(symbol, "Invalid ticker symbol"));
            }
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
                String providerMessage = root == null ? "Empty response from Yahoo Finance"
                        : root.path("chart").path("error").path("description").asText("Ticker not found or quote unavailable");
                log.warn("No market quote returned for {}: {}", symbol, providerMessage);
                return StockQuote.unavailable(symbol, providerMessage);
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
            JsonNode tradingPeriod = meta.path("currentTradingPeriod");
            return new StockQuote(symbol, priceEur.doubleValue(), "EUR", change, timestamp,
                    periodStart(tradingPeriod, "pre"), periodStart(tradingPeriod, "regular"),
                    periodEnd(tradingPeriod, "regular"), periodEnd(tradingPeriod, "post"), null);
        } catch (Exception ex) {
            log.warn("Unable to retrieve or convert market quote for {}: {}", symbol, ex.toString(), ex);
            return StockQuote.unavailable(symbol, "Quote lookup failed: " + safeMessage(ex));
        }
    }

    private String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) return ex.getClass().getSimpleName();
        return message.length() > 180 ? message.substring(0, 180) : message;
    }

    private Long periodStart(JsonNode periods, String session) {
        JsonNode value = periods.path(session).path("start");
        return value.canConvertToLong() ? value.asLong() : null;
    }

    private Long periodEnd(JsonNode periods, String session) {
        JsonNode value = periods.path(session).path("end");
        return value.canConvertToLong() ? value.asLong() : null;
    }

    public record StockQuote(String symbol, Double price, String currency,
                             Double changePercent, Long updatedAt, Long preMarketStart,
                             Long marketOpen, Long marketClose, Long postMarketEnd, String error) {
        static StockQuote unavailable(String symbol, String message) {
            return new StockQuote(symbol, null, "EUR", null, null, null, null, null, null, message);
        }
    }
}
