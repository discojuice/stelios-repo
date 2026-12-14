import { CommonModule } from '@angular/common';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { environment } from '../../../environments/environment';

interface Stock { symbol: string; name: string; }
interface StockQuote { symbol: string; price: number | null; currency: 'EUR'; changePercent: number | null; updatedAt: number | null; error?: string; }
interface Purchase { id: number; symbol: string; name: string; shares: number; totalAmount: number; currency: 'EUR' | 'USD'; exchangeRateToEur: number; totalAmountEur: number; purchasedAt: string; }
interface PurchaseInput { symbol: string; name: string; shares: number; totalAmount: number; currency: 'EUR' | 'USD'; }
interface Holding { symbol: string; name: string; shares: number; totalCostEur: number; purchases: Purchase[]; }
interface BuyForm { shares: number | null; totalAmount: number | null; currency: 'EUR' | 'USD'; }

@Component({
  selector: 'app-investments',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './investments.component.html',
  styleUrl: './investments.component.css'
})
export class InvestmentsComponent implements OnInit, OnDestroy {
  private readonly watchlistKey = 'stelios-stock-watchlist-v1';
  private readonly legacyKey = 'stelios-stock-portfolio-v1';
  private readonly apiUrl = `${environment.apiUrl}/stocks`;

  holdings: Holding[] = [];
  purchases: Purchase[] = [];
  watchlist: Stock[] = [];
  universe: Stock[] = [];
  quotes: Record<string, StockQuote> = {};
  searchTerm = '';
  customSymbol = '';
  selected: Stock | null = null;
  historyStock: Holding | null = null;
  buyForm: BuyForm = { shares: null, totalAmount: null, currency: 'EUR' };
  showBuyDialog = false;
  showHistoryDialog = false;
  loading = false;
  loadingUniverse = true;
  loadingPortfolio = true;
  savingPurchase = false;
  error = '';
  lastUpdated: Date | null = null;
  private refreshHandle?: ReturnType<typeof setInterval>;

  constructor(private http: HttpClient) {}

  ngOnInit(): void {
    this.loadWatchlist();
    this.http.get<Stock[]>('/data/sp500.json').subscribe({
      next: stocks => { this.universe = stocks; this.loadingUniverse = false; },
      error: () => { this.loadingUniverse = false; this.error = 'Could not load the S&P 500 stock list.'; }
    });
    this.loadPurchases(true);
    this.refreshHandle = setInterval(() => this.refreshQuotes(), 60_000);
  }

  ngOnDestroy(): void {
    if (this.refreshHandle) clearInterval(this.refreshHandle);
  }

  private loadWatchlist(): void {
    try {
      const saved = localStorage.getItem(this.watchlistKey);
      this.watchlist = saved ? JSON.parse(saved) as Stock[] : [];
    } catch {
      this.watchlist = [];
      this.error = 'Saved stock list could not be read from this browser.';
    }
  }

  private saveWatchlist(): void {
    localStorage.setItem(this.watchlistKey, JSON.stringify(this.watchlist));
  }

  private loadPurchases(allowLegacyMigration = false): void {
    this.loadingPortfolio = true;
    this.http.get<Purchase[]>(`${this.apiUrl}/purchases`).subscribe({
      next: records => {
        this.purchases = records;
        if (allowLegacyMigration && records.length === 0) {
          this.migrateLegacyPortfolio();
          return;
        }
        this.rebuildHoldings();
        this.loadingPortfolio = false;
        this.refreshQuotes();
      },
      error: () => {
        this.loadingPortfolio = false;
        this.error = 'Could not load purchase history from PostgreSQL. Check that the backend is running.';
      }
    });
  }

