package com.example.demo.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ConcurrentMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CurrencyExchangeServiceTest {
    @Test
    void returnsEurIdentityWithoutCallingTheProviderAndRejectsUnsupportedCodes() {
        CurrencyExchangeService service = new CurrencyExchangeService();
        assertEquals(BigDecimal.ONE, service.rateToEur("eur"));
        assertThrows(IllegalArgumentException.class, () -> service.rateToEur("GBP"));
        assertThrows(IllegalArgumentException.class, () -> service.rateToEur(null));
    }

    @Test
    void retrievesAndCachesUsdRate() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.frankfurter.app/latest?from=USD&to=EUR"))
                .andRespond(withSuccess("{\"rates\":{\"EUR\":0.92}}", MediaType.APPLICATION_JSON));
        CurrencyExchangeService service = new CurrencyExchangeService(builder.build());
        assertEquals(new BigDecimal("0.92"), service.rateToEur("usd"));
        assertEquals(new BigDecimal("0.92"), service.rateToEur("USD"));
        server.verify();
    }

    @Test
    void refreshesExpiredCacheEntry() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.frankfurter.app/latest?from=USD&to=EUR"))
                .andRespond(withSuccess("{\"rates\":{\"EUR\":0.91}}", MediaType.APPLICATION_JSON));
        CurrencyExchangeService service = new CurrencyExchangeService(builder.build());
        Field cacheField = CurrencyExchangeService.class.getDeclaredField("cache");
        cacheField.setAccessible(true);
        Class<?> cachedRateType = Class.forName(CurrencyExchangeService.class.getName() + "$CachedRate");
        Constructor<?> constructor = cachedRateType.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object expired = constructor.newInstance(new BigDecimal("0.8"), Instant.now().minus(31, ChronoUnit.MINUTES));
        @SuppressWarnings("unchecked")
        ConcurrentMap<String, Object> cache = (ConcurrentMap<String, Object>) cacheField.get(service);
        cache.put("USD", expired);
        assertEquals(new BigDecimal("0.91"), service.rateToEur("USD"));
        server.verify();
    }

    @Test
    void rejectsMalformedProviderDataAndWrapsProviderFailures() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.frankfurter.app/latest?from=USD&to=EUR"))
                .andRespond(withSuccess("{\"rates\":{}}", MediaType.APPLICATION_JSON));
        CurrencyExchangeService service = new CurrencyExchangeService(builder.build());
        IllegalStateException malformed = assertThrows(IllegalStateException.class, () -> service.rateToEur("USD"));
        assertTrue(malformed.getMessage().contains("Could not retrieve"));
        server.verify();

        RestClient.Builder failingBuilder = RestClient.builder();
        MockRestServiceServer failingServer = MockRestServiceServer.bindTo(failingBuilder).build();
        failingServer.expect(requestTo("https://api.frankfurter.app/latest?from=USD&to=EUR"))
                .andRespond(request -> { throw new IllegalStateException("provider down"); });
        IllegalStateException failed = assertThrows(IllegalStateException.class,
                () -> new CurrencyExchangeService(failingBuilder.build()).rateToEur("USD"));
        assertTrue(failed.getCause() instanceof IllegalStateException);
        failingServer.verify();
    }

    @Test
    void handlesAnEmptyProviderResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.frankfurter.app/latest?from=USD&to=EUR"))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new CurrencyExchangeService(builder.build()).rateToEur("USD"));
        assertTrue(failure.getMessage().contains("Could not retrieve"));
        server.verify();
    }
}
