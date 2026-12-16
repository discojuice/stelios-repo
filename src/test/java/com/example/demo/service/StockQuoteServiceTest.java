package com.example.demo.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class StockQuoteServiceTest {
    @Test
    void fetchesQuoteConvertsCurrencyAndCalculatesPercentChange() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/BRK-B?range=1d&interval=1d"))
                .andRespond(withSuccess("""
                        {"chart":{"result":[{"meta":{"regularMarketPrice":110,"currency":"USD",
                        "chartPreviousClose":100,"regularMarketTime":123}}],"error":null}}
                        """, MediaType.APPLICATION_JSON));
        CurrencyExchangeService exchange = mock(CurrencyExchangeService.class);
        when(exchange.rateToEur("USD")).thenReturn(new java.math.BigDecimal("0.9"));
        StockQuoteService service = new StockQuoteService(exchange, builder.build());
        StockQuoteService.StockQuote quote = service.getQuotes(List.of("brk.b")).get(0);
        assertEquals("BRK.B", quote.symbol());
        assertEquals(99.0, quote.price());
        assertEquals("EUR", quote.currency());
        assertEquals(10.0, quote.changePercent());
        assertEquals(123L, quote.updatedAt());
        assertNull(quote.error());
        verify(exchange).rateToEur("USD");
        server.verify();
    }

    @Test
    void supportsProviderDefaultsAndZeroPreviousClose() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/ABC?range=1d&interval=1d"))
                .andRespond(withSuccess("{\"chart\":{\"result\":[{\"meta\":{\"regularMarketPrice\":7,\"previousClose\":0}}]}}", MediaType.APPLICATION_JSON));
        CurrencyExchangeService exchange = mock(CurrencyExchangeService.class);
        when(exchange.rateToEur("USD")).thenReturn(java.math.BigDecimal.ONE);
        StockQuoteService.StockQuote quote = new StockQuoteService(exchange, builder.build()).getQuotes(List.of("ABC")).get(0);
        assertEquals(0.0, quote.changePercent());
        assertNotNull(quote.updatedAt());
        verify(exchange).rateToEur("USD");
        server.verify();
    }

    @Test
    void returnsInvalidTickerWithoutCallingProvider() {
        CurrencyExchangeService exchange = mock(CurrencyExchangeService.class);
        StockQuoteService.StockQuote quote = new StockQuoteService(exchange)
                .getQuotes(List.of("bad ticker", "toolongticker123456")).get(0);
        assertEquals("BAD TICKER", quote.symbol());
        assertNull(quote.price());
        assertEquals("Invalid ticker symbol", quote.error());
        assertNull(quote.changePercent());
        assertNull(quote.updatedAt());
        verifyNoInteractions(exchange);
    }

    @Test
    void reportsEmptyAndMissingQuoteResponses() {
        RestClient.Builder emptyBuilder = RestClient.builder();
        MockRestServiceServer emptyServer = MockRestServiceServer.bindTo(emptyBuilder).build();
        emptyServer.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/ABC?range=1d&interval=1d"))
                .andRespond(withSuccess("null", MediaType.APPLICATION_JSON));
        StockQuoteService.StockQuote empty = new StockQuoteService(mock(CurrencyExchangeService.class), emptyBuilder.build())
                .getQuotes(List.of("ABC")).get(0);
        assertNull(empty.price());
        assertNotNull(empty.error());
        emptyServer.verify();

        RestClient.Builder missingBuilder = RestClient.builder();
        MockRestServiceServer missingServer = MockRestServiceServer.bindTo(missingBuilder).build();
        missingServer.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/ABC?range=1d&interval=1d"))
                .andRespond(withSuccess("{\"chart\":{\"result\":[{\"meta\":{}}],\"error\":{\"description\":\"Unknown symbol\"}}}", MediaType.APPLICATION_JSON));
        StockQuoteService.StockQuote missing = new StockQuoteService(mock(CurrencyExchangeService.class), missingBuilder.build())
                .getQuotes(List.of("ABC")).get(0);
        assertEquals("Unknown symbol", missing.error());
        missingServer.verify();

        RestClient.Builder noBodyBuilder = RestClient.builder();
        MockRestServiceServer noBodyServer = MockRestServiceServer.bindTo(noBodyBuilder).build();
        noBodyServer.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/ABC?range=1d&interval=1d"))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));
        StockQuoteService.StockQuote noBody = new StockQuoteService(mock(CurrencyExchangeService.class), noBodyBuilder.build())
                .getQuotes(List.of("ABC")).get(0);
        assertEquals("Empty response from Yahoo Finance", noBody.error());
        noBodyServer.verify();
    }

    @Test
    void reportsQuoteProviderFailuresWithSafeMessages() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/ABC?range=1d&interval=1d"))
                .andRespond(request -> { throw new IllegalStateException("network error"); });
        StockQuoteService.StockQuote quote = new StockQuoteService(mock(CurrencyExchangeService.class), builder.build())
                .getQuotes(List.of("ABC")).get(0);
        assertTrue(quote.error().contains("network error"));
        server.verify();

        for (RuntimeException cause : List.of(new IllegalStateException((String) null), new IllegalArgumentException(" "), new RuntimeException("x".repeat(200)))) {
            RestClient.Builder responseBuilder = RestClient.builder();
            MockRestServiceServer responseServer = MockRestServiceServer.bindTo(responseBuilder).build();
            responseServer.expect(requestTo("https://query1.finance.yahoo.com/v8/finance/chart/ABC?range=1d&interval=1d"))
                    .andRespond(withSuccess("{\"chart\":{\"result\":[{\"meta\":{\"regularMarketPrice\":1}}]}}", MediaType.APPLICATION_JSON));
            CurrencyExchangeService exchange = mock(CurrencyExchangeService.class);
            when(exchange.rateToEur("USD")).thenThrow(cause);
            String message = new StockQuoteService(exchange, responseBuilder.build()).getQuotes(List.of("ABC")).get(0).error();
            assertTrue(message.startsWith("Quote lookup failed: "));
            assertTrue(message.length() <= "Quote lookup failed: ".length() + 180);
            responseServer.verify();
        }
    }
}
