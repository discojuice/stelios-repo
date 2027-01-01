package com.example.demo.service;

import com.example.demo.entity.ScreenerWinner;
import com.example.demo.repository.ScreenerWinnerRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

@Service
public class ScreenerService {
    private static final Logger log = LoggerFactory.getLogger(ScreenerService.class);
    private static final YearMonth FIRST_MONTH = YearMonth.of(2026, 11);
    private static final Pattern SIMPLE_US_SYMBOL = Pattern.compile("^[A-Z][A-Z0-9-]{0,9}$");
    private static final Set<String> SUPPORTED_SUFFIXES = Set.of(
            "L", "DE", "PA", "AS", "MC", "MI", "BR", "LS", "HE", "ST", "CO", "OL", "AT", "VI", "IR");

    private final ScreenerWinnerRepository repository;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final ExecutorService workerPool = Executors.newFixedThreadPool(12);
    private final AtomicBoolean calculating = new AtomicBoolean(false);

    public ScreenerService(ScreenerWinnerRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(6000);
        factory.setReadTimeout(12000);
        this.restClient = RestClient.builder().requestFactory(factory)
                .defaultHeader("User-Agent", "Mozilla/5.0 StockScreener/1.0")
                .build();
    }

    public ScreenerSnapshot loadWinners() {
        List<ScreenerWinner> saved = repository.findAll();
        Map<String, ScreenerWinner> byPeriod = new HashMap<>();
        saved.forEach(w -> byPeriod.put(w.getPeriodKey(), w));
        List<String> completedMonths = completedMonthKeys();
        boolean yearComplete = isPeriodClosed(YearMonth.of(2026, 12));
        boolean hasMissing = completedMonths.stream().anyMatch(key -> !byPeriod.containsKey(key))
                || (yearComplete && !byPeriod.containsKey("2026"));
        if (hasMissing && calculating.compareAndSet(false, true)) {
            CompletableFuture.runAsync(this::calculateMissing, workerPool)
                    .whenComplete((ignored, error) -> {
                        if (error != null) log.error("Screener calculation failed", error);
                        calculating.set(false);
                    });
        }

        List<PeriodWinner> months = new ArrayList<>();
        for (YearMonth period : displayedMonths()) {
            months.add(toPeriodWinner(period.toString(), period.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                            + " " + period.getYear(), byPeriod.get(period.toString()),
                    isPeriodClosed(period)));
        }
        String annualLabel = yearComplete ? "2026 full year" : "2026 year to date";
        return new ScreenerSnapshot(months, List.of(toPeriodWinner("2026", annualLabel,
                byPeriod.get("2026"), yearComplete)), calculating.get(),
                "Each completed period is calculated once and stored in the database; later visits load the saved result. The eligible global list refreshes from a public market-cap ranking when a missing period is calculated. Broker availability is best-effort by supported US, UK and EEA listing market because neither app exposes a public live catalog for unauthenticated checks.");
    }

    private PeriodWinner toPeriodWinner(String key, String label, ScreenerWinner saved, boolean closed) {
        if (saved == null) {
            String pending = closed ? (calculating.get() ? "Calculating" : "Data unavailable; reload to retry")
                    : "Pending until the period closes";
            return new PeriodWinner(label, new Winner("", "", "", "pending", pending), pending, key);
        }
        String status = saved.getPricedStocks() >= saved.getUniverseStocks() ? "confirmed" : "provisional";
        return new PeriodWinner(label,
                new Winner(saved.getSymbol(), saved.getCompanyName(),
                        (saved.getReturnPercent().signum() >= 0 ? "+" : "")
                                + saved.getReturnPercent().setScale(2, RoundingMode.HALF_UP).toPlainString() + "%",
                        status, "https://finance.yahoo.com/quote/" + saved.getSymbol().replace(".", "-") + "/"),
                "", saved.getPeriodKey());
    }

    private List<YearMonth> displayedMonths() {
        return List.of(YearMonth.of(2026, 11), YearMonth.of(2026, 12), YearMonth.of(2027, 1),
                YearMonth.of(2027, 2), YearMonth.of(2027, 3));
    }

    private List<String> completedMonthKeys() {
        YearMonth last = YearMonth.now(ZoneOffset.UTC);
        if (!isPeriodClosed(last)) last = last.minusMonths(1);
        List<String> keys = new ArrayList<>();
        for (YearMonth p = FIRST_MONTH; !p.isAfter(last); p = p.plusMonths(1)) keys.add(p.toString());
        return keys;
    }

