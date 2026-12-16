import { HttpErrorResponse } from '@angular/common/http';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { InvestmentsComponent } from './investments.component';

describe('InvestmentsComponent', () => {
  let component: InvestmentsComponent;
  let http: { get: ReturnType<typeof vi.fn>; post: ReturnType<typeof vi.fn>; delete: ReturnType<typeof vi.fn> };
  let cdr: { markForCheck: ReturnType<typeof vi.fn> };

  const purchase = (overrides: Record<string, unknown> = {}) => ({
    id: 1, symbol: 'ABC', name: 'Alpha', shares: 2, totalAmount: 20, currency: 'USD',
    exchangeRateToEur: 0.9, totalAmountEur: 18, purchasedAt: '2025-01-01T00:00:00Z', ...overrides
  });

  beforeEach(() => {
    const stored = new Map<string, string>();
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => stored.get(key) ?? null,
      setItem: (key: string, value: string) => stored.set(key, String(value)),
      removeItem: (key: string) => stored.delete(key),
      clear: () => stored.clear()
    });
    localStorage.clear();
    http = { get: vi.fn(() => of([])), post: vi.fn(() => of(purchase())), delete: vi.fn(() => of(void 0)) };
    cdr = { markForCheck: vi.fn() };
    component = new InvestmentsComponent(http as never, cdr as never);
  });

  it('initializes, loads saved watchlist and reports malformed saved data', () => {
    localStorage.setItem('stelios-stock-watchlist-v1', JSON.stringify([{ symbol: 'ABC', name: 'Alpha' }]));
    component.ngOnInit();
    expect(component.holdings[0].symbol).toBe('ABC');
    expect(component.loadingUniverse).toBe(false);
    expect(component.loadingPortfolio).toBe(false);

    localStorage.setItem('stelios-stock-watchlist-v1', '{bad');
    const invalid = new InvestmentsComponent(http as never, cdr as never);
    invalid.ngOnInit();
    expect(invalid.error).toContain('Saved stock list');
  });

  it('handles stock universe and purchase history loading failures', () => {
    http.get.mockImplementation((url: string) => throwError(() => new Error(url)));
    component.ngOnInit();
    expect(component.error).toContain('Could not load purchase history');
    expect(component.loadingUniverse).toBe(false);
  });

  it('rebuilds purchases, aggregates holdings and sorts newest history first', () => {
    component.watchlist = [{ symbol: 'ABC', name: 'Old name' }];
    component.purchases = [
      purchase({ id: 1, name: 'Alpha', shares: 1, totalAmountEur: 5, purchasedAt: '2024-01-01' }),
      purchase({ id: 2, name: 'Alpha Ltd', shares: 3, totalAmountEur: 12, purchasedAt: '2025-01-01' }),
      purchase({ id: 3, symbol: 'XYZ', name: '', shares: 1, totalAmountEur: 4 })
    ] as never;
    (component as never as { rebuildHoldings: () => void }).rebuildHoldings();
    expect(component.holdings.find(h => h.symbol === 'ABC')).toMatchObject({ name: 'Alpha Ltd', shares: 4, totalCostEur: 17 });
    expect(component.holdings.find(h => h.symbol === 'ABC')?.purchases[0].id).toBe(2);
    expect(component.holdings.find(h => h.symbol === 'XYZ')?.name).toBe('XYZ');
  });

  it('filters available constituents by symbol or name, excludes held stocks and limits results', () => {
    component.watchlist = [{ symbol: 'ABC', name: 'Alpha' }];
    component.holdings = [{ symbol: 'ABC', name: 'Alpha', shares: 0, totalCostEur: 0, purchases: [] }];
    component.universe = Array.from({ length: 14 }, (_, i) => ({ symbol: `A${i}`, name: `Alpha ${i}` }));
    component.universe.push({ symbol: 'ABC', name: 'Alpha' });
    component.searchTerm = ' alpha ';
    expect(component.filteredStocks).toHaveLength(10);
    component.searchTerm = 'a13';
    expect(component.filteredStocks[0].symbol).toBe('A13');
    component.searchTerm = ' ';
    expect(component.filteredStocks).toEqual([]);
  });

  it('closes search only when a click is outside its box', () => {
    const inside = document.createElement('button');
    component.searchFocused = true;
    component.closeSearchOnOutsideClick({ target: inside } as unknown as MouseEvent);
    expect(component.searchFocused).toBe(true);
    component['stockSearchBox'] = { nativeElement: { contains: () => false } } as never;
    component.closeSearchOnOutsideClick({ target: inside } as unknown as MouseEvent);
    expect(component.searchFocused).toBe(false);
  });

  it('calculates totals, per-holding values, sorted order and money formatting', () => {
    component.holdings = [
      { symbol: 'B', name: 'Beta', shares: 3, totalCostEur: 12, purchases: [] },
      { symbol: 'A', name: 'Alpha', shares: 2, totalCostEur: 10, purchases: [] }
    ];
    component.quotes = {
      A: { symbol: 'A', price: 4, currency: 'EUR', changePercent: null, updatedAt: null },
      B: { symbol: 'B', price: 5, currency: 'EUR', changePercent: null, updatedAt: null }
    };
    expect(component.totalValue).toBe(23);
    expect(component.totalCost).toBe(22);
    expect(component.totalProfit).toBe(1);
    expect(component.totalProfitPercent).toBeCloseTo(100 / 22);
    expect(component.sortedHoldings.map(h => h.symbol)).toEqual(['B', 'A']);
    expect(component.marketValue(component.holdings[0])).toBe(15);
    expect(component.averageCost(component.holdings[0])).toBe(4);
    expect(component.profit(component.holdings[0])).toBe(3);
    expect(component.profitPercent(component.holdings[0])).toBe(25);
    expect(component.quote('missing')).toBeUndefined();
    expect(component.formatMoney(10)).toContain('10');
    component.holdings = [{ symbol: 'Z', name: 'Z', shares: 0, totalCostEur: 0, purchases: [] }];
    expect(component.totalProfitPercent).toBe(0);
    expect(component.profitPercent(component.holdings[0])).toBe(0);
    expect(component.averageCost(component.holdings[0])).toBe(0);
  });

  it('adds a custom ticker after normalizing it and rejects invalid or duplicate tickers', () => {
    component.customTicker = ' brk.b ';
    component.addCustomTicker();
    expect(component.watchlist).toEqual([{ symbol: 'BRK.B', name: 'BRK.B' }]);
    expect(http.get).toHaveBeenCalled();
    component.customTicker = 'BAD TICKER';
    component.addCustomTicker();
    expect(component.error).toContain('valid ticker');
    component.customTicker = 'BRK.B';
    component.addCustomTicker();
    expect(component.error).toContain('already');
  });

  it('adds stocks and ignores an already tracked stock', () => {
    component.addStock({ symbol: 'ABC', name: 'Alpha' });
    component.searchTerm = 'abc';
    component.searchFocused = true;
    component.addStock({ symbol: 'ABC', name: 'Alpha' });
    expect(component.watchlist).toHaveLength(1);
    expect(component.searchTerm).toBe('abc');
    expect(JSON.parse(localStorage.getItem('stelios-stock-watchlist-v1')!)).toHaveLength(1);
  });

  it('loads quotes, marks missing quotes and reports provider errors', () => {
    component.holdings = [
      { symbol: 'ABC', name: 'Alpha', shares: 0, totalCostEur: 0, purchases: [] },
      { symbol: 'XYZ', name: 'X', shares: 0, totalCostEur: 0, purchases: [] }
    ];
    http.get.mockReturnValueOnce(of([{ symbol: 'ABC', price: 5, currency: 'EUR', changePercent: 1, updatedAt: 1 }]));
    component.refreshQuotes();
    expect(component.quote('ABC')?.price).toBe(5);
    expect(component.quote('XYZ')?.error).toContain('no result');
    expect(component.loading).toBe(false);
    http.get.mockReturnValueOnce(throwError(() => new Error('offline')));
    component.refreshQuotes(['ABC']);
    expect(component.quote('ABC')?.price).toBeNull();
    expect(component.error).toContain('could not be retrieved');
    component.holdings = [];
    component.refreshQuotes();
    expect(component.lastUpdated).toBeInstanceOf(Date);
  });

  it('opens and closes buy and history dialogs and estimates a unit price', () => {
    const holding = { symbol: 'ABC', name: 'Alpha', shares: 1, totalCostEur: 3, purchases: [] };
    component.error = 'old error';
    component.openBuy(holding);
    expect(component.showBuyDialog).toBe(true);
    expect(component.error).toBe('');
    component.buyForm = { shares: 2, totalAmount: 10, currency: 'EUR' };
    expect(component.estimatedPurchasePrice).toBe(5);
    component.buyForm.totalAmount = null;
    expect(component.estimatedPurchasePrice).toBeNull();
    component.closeBuy();
    expect(component.selected).toBeNull();
    component.openHistory(holding);
    expect(component.getHistory(holding)).toBe(holding.purchases);
    component.closeHistory();
    expect(component.showHistoryDialog).toBe(false);
  });

  it('validates purchase input and saves a valid purchase', () => {
    component.openBuy({ symbol: 'ABC', name: 'Alpha', shares: 0, totalCostEur: 0, purchases: [] });
    component.saveBuy();
    expect(component.error).toContain('greater than zero');
    component.buyForm = { shares: 2, totalAmount: 12, currency: 'USD' };
    component.saveBuy();
    expect(http.post).toHaveBeenCalled();
    expect(component.purchases).toHaveLength(1);
    expect(component.savingPurchase).toBe(false);
    expect(component.showBuyDialog).toBe(false);
  });

  it('maps purchase failures and handles an absent selection', () => {
    component.saveBuy();
    expect(component.error).toContain('greater than zero');
    component.selected = { symbol: 'ABC', name: 'Alpha' };
    component.buyForm = { shares: 1, totalAmount: 10, currency: 'EUR' };
    http.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
    component.saveBuy();
    expect(component.error).toContain('backend could not be reached');
    http.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { message: 'Bad input' } })));
    component.saveBuy();
    expect(component.error).toBe('Bad input');
    http.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })));
    component.saveBuy();
    expect(component.error).toContain('403');
    http.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
    component.saveBuy();
    expect(component.error).toContain('not found');
    http.post.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    component.saveBuy();
    expect(component.error).toContain('500');
    http.post.mockReturnValueOnce(throwError(() => new Error('timeout')));
    component.saveBuy();
    expect(component.error).toContain('timed out');
  });

  it('deletes a purchase, maintains history and handles a failed deletion', () => {
    const record = purchase() as never;
    component.purchases = [record];
    component.historyStock = { symbol: 'ABC', name: 'Alpha', shares: 2, totalCostEur: 18, purchases: [record] };
    vi.stubGlobal('confirm', vi.fn(() => false));
    component.deletePurchase(record);
    expect(http.delete).not.toHaveBeenCalled();
    vi.stubGlobal('confirm', vi.fn(() => true));
    component.deletePurchase(record);
    expect(component.purchases).toEqual([]);
    expect(component.historyStock).toBeNull();
    component.purchases = [record];
    http.delete.mockReturnValueOnce(throwError(() => new Error('failure')));
    component.deletePurchase(record);
    expect(component.error).toContain('Could not delete');
    vi.unstubAllGlobals();
  });

  it('removes watchlist-only stocks locally and purchase holdings after server confirmation', () => {
    const watch = { symbol: 'ABC', name: 'Alpha', shares: 0, totalCostEur: 0, purchases: [] };
    component.watchlist = [{ symbol: 'ABC', name: 'Alpha' }];
    component.quotes['ABC'] = { symbol: 'ABC', price: 1, currency: 'EUR', changePercent: 0, updatedAt: 1 };
    vi.stubGlobal('confirm', vi.fn(() => false));
    component.removeStock(watch);
    expect(component.watchlist).toHaveLength(1);
    vi.stubGlobal('confirm', vi.fn(() => true));
    component.removeStock(watch);
    expect(component.watchlist).toHaveLength(0);
    const owned = { ...watch, shares: 2, totalCostEur: 10 };
    component.watchlist = [{ symbol: 'ABC', name: 'Alpha' }];
    component.purchases = [purchase() as never];
    component.removeStock(owned);
    expect(component.purchases).toEqual([]);
    component.watchlist = [{ symbol: 'ABC', name: 'Alpha' }];
    http.delete.mockReturnValueOnce(throwError(() => new Error('failure')));
    component.removeStock(owned);
    expect(component.watchlist).toHaveLength(1);
    expect(component.error).toContain('nothing was removed locally');
    vi.unstubAllGlobals();
  });
});
