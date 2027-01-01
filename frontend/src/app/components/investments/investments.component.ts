import { CommonModule } from '@angular/common';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { ChangeDetectorRef, Component, ElementRef, HostListener, OnInit, ViewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { timeout } from 'rxjs';
import { environment } from '../../../environments/environment';

interface Stock { symbol: string; name: string; }
interface StockQuote { symbol: string; price: number | null; currency: 'EUR'; changePercent: number | null; updatedAt: number | null; preMarketStart?: number | null; marketOpen?: number | null; marketClose?: number | null; postMarketEnd?: number | null; error?: string; }
interface Purchase { id: number; symbol: string; name: string; shares: number; totalAmount: number; currency: 'EUR' | 'USD'; exchangeRateToEur: number; totalAmountEur: number; purchasedAt: string; }
interface Sale { id: number; symbol: string; shares: number; totalAmount: number; currency: 'EUR' | 'USD'; exchangeRateToEur: number; totalAmountEur: number; costBasisEur: number; realizedProfitEur: number; soldAt: string; }
interface PurchaseInput { symbol: string; name: string; shares: number; totalAmount: number; currency: 'EUR' | 'USD'; }
interface SaleInput { symbol: string; shares: number; totalAmount: number; currency: 'EUR' | 'USD'; }
interface Holding { symbol: string; name: string; shares: number; totalCostEur: number; purchases: Purchase[]; sales?: Sale[]; }
interface BuyForm { shares: number | null; totalAmount: number | null; currency: 'EUR' | 'USD'; }

@Component({
  selector: 'app-investments',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './investments.component.html',
  styleUrl: './investments.component.css'
})
export class InvestmentsComponent implements OnInit {
  private readonly watchlistKey = 'stelios-stock-watchlist-v1';
  private readonly legacyKey = 'stelios-stock-portfolio-v1';
  private readonly apiUrl = `${environment.apiUrl}/stocks`;

  @ViewChild('stockSearchBox') private stockSearchBox?: ElementRef<HTMLElement>;

  holdings: Holding[] = [];
  purchases: Purchase[] = [];
  sales: Sale[] = [];
  watchlist: Stock[] = [];
  universe: Stock[] = [];
  quotes: Record<string, StockQuote> = {};
  searchTerm = '';
  customTicker = '';
  searchFocused = false;
  selected: Stock | null = null;
  historyStock: Holding | null = null;
  buyForm: BuyForm = { shares: null, totalAmount: null, currency: 'EUR' };
  sellForm: BuyForm = { shares: null, totalAmount: null, currency: 'EUR' };
  showBuyDialog = false;
  showSellDialog = false;
  showHistoryDialog = false;
  loading = false;
  loadingUniverse = true;
  loadingPortfolio = true;
  savingPurchase = false;
  savingSale = false;
  error = '';
  lastUpdated: Date | null = null;
  currentTime = Date.now();

  constructor(private http: HttpClient, private cdr: ChangeDetectorRef) {}

  ngOnInit(): void {
    this.loadWatchlist();
    // Render browser-saved watchlist entries immediately while purchase history loads.
    this.rebuildHoldings();
    this.refreshQuotes();
    this.http.get<Stock[]>('/data/sp500.json').subscribe({
      next: stocks => { this.universe = stocks; this.loadingUniverse = false; this.cdr.markForCheck(); },
      error: () => { this.loadingUniverse = false; this.error = 'Could not load the S&P 500 stock list.'; this.cdr.markForCheck(); }
    });
    this.loadPurchases(true);
    this.loadSales();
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
    this.http.get<Purchase[]>(`${this.apiUrl}/purchases`).pipe(timeout({ first: 15000 })).subscribe({
      next: records => {
        this.purchases = records;
        this.cdr.markForCheck();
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
        this.error = 'Could not load purchase history from the backend. Check the Render service and its logs.';
        this.cdr.markForCheck();
        // Still show locally saved watchlist items if the purchase endpoint is unavailable.
        this.rebuildHoldings();
        this.refreshQuotes();
      }
    });
  }

  private loadSales(): void {
    this.http.get<Sale[]>(`${this.apiUrl}/sales`).pipe(timeout({ first: 15000 })).subscribe({
      next: records => {
        this.sales = records;
        this.rebuildHoldings();
        this.cdr.markForCheck();
      },
      error: () => {
        this.error = 'Could not load sale history from the backend. Check the Render service and its logs.';
        this.cdr.markForCheck();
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
    this.http.post<Purchase[]>(`${this.apiUrl}/purchases/import`, payload).pipe(timeout({ first: 20000 })).subscribe({
      next: records => {
        this.purchases = records;
        this.cdr.markForCheck();
        localStorage.setItem('stelios-stock-legacy-migrated', 'true');
        localStorage.removeItem(this.legacyKey);
        this.rebuildHoldings();
        this.loadingPortfolio = false;
        this.refreshQuotes();
      },
      error: () => {
        this.error = 'Existing browser holdings could not be imported. They remain in this browser; please retry after checking the backend.';
        this.cdr.markForCheck();
        this.loadingPortfolio = false;
        this.rebuildHoldings();
      }
    });
  }

  private rebuildHoldings(): void {
    const map = new Map<string, Holding>();
    for (const stock of this.watchlist) {
      map.set(stock.symbol, { symbol: stock.symbol, name: stock.name, shares: 0, totalCostEur: 0, purchases: [], sales: [] });
    }
    for (const purchase of this.purchases) {
      const holding = map.get(purchase.symbol) ?? {
        symbol: purchase.symbol, name: purchase.name, shares: 0, totalCostEur: 0, purchases: [], sales: []
      };
      holding.name = purchase.name || holding.name || purchase.symbol;
      holding.shares += Number(purchase.shares);
      holding.totalCostEur += Number(purchase.totalAmountEur);
      holding.purchases.push(purchase);
      map.set(purchase.symbol, holding);
    }
    for (const sale of this.sales) {
      const holding = map.get(sale.symbol) ?? {
        symbol: sale.symbol, name: sale.symbol, shares: 0, totalCostEur: 0, purchases: [], sales: []
      };
      holding.shares -= Number(sale.shares);
      holding.totalCostEur -= Number(sale.costBasisEur);
      holding.sales ??= [];
      holding.sales.push(sale);
      map.set(sale.symbol, holding);
    }
    for (const holding of map.values()) {
      holding.purchases.sort((a, b) => new Date(b.purchasedAt).getTime() - new Date(a.purchasedAt).getTime());
      holding.sales?.sort((a, b) => new Date(b.soldAt).getTime() - new Date(a.soldAt).getTime());
      if (Math.abs(holding.shares) < 0.0000005) holding.shares = 0;
      if (Math.abs(holding.totalCostEur) < 0.005) holding.totalCostEur = 0;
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

  @HostListener('document:click', ['$event'])
  closeSearchOnOutsideClick(event: MouseEvent): void {
    const searchBox = this.stockSearchBox?.nativeElement;
    if (searchBox && !searchBox.contains(event.target as Node)) {
      this.searchFocused = false;
    }
  }

  get totalValue(): number {
    return this.holdings.reduce((sum, h) => sum + this.marketValue(h), 0);
  }
  get sortedHoldings(): Holding[] {
    return [...this.holdings].sort((a, b) => this.marketValue(b) - this.marketValue(a) || a.symbol.localeCompare(b.symbol));
  }
  get totalCost(): number { return this.holdings.reduce((sum, h) => sum + h.totalCostEur, 0); }
  get totalProfit(): number { return this.totalValue - this.totalCost; }
  get totalProfitPercent(): number { return this.totalCost ? this.totalProfit / this.totalCost * 100 : 0; }
  get realizedProfit(): number { return this.sales.reduce((sum, sale) => sum + Number(sale.realizedProfitEur), 0); }
  get latestPurchase(): Purchase | undefined {
    return [...this.purchases].sort((a, b) => new Date(b.purchasedAt).getTime() - new Date(a.purchasedAt).getTime())[0];
  }
  get selectedHolding(): Holding | undefined {
    return this.selected ? this.holdings.find(h => h.symbol === this.selected?.symbol) : undefined;
  }
  get saleSharesExceedHolding(): boolean {
    return this.sellForm.shares != null && this.sellForm.shares > (this.selectedHolding?.shares ?? 0);
  }

  quote(symbol: string): StockQuote | undefined { return this.quotes[symbol]; }
  marketSession(symbol: string): 'pre' | 'open' | 'post' | 'closed' | 'unknown' {
    const quote = this.quote(symbol);
    if (!quote || quote.preMarketStart == null || quote.marketOpen == null ||
        quote.marketClose == null || quote.postMarketEnd == null) return 'unknown';
    const now = Math.floor(this.currentTime / 1000);
    if (now >= quote.marketOpen && now < quote.marketClose) return 'open';
    if (now >= quote.preMarketStart && now < quote.marketOpen) return 'pre';
    if (now >= quote.marketClose && now < quote.postMarketEnd) return 'post';
    return 'closed';
  }
  marketSessionLabel(symbol: string): string {
    const session = this.marketSession(symbol);
    return ({ pre: 'Premarket', open: 'Market open', post: 'Postmarket', closed: 'Market closed', unknown: 'Market status unavailable' })[session];
  }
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
    this.searchFocused = false;
    this.refreshQuotes([stock.symbol]);
  }

  addCustomTicker(): void {
    const symbol = this.customTicker.trim().toUpperCase();
    if (!/^[A-Z0-9][A-Z0-9.-]{0,14}$/.test(symbol)) {
      this.error = 'Enter a valid ticker symbol, such as NVDA or BRK.B.';
      return;
    }
    if (this.holdings.some(h => h.symbol === symbol)) {
      this.error = `${symbol} is already in your tracker.`;
      return;
    }
    this.error = '';
    this.customTicker = '';
    this.addStock({ symbol, name: symbol });
  }

  openBuy(h: Holding): void {
    this.selected = { symbol: h.symbol, name: h.name };
    this.buyForm = { shares: null, totalAmount: null, currency: 'EUR' };
    this.showBuyDialog = true;
    this.error = '';
  }

  closeBuy(): void { this.showBuyDialog = false; this.selected = null; }

  openSell(h: Holding): void {
    this.selected = { symbol: h.symbol, name: h.name };
    this.sellForm = { shares: null, totalAmount: null, currency: 'EUR' };
    this.showSellDialog = true;
    this.error = '';
  }

  closeSell(): void { this.showSellDialog = false; this.selected = null; }

  private purchaseErrorMessage(error: unknown): string {
    if (error instanceof HttpErrorResponse) {
      if (error.status === 0) return 'The backend could not be reached. Check the Render deployment and network connection.';
      if (error.status === 400) return error.error?.message || 'The purchase details were rejected. Check the shares, amount and currency.';
      if (error.status === 403) return 'The backend rejected the request (403). Check its CORS/security configuration.';
      if (error.status === 404) return 'The purchase endpoint was not found. Make sure Render deployed the latest dev backend.';
      if (error.status >= 500) return error.error?.message || `The backend returned error ${error.status}. Check the Render logs.`;
      return `Purchase request failed with HTTP ${error.status}.`;
    }
    return 'The purchase request timed out. Check the purchase history before retrying to avoid a duplicate.';
  }

  saveBuy(): void {
    if (!this.selected || !this.buyForm.shares || !this.buyForm.totalAmount ||
        this.buyForm.shares <= 0 || this.buyForm.totalAmount <= 0) {
      this.error = 'Enter a share quantity and total amount, both greater than zero.';
      return;
    }
    const symbol = this.selected.symbol;
    const payload: PurchaseInput = {
      symbol, name: this.selected.name,
      shares: this.buyForm.shares, totalAmount: this.buyForm.totalAmount,
      currency: this.buyForm.currency
    };
    this.savingPurchase = true;
    this.error = '';
    this.http.post<Purchase>(`${this.apiUrl}/purchases`, payload)
      .pipe(timeout({ first: 20000 }))
      .subscribe({
        next: purchase => {
          this.purchases = [purchase, ...this.purchases];
          this.rebuildHoldings();
          this.savingPurchase = false;
          this.closeBuy();
          this.refreshQuotes([symbol]);
          this.cdr.markForCheck();
        },
        error: err => {
          this.savingPurchase = false;
          this.error = this.purchaseErrorMessage(err);
          this.cdr.markForCheck();
        }
      });
  }

  saveSale(): void {
    const holding = this.selected && this.holdings.find(h => h.symbol === this.selected?.symbol);
    if (!this.selected || !holding || !this.sellForm.shares || !this.sellForm.totalAmount ||
        this.sellForm.shares <= 0 || this.sellForm.totalAmount <= 0) {
      this.error = 'Enter shares to sell and total proceeds, both greater than zero.';
      return;
    }
    if (this.sellForm.shares > holding.shares) {
      this.error = `You only hold ${holding.shares} shares of ${holding.symbol}.`;
      return;
    }
    const symbol = this.selected.symbol;
    const payload: SaleInput = {
      symbol, shares: this.sellForm.shares,
      totalAmount: this.sellForm.totalAmount, currency: this.sellForm.currency
    };
    this.savingSale = true;
    this.error = '';
    this.http.post<Sale>(`${this.apiUrl}/sales`, payload)
      .pipe(timeout({ first: 20000 }))
      .subscribe({
        next: sale => {
          this.sales = [sale, ...this.sales];
          this.rebuildHoldings();
          this.savingSale = false;
          this.closeSell();
          this.cdr.markForCheck();
        },
        error: err => {
          this.savingSale = false;
          this.error = this.purchaseErrorMessage(err);
          this.cdr.markForCheck();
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
    this.http.delete<void>(`${this.apiUrl}/purchases/${purchase.id}`).pipe(timeout({ first: 15000 })).subscribe({
      next: () => {
        this.purchases = this.purchases.filter(p => p.id !== purchase.id);
        this.rebuildHoldings();
        if (this.historyStock) this.historyStock = this.holdings.find(h => h.symbol === purchase.symbol) ?? null;
        if (this.historyStock && this.historyStock.purchases.length === 0) this.closeHistory();
        this.cdr.markForCheck();
      },
      error: () => { this.error = 'Could not delete this purchase. The server did not confirm the deletion.'; this.cdr.markForCheck(); }
    });
  }

  removeStock(h: Holding): void {
    if (!confirm(`Remove ${h.symbol} from the watchlist${h.shares > 0 ? ' and delete all its purchase history' : ''}?`)) return;

    const removeLocally = () => {
      this.watchlist = this.watchlist.filter(s => s.symbol !== h.symbol);
      this.saveWatchlist();
      delete this.quotes[h.symbol];
      this.rebuildHoldings();
    };

    // Watchlist-only entries have no database records; remove them locally.
    if (h.shares <= 0) {
      removeLocally();
      return;
    }

    this.http.delete<void>(`${this.apiUrl}/purchases?symbol=${encodeURIComponent(h.symbol)}`)
      .pipe(timeout({ first: 15000 }))
      .subscribe({
        next: () => {
          this.purchases = this.purchases.filter(p => p.symbol !== h.symbol);
          removeLocally();
          this.cdr.markForCheck();
        },
        error: () => { this.error = `Could not remove ${h.symbol}. The server did not confirm deleting its purchase history; nothing was removed locally.`; this.cdr.markForCheck(); }
      });
  }

  refreshQuotes(symbols?: string[]): void {
    const requested = symbols?.length ? symbols : this.holdings.map(h => h.symbol);
    const uniqueSymbols = [...new Set(requested)];
    if (!uniqueSymbols.length) { this.lastUpdated = new Date(); return; }
    this.loading = true;
    const params = new HttpParams().set('symbols', uniqueSymbols.join(','));
    this.http.get<StockQuote[]>(`${this.apiUrl}/quotes`, { params })
      .pipe(timeout({ first: 20000 }))
      .subscribe({
        next: result => {
          for (const symbol of uniqueSymbols) {
            const quote = result.find(q => q.symbol === symbol);
            if (quote) this.quotes[symbol] = quote;
            else this.quotes[symbol] = {
              symbol, price: null, currency: 'EUR', changePercent: null,
              updatedAt: null, error: 'The quote provider returned no result for this ticker.'
            };
          }
          this.lastUpdated = new Date();
          this.loading = false;
          this.cdr.markForCheck();
        },
        error: () => {
          for (const symbol of uniqueSymbols) {
            this.quotes[symbol] = {
              symbol, price: null, currency: 'EUR', changePercent: null,
              updatedAt: null, error: 'Could not retrieve a quote. Check the backend logs.'
            };
          }
          this.loading = false;
          this.error = 'Live EUR prices could not be retrieved. Check the backend logs for the quote-provider error.';
          this.cdr.markForCheck();
        }
      });
  }

  formatMoney(value: number): string {
    return new Intl.NumberFormat('en-IE', { style: 'currency', currency: 'EUR', maximumFractionDigits: 2 }).format(value);
  }

  get estimatedPurchasePrice(): number | null {
    if (!this.buyForm.shares || !this.buyForm.totalAmount) return null;
    return this.buyForm.totalAmount / this.buyForm.shares;
  }
}