    private boolean isPeriodClosed(YearMonth period) {
        LocalDate nowDate = LocalDate.now(ZoneOffset.UTC);
        LocalDate end = period.atEndOfMonth();
        if (nowDate.isAfter(end)) return true;
        // US markets close after most European markets; wait until their close on the final calendar day.
        return nowDate.equals(end) && java.time.LocalTime.now(ZoneOffset.UTC).getHour() >= 23;
    }

    private void calculateMissing() {
        try {
            Map<String, ScreenerWinner> saved = new HashMap<>();
            repository.findAll().forEach(w -> saved.put(w.getPeriodKey(), w));
            List<YearMonth> periods = completedMonthKeys().stream().map(YearMonth::parse)
                    .filter(p -> !saved.containsKey(p.toString())).toList();
            boolean calculateYear = isPeriodClosed(YearMonth.of(2026, 12)) && !saved.containsKey("2026");
            if (periods.isEmpty() && !calculateYear) return;

            Universe universe = loadUniverse();
            if (universe.candidates().isEmpty()) throw new IllegalStateException("No eligible screener stocks were loaded");
            log.info("Calculating missing screener periods for {} stocks", universe.candidates().size());
            List<CompletableFuture<PriceHistory>> futures = universe.candidates().stream()
                    .map(candidate -> CompletableFuture.supplyAsync(() -> fetchHistory(candidate), workerPool))
                    .toList();
            List<PriceHistory> histories = futures.stream().map(CompletableFuture::join)
                    .filter(history -> history != null).toList();
            if (histories.isEmpty()) throw new IllegalStateException("Price provider returned no stock histories");

            for (YearMonth period : periods) {
                WinnerChoice winner = findWinner(histories, period.minusMonths(1), period,
                        universe.expectedSize());
                if (winner != null) save(period.toString(), period.toString(), winner);
            }
            if (calculateYear) {
                WinnerChoice winner = findWinner(histories, YearMonth.of(2025, 12), YearMonth.of(2026, 12),
                        universe.expectedSize());
                if (winner != null) save("2026", "2026 full year", winner);
            }
        } finally {
            // The caller clears the running flag after this method returns.
        }
    }

    private WinnerChoice findWinner(List<PriceHistory> histories, YearMonth start, YearMonth end,
                                    int universeSize) {
        WinnerChoice best = null;
        int priced = 0;
        for (PriceHistory history : histories) {
            BigDecimal startClose = history.monthlyCloses().get(start);
            BigDecimal endClose = history.monthlyCloses().get(end);
            if (startClose == null || endClose == null || startClose.signum() <= 0) continue;
            priced++;
            BigDecimal percent = endClose.subtract(startClose)
                    .multiply(BigDecimal.valueOf(100)).divide(startClose, 8, RoundingMode.HALF_UP);
            if (best == null || percent.compareTo(best.returnPercent()) > 0) {
                best = new WinnerChoice(history.candidate(), percent, 0, universeSize);
            }
        }
        return best == null ? null : new WinnerChoice(best.candidate(), best.returnPercent(), priced, universeSize);
    }

    private void save(String key, String label, WinnerChoice choice) {
        ScreenerWinner row = repository.findById(key).orElseGet(ScreenerWinner::new);
        row.setPeriodKey(key);
        row.setLabel(label);
        row.setSymbol(choice.candidate().symbol());
        row.setCompanyName(choice.candidate().name());
        row.setReturnPercent(choice.returnPercent());
        row.setPricedStocks(choice.pricedStocks());
        row.setUniverseStocks(choice.universeSize());
        row.setCalculatedAt(Instant.now());
        repository.save(row);
    }

