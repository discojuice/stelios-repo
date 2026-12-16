package com.example.demo.service;

import com.example.demo.dto.StockPurchaseRequest;
import com.example.demo.entity.StockPurchase;
import com.example.demo.repository.StockPurchaseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StockPurchaseServiceTest {
    @Mock StockPurchaseRepository repository;
    @Mock CurrencyExchangeService exchangeService;
    @InjectMocks StockPurchaseService service;

    @Test
    void findAllReturnsRowsWithoutExchangeLookupWhenAlreadyUsd() {
        StockPurchase purchase = purchase("USD", "10.00", "9.00");
        when(repository.findAllByOrderByPurchasedAtDesc()).thenReturn(List.of(purchase));
        assertEquals(List.of(purchase), service.findAll());
        verifyNoInteractions(exchangeService);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void findAllNormalizesLegacyEurRowsAndSavesChanges() {
        StockPurchase eur = purchase("EUR", "10.00", "10.00");
        StockPurchase usd = purchase("USD", "5.00", "4.50");
        when(repository.findAllByOrderByPurchasedAtDesc()).thenReturn(List.of(eur, usd));
        when(exchangeService.rateToEur("USD")).thenReturn(new BigDecimal("0.9000"));
        List<StockPurchase> found = service.findAll();
        assertEquals("USD", eur.getCurrency());
        assertEquals(new BigDecimal("11.1111"), eur.getTotalAmount());
        assertEquals(new BigDecimal("0.9000"), eur.getExchangeRateToEur());
        assertSame(usd, found.get(1));
        verify(repository).saveAll(List.of(eur));
    }

    @Test
    void createsEuroPurchaseConvertedToStoredUsdAndKeepsHistoricalEuroCost() {
        when(exchangeService.rateToEur("USD")).thenReturn(new BigDecimal("0.9000"));
        stubSave();
        StockPurchase created = service.create(request(" brk.b ", " Berkshire ", "2", "90", "EUR"));
        assertEquals("BRK.B", created.getSymbol());
        assertEquals("Berkshire", created.getName());
        assertEquals(new BigDecimal("100.0000"), created.getTotalAmount());
        assertEquals("USD", created.getCurrency());
        assertEquals(new BigDecimal("90.0000"), created.getTotalAmountEur());
    }

    @Test
    void createsUsdPurchaseWithConvertedEuroValue() {
        org.mockito.Mockito.doReturn(new BigDecimal("0.9")).when(exchangeService).rateToEur("USD");
        stubSave();
        StockPurchase created = service.create(request("ABC", "Alpha", "1", "20", "usd"));
        assertEquals(new BigDecimal("20"), created.getTotalAmount());
        assertEquals(new BigDecimal("18.0000"), created.getTotalAmountEur());
        assertEquals(new BigDecimal("0.9"), created.getExchangeRateToEur());
    }

    @Test
    void importsLegacyRowsThroughTheNormalCreatePath() {
        when(exchangeService.rateToEur("USD")).thenReturn(new BigDecimal("0.9"));
        stubSave();
        List<StockPurchase> imported = service.importLegacy(List.of(
                request("A", "Alpha", "1", "10", "USD"),
                request("B", "Beta", "2", "20", "EUR")));
        assertEquals(2, imported.size());
        verify(repository, times(2)).save(any(StockPurchase.class));
    }

    @Test
    void rejectsInvalidInputs() {
        assertInvalid(null);
        assertInvalid(new StockPurchaseRequest(null, "Alpha", bd("1"), bd("1"), "EUR"));
        assertInvalid(request("BAD TICKER", "Alpha", "1", "1", "EUR"));
        assertInvalid(new StockPurchaseRequest("ABC", null, bd("1"), bd("1"), "EUR"));
        assertInvalid(request("ABC", " ", "1", "1", "EUR"));
        assertInvalid(request("ABC", "x".repeat(161), "1", "1", "EUR"));
        assertInvalid(request("ABC", "Alpha", "0", "1", "EUR"));
        assertInvalid(new StockPurchaseRequest("ABC", "Alpha", null, bd("1"), "EUR"));
        assertInvalid(request("ABC", "Alpha", "1", "0", "EUR"));
        assertInvalid(new StockPurchaseRequest("ABC", "Alpha", bd("1"), null, "EUR"));
        assertInvalid(new StockPurchaseRequest("ABC", "Alpha", bd("1"), bd("1"), null));
        assertInvalid(request("ABC", "Alpha", "1", "1", "GBP"));
        verifyNoInteractions(repository);
    }

    @Test
    void propagatesExchangeAndRepositoryFailures() {
        when(exchangeService.rateToEur("USD")).thenThrow(new IllegalStateException("rate unavailable"));
        assertThrows(IllegalStateException.class,
                () -> service.create(request("ABC", "Alpha", "1", "10", "USD")));

        org.mockito.Mockito.doReturn(new BigDecimal("0.9")).when(exchangeService).rateToEur("USD");
        when(repository.save(any(StockPurchase.class))).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class,
                () -> service.create(request("ABC", "Alpha", "1", "10", "USD")));
    }

    @Test
    void deletesExistingPurchaseAndRejectsMissingPurchase() {
        when(repository.existsById(4L)).thenReturn(true, false);
        service.delete(4L);
        verify(repository).deleteById(4L);
        assertThrows(IllegalArgumentException.class, () -> service.delete(4L));
    }

    @Test
    void deletesAllPurchasesForTrimmedSymbol() {
        service.deleteAllForSymbol(" ABC ");
        verify(repository).deleteBySymbolIgnoreCase("ABC");
    }

    private void assertInvalid(StockPurchaseRequest request) {
        assertThrows(IllegalArgumentException.class, () -> service.create(request));
    }

    private void stubSave() {
        when(repository.save(any(StockPurchase.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static StockPurchaseRequest request(String symbol, String name, String shares, String amount, String currency) {
        return new StockPurchaseRequest(symbol, name, bd(shares), bd(amount), currency);
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }

    private static StockPurchase purchase(String currency, String amount, String eur) {
        StockPurchase row = new StockPurchase();
        row.setCurrency(currency);
        row.setTotalAmount(bd(amount));
        row.setTotalAmountEur(bd(eur));
        return row;
    }
}
