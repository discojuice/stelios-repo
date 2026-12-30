package com.example.demo.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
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
    private static final Logger log = LoggerFactory.getLogger(CurrencyExchangeService.class);
    private static final Duration CACHE_TTL = Duration.ofMinutes(30);
    private final RestClient restClient;
    private final ConcurrentMap<String, CachedRate> cache = new ConcurrentHashMap<>();

    public CurrencyExchangeService() {
        this(createRestClient());
    }

    CurrencyExchangeService(RestClient restClient) {
        this.restClient = restClient;
    }

    private static RestClient createRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(8000);
        return RestClient.builder().requestFactory(factory).build();
    }

    public BigDecimal rateToEur(String currency) {
        String code = currency == null ? "" : currency.toUpperCase(Locale.ROOT);
        if ("EUR".equals(code)) return BigDecimal.ONE;
        if (!"USD".equals(code)) throw new IllegalArgumentException("Only EUR and USD purchases are supported");

        CachedRate cached = cache.get(code);
        if (cached != null && cached.fetchedAt().plus(CACHE_TTL).isAfter(Instant.now())) {
            return cached.rate();
        }

        return fetchRateToEur(code);
    }

    public BigDecimal refreshRateToEur(String currency) {
        String code = currency == null ? "" : currency.toUpperCase(Locale.ROOT);
        if ("EUR".equals(code)) return BigDecimal.ONE;
        if (!"USD".equals(code)) throw new IllegalArgumentException("Only EUR and USD purchases are supported");
        return fetchRateToEur(code);
    }

    private BigDecimal fetchRateToEur(String code) {
        try {
            JsonNode response = restClient.get()
                    .uri("https://api.frankfurter.app/latest?from={currency}&to=EUR", code)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode rateNode = response == null ? null : response.path("rates").path("EUR");
            if (rateNode == null || !rateNode.isNumber()) {
                throw new IllegalStateException("Frankfurter did not return a USD/EUR exchange rate");
            }
            BigDecimal rate = rateNode.decimalValue();
            cache.put(code, new CachedRate(rate, Instant.now()));
            return rate;
        } catch (Exception ex) {
            log.error("Unable to retrieve {} to EUR exchange rate: {}", code, ex.toString(), ex);
            throw new IllegalStateException("Could not retrieve the USD/EUR exchange rate. Please try again.", ex);
        }
    }

    private record CachedRate(BigDecimal rate, Instant fetchedAt) {}
}