    private Universe loadUniverse() {
        Set<String> spSymbols = new HashSet<>();
        List<Candidate> result = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("data/sp500.json").getInputStream(), StandardCharsets.UTF_8))) {
            JsonNode stocks = objectMapper.readTree(reader);
            for (JsonNode stock : stocks) {
                String symbol = stock.path("symbol").asText().trim().toUpperCase(Locale.ROOT);
                String name = stock.path("name").asText(symbol);
                if (!symbol.isBlank()) {
                    spSymbols.add(canonical(symbol));
                    result.add(new Candidate(symbol, name, "sp500"));
                }
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Could not read the S&P 500 stock universe", ex);
        }

        String csv = restClient.get().uri("https://companiesmarketcap.com/?download=csv")
                .retrieve().body(String.class);
        List<List<String>> rows = parseCsv(csv == null ? "" : csv);
        if (rows.size() < 2) throw new IllegalStateException("Market-cap ranking did not return stock rows");
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < rows.get(0).size(); i++) header.put(rows.get(0).get(i).trim().toLowerCase(Locale.ROOT), i);
        int symbolIndex = header.getOrDefault("symbol", -1);
        int nameIndex = header.getOrDefault("name", -1);
        if (symbolIndex < 0 || nameIndex < 0) throw new IllegalStateException("Unexpected market-cap ranking format");
        Set<String> added = new HashSet<>(spSymbols);
        int globalCount = 0;
        for (int i = 1; i < rows.size() && globalCount < 100; i++) {
            List<String> row = rows.get(i);
            if (symbolIndex >= row.size() || nameIndex >= row.size()) continue;
            String symbol = row.get(symbolIndex).trim().toUpperCase(Locale.ROOT);
            String name = row.get(nameIndex).trim();
            if (symbol.isBlank() || name.isBlank() || !supportedListing(symbol)) continue;
            String canonical = canonical(symbol);
            if (spSymbols.contains(canonical) || !added.add(canonical)) continue;
            result.add(new Candidate(symbol, name, "global100"));
            globalCount++;
        }
        if (globalCount < 100) log.warn("Only {} eligible global stocks found outside the S&P 500", globalCount);
        return new Universe(result, result.size() + Math.max(0, 100 - globalCount));
    }

    private boolean supportedListing(String symbol) {
        int dot = symbol.lastIndexOf('.');
        if (dot < 0) return SIMPLE_US_SYMBOL.matcher(symbol).matches();
        String suffix = symbol.substring(dot + 1);
        return SUPPORTED_SUFFIXES.contains(suffix);
    }

    private String canonical(String symbol) {
        return symbol.toUpperCase(Locale.ROOT).replace('.', '-');
    }

    private List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                else quoted = !quoted;
            } else if (ch == ',' && !quoted) {
                row.add(cell.toString()); cell.setLength(0);
            } else if ((ch == '\n' || ch == '\r') && !quoted) {
                if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString()); cell.setLength(0);
                if (row.stream().anyMatch(value -> !value.isBlank())) rows.add(row);
                row = new ArrayList<>();
            } else cell.append(ch);
        }
        if (!cell.isEmpty() || !row.isEmpty()) { row.add(cell.toString()); rows.add(row); }
        return rows;
    }

    private PriceHistory fetchHistory(Candidate candidate) {
        try {
            String yahooSymbol = yahooSymbol(candidate.symbol());
            JsonNode root = restClient.get()
                    .uri("https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?range=2y&interval=1mo&events=div%2Csplits", yahooSymbol)
                    .retrieve().body(JsonNode.class);
            JsonNode result = root == null ? null : root.path("chart").path("result").path(0);
            JsonNode timestamps = result == null ? null : result.path("timestamp");
            JsonNode closes = result == null ? null : result.path("indicators").path("quote").path(0).path("close");
            if (timestamps == null || closes == null || !timestamps.isArray()) return null;
            String timezone = result.path("meta").path("exchangeTimezoneName").asText("UTC");
            ZoneId zone = ZoneId.of(timezone);
            Map<YearMonth, BigDecimal> monthly = new HashMap<>();
            for (int i = 0; i < timestamps.size() && i < closes.size(); i++) {
                if (closes.get(i).isNull()) continue;
                YearMonth month = YearMonth.from(Instant.ofEpochSecond(timestamps.get(i).asLong()).atZone(zone));
                monthly.put(month, closes.get(i).decimalValue());
            }
            return new PriceHistory(candidate, monthly);
        } catch (Exception ex) {
            log.debug("No history for {}: {}", candidate.symbol(), ex.getMessage());
            return null;
        }
    }

    private String yahooSymbol(String symbol) {
        int dot = symbol.lastIndexOf('.');
        if (dot > 0) {
            String suffix = symbol.substring(dot + 1);
            if (SUPPORTED_SUFFIXES.contains(suffix)) return symbol;
            return symbol.substring(0, dot) + "-" + suffix;
        }
        return symbol;
    }

    private record Candidate(String symbol, String name, String group) {}
    private record Universe(List<Candidate> candidates, int expectedSize) {}
    private record PriceHistory(Candidate candidate, Map<YearMonth, BigDecimal> monthlyCloses) {}
    private record WinnerChoice(Candidate candidate, BigDecimal returnPercent, int pricedStocks, int universeSize) {}
    public record Winner(String ticker, String name, String returnPercent, String status, String source) {}
    public record PeriodWinner(String label, Winner winner, String message, String periodKey) {}
    public record ScreenerSnapshot(List<PeriodWinner> months, List<PeriodWinner> annual,
                                   boolean calculating, String methodology) {}
}
