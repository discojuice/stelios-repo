package com.example.demo.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class CurrencyExchangeService {
    private static final Duration CACHE_TTL = Duration.ofMinutes(30);
    private final RestClient restClient = RestClient.builder().build();
    private final ConcurrentMap<String, CachedRate> cache = new ConcurrentHashMap<>();

    public BigDecimal rateToEur(String currency) {
        String code = currency == null ? "" : currency.toUpperCase(Locale.ROOT);
        if ("EUR".equals(code)) return BigDecimal.ONE;
        if (!code.matches("[A-Z]{3}")) throw new IllegalArgumentException("Unsupported currency code");

        CachedRate cached = cache.get(code);
        if (cached != null && cached.fetchedAt().plus(CACHE_TTL).isAfter(Instant.now())) {
            return cached.rate();
        }

        JsonNode response = restClient.get()
                .uri("https://api.frankfurter.app/latest?from={currency}&to=EUR", code)
                .retrieve()
                .body(JsonNode.class);

        JsonNode rateNode = response == null ? null : response.path("rates").path("EUR");
        if (rateNode == null || !rateNode.isNumber()) {
            throw new IllegalStateException("Could not retrieve " + code + " to EUR exchange rate");
        }

        BigDecimal rate = rateNode.decimalValue();
        cache.put(code, new CachedRate(rate, Instant.now()));
        return rate;
    }

    private record CachedRate(BigDecimal rate, Instant fetchedAt) {}
}
