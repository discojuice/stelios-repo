package com.example.demo.controller;

import com.example.demo.dto.StockPurchaseRequest;
import com.example.demo.entity.StockPurchase;
import com.example.demo.service.StockPurchaseService;
import com.example.demo.service.StockQuoteService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockControllersTest {
    @Test
    void purchaseControllerDelegatesReadCreateImportAndDeleteEndpoints() {
        StockPurchaseService service = mock(StockPurchaseService.class);
        StockPurchaseController controller = new StockPurchaseController(service);
        List<StockPurchase> rows = List.of(new StockPurchase());
        when(service.findAll()).thenReturn(rows);
        when(service.create(any())).thenReturn(rows.get(0));
        when(service.importLegacy(anyList())).thenReturn(rows);
        StockPurchaseRequest request = new StockPurchaseRequest("ABC", "Alpha", null, null, "USD");

        assertSame(rows, controller.all());
        assertSame(rows.get(0), controller.create(request));
        assertSame(rows, controller.importLegacy(List.of(request)));
        controller.delete(7L);
        controller.deleteForSymbol("ABC");

        verify(service).findAll();
        verify(service).create(request);
        verify(service).importLegacy(List.of(request));
        verify(service).delete(7L);
        verify(service).deleteAllForSymbol("ABC");
    }

    @Test
    void quoteControllerTrimsFiltersDeduplicatesAndCapsSymbolsAtThirty() {
        StockQuoteService service = mock(StockQuoteService.class);
        StockQuoteController controller = new StockQuoteController(service);
        List<String> symbols = new ArrayList<>();
        symbols.add(" A ");
        symbols.add("");
        symbols.add("A");
        for (int i = 0; i < 35; i++) symbols.add("T" + i);
        List<StockQuoteService.StockQuote> expected = List.of(
                new StockQuoteService.StockQuote("A", 1.0, "EUR", 0.0, 1L,
                        null, null, null, null, null));
        when(service.getQuotes(anyList())).thenReturn(expected);

        assertSame(expected, controller.quotes(String.join(",", symbols)));
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<String>> captured = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(service).getQuotes(captured.capture());
        assertEquals(30, captured.getValue().size());
        assertEquals("A", captured.getValue().get(0));
        assertEquals("T28", captured.getValue().get(29));
    }

    @Test
    void quoteControllerHandlesOnlyWhitespaceSymbols() {
        StockQuoteService service = mock(StockQuoteService.class);
        when(service.getQuotes(List.of())).thenReturn(List.of());
        assertEquals(List.of(), new StockQuoteController(service).quotes(" , , "));
        verify(service).getQuotes(List.of());
    }

    @Test
    void pingReturnsOk() {
        assertEquals("OK", new PingController().ping());
    }
}