  private migrateLegacyPortfolio(): void {
    const alreadyMigrated = localStorage.getItem('stelios-stock-legacy-migrated') === 'true';
    if (alreadyMigrated) {
      this.rebuildHoldings();
      this.loadingPortfolio = false;
      this.refreshQuotes();
      return;
    }
    let legacy: Array<{ symbol: string; name: string; shares: number; totalCost: number }> = [];
    try {
      const raw = localStorage.getItem(this.legacyKey);
      if (raw) legacy = JSON.parse(raw);
    } catch { /* Keep the current database as the source of truth if legacy data is unreadable. */ }

    const stocks = legacy.filter(item => item.symbol && item.shares > 0 && item.totalCost > 0);
    const legacyWatchlist = legacy.map(item => ({ symbol: item.symbol, name: item.name || item.symbol }));
    if (this.watchlist.length === 0 && legacyWatchlist.length) {
      this.watchlist = legacyWatchlist;
      this.saveWatchlist();
    }
    if (!stocks.length) {
      localStorage.setItem('stelios-stock-legacy-migrated', 'true');
      this.rebuildHoldings();
      this.loadingPortfolio = false;
      this.refreshQuotes();
      return;
    }

    const payload: PurchaseInput[] = stocks.map(item => ({
      symbol: item.symbol, name: item.name || item.symbol, shares: item.shares,
      totalAmount: item.totalCost, currency: 'USD'
    }));
    this.http.post<Purchase[]>(`${this.apiUrl}/purchases/import`, payload).subscribe({
      next: records => {
        this.purchases = records;
        localStorage.setItem('stelios-stock-legacy-migrated', 'true');
        localStorage.removeItem(this.legacyKey);
        this.rebuildHoldings();
        this.loadingPortfolio = false;
        this.refreshQuotes();
      },
      error: () => {
        this.error = 'Existing browser holdings could not be imported. They remain in this browser; please retry after checking the backend.';
        this.loadingPortfolio = false;
        this.rebuildHoldings();
      }
    });
  }

  private rebuildHoldings(): void {
    const map = new Map<string, Holding>();
    for (const stock of this.watchlist) {
      map.set(stock.symbol, { symbol: stock.symbol, name: stock.name, shares: 0, totalCostEur: 0, purchases: [] });
    }
    for (const purchase of this.purchases) {
      const holding = map.get(purchase.symbol) ?? {
        symbol: purchase.symbol, name: purchase.name, shares: 0, totalCostEur: 0, purchases: []
      };
      holding.name = purchase.name || holding.name;
      holding.shares += Number(purchase.shares);
      holding.totalCostEur += Number(purchase.totalAmountEur);
      holding.purchases.push(purchase);
      map.set(purchase.symbol, holding);
    }
    for (const holding of map.values()) {
      holding.purchases.sort((a, b) => new Date(b.purchasedAt).getTime() - new Date(a.purchasedAt).getTime());
    }
    this.holdings = [...map.values()].sort((a, b) => a.symbol.localeCompare(b.symbol));
  }

  get filteredStocks(): Stock[] {
    const term = this.searchTerm.trim().toLowerCase();
    if (!term) return [];
    const held = new Set(this.holdings.map(h => h.symbol));
    return this.universe
      .filter(s => !held.has(s.symbol) && (s.symbol.toLowerCase().includes(term) || s.name.toLowerCase().includes(term)))
      .slice(0, 10);
  }

  get totalValue(): number {
    return this.holdings.reduce((sum, h) => sum + this.marketValue(h), 0);
  }
  get totalCost(): number { return this.holdings.reduce((sum, h) => sum + h.totalCostEur, 0); }
  get totalProfit(): number { return this.totalValue - this.totalCost; }
  get totalProfitPercent(): number { return this.totalCost ? this.totalProfit / this.totalCost * 100 : 0; }

  quote(symbol: string): StockQuote | undefined { return this.quotes[symbol]; }
  marketValue(h: Holding): number { return h.shares * (this.quote(h.symbol)?.price ?? 0); }
  profit(h: Holding): number { return this.marketValue(h) - h.totalCostEur; }
  profitPercent(h: Holding): number { return h.totalCostEur ? this.profit(h) / h.totalCostEur * 100 : 0; }
  averageCost(h: Holding): number { return h.shares ? h.totalCostEur / h.shares : 0; }
  getHistory(h: Holding): Purchase[] { return h.purchases; }

  addStock(stock: Stock): void {
    if (this.holdings.some(h => h.symbol === stock.symbol)) return;
    this.watchlist = [...this.watchlist, stock];
    this.saveWatchlist();
    this.rebuildHoldings();
    this.searchTerm = '';
    this.refreshQuotes();
  }

  addCustomStock(): void {
    const symbol = this.customSymbol.trim().toUpperCase().replace(/\s+/g, '');
    if (!/^[A-Z0-9.^=-]{1,15}$/.test(symbol)) {
      this.error = 'Enter a valid ticker symbol.';
      return;
    }
    this.addStock({ symbol, name: symbol });
    this.customSymbol = '';
    this.error = '';
  }

  openBuy(h: Holding): void {
    this.selected = { symbol: h.symbol, name: h.name };
    this.buyForm = { shares: null, totalAmount: null, currency: 'EUR' };
    this.showBuyDialog = true;
    this.error = '';
  }

  closeBuy(): void { this.showBuyDialog = false; this.selected = null; }

  saveBuy(): void {
    if (!this.selected || !this.buyForm.shares || !this.buyForm.totalAmount ||
        this.buyForm.shares <= 0 || this.buyForm.totalAmount <= 0) {
      this.error = 'Enter a share quantity and total amount, both greater than zero.';
      return;
    }
    const payload: PurchaseInput = {
      symbol: this.selected.symbol, name: this.selected.name,
      shares: this.buyForm.shares, totalAmount: this.buyForm.totalAmount,
      currency: this.buyForm.currency
    };
    this.savingPurchase = true;
    this.http.post<Purchase>(`${this.apiUrl}/purchases`, payload).subscribe({
      next: purchase => {
        this.purchases = [purchase, ...this.purchases];
        this.rebuildHoldings();
        this.savingPurchase = false;
        this.closeBuy();
        this.refreshQuotes();
      },
      error: () => {
        this.savingPurchase = false;
        this.error = 'Purchase could not be saved. Check the backend and exchange-rate service, then try again.';
      }
    });
  }

  openHistory(h: Holding): void {
    this.historyStock = h;
    this.showHistoryDialog = true;
  }

  closeHistory(): void { this.showHistoryDialog = false; this.historyStock = null; }

  deletePurchase(purchase: Purchase): void {
    if (!confirm(`Delete this ${purchase.symbol} purchase of ${purchase.shares} shares?`)) return;
    this.http.delete<void>(`${this.apiUrl}/purchases/${purchase.id}`).subscribe({
      next: () => {
        this.purchases = this.purchases.filter(p => p.id !== purchase.id);
        this.rebuildHoldings();
        if (this.historyStock) this.historyStock = this.holdings.find(h => h.symbol === purchase.symbol) ?? null;
        if (this.historyStock && this.historyStock.purchases.length === 0) this.closeHistory();
        this.refreshQuotes();
      },
      error: () => this.error = 'Could not delete this purchase.'
    });
  }

  removeStock(h: Holding): void {
    if (!confirm(`Remove ${h.symbol} from the portfolio, including all its purchase history?`)) return;
    this.http.delete<void>(`${this.apiUrl}/purchases?symbol=${encodeURIComponent(h.symbol)}`).subscribe({
      next: () => {
        this.purchases = this.purchases.filter(p => p.symbol !== h.symbol);
        this.watchlist = this.watchlist.filter(s => s.symbol !== h.symbol);
        this.saveWatchlist();
        delete this.quotes[h.symbol];
        this.rebuildHoldings();
      },
      error: () => this.error = 'Could not remove this stock from the portfolio.'
    });
  }

  refreshQuotes(): void {
    const symbols = this.holdings.filter(h => h.shares > 0).map(h => h.symbol);
    if (!symbols.length) { this.lastUpdated = new Date(); return; }
    this.loading = true;
    const params = new HttpParams().set('symbols', symbols.join(','));
    this.http.get<StockQuote[]>(`${this.apiUrl}/quotes`, { params }).subscribe({
      next: result => {
        for (const quote of result) this.quotes[quote.symbol] = quote;
        this.lastUpdated = new Date();
        this.loading = false;
      },
      error: () => {
        this.loading = false;
        this.error = 'Live EUR prices are temporarily unavailable. Saved purchases are unchanged.';
      }
    });
  }

  formatMoney(value: number): string {
    return new Intl.NumberFormat('en-IE', { style: 'currency', currency: 'EUR', maximumFractionDigits: 2 }).format(value);
  }

  formatOriginalAmount(purchase: Purchase): string {
    return new Intl.NumberFormat('en-IE', { style: 'currency', currency: purchase.currency, maximumFractionDigits: 2 })
      .format(purchase.totalAmount);
  }

  get estimatedPurchasePrice(): number | null {
    if (!this.buyForm.shares || !this.buyForm.totalAmount) return null;
    return this.buyForm.totalAmount / this.buyForm.shares;
  }
}
