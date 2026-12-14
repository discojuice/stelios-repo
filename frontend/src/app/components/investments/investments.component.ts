import { CommonModule } from '@angular/common';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Component, OnDestroy, OnInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { environment } from '../../../environments/environment';

interface Stock { symbol: string; name: string; }
interface StockQuote { symbol: string; price: number | null; currency: string; changePercent: number | null; updatedAt: number | null; error?: string; }
interface Holding { symbol: string; name: string; shares: number; totalCost: number; }
interface BuyForm { shares: number | null; totalSpent: number | null; }

@Component({
  selector: 'app-investments',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './investments.component.html',
  styleUrl: './investments.component.css'
})
export class InvestmentsComponent implements OnInit, OnDestroy {
  private readonly storageKey = 'stelios-stock-portfolio-v1';
  private readonly apiUrl = `${environment.apiUrl}/stocks`;
  holdings: Holding[] = [];
  universe: Stock[] = [];
  quotes: Record<string, StockQuote> = {};
  searchTerm = '';
  customSymbol = '';
  selected: Stock | null = null;
  buyForm: BuyForm = { shares: null, totalSpent: null };
  showBuyDialog = false;
  loading = false;
  loadingUniverse = true;
  error = '';
  lastUpdated: Date | null = null;
  private refreshHandle?: ReturnType<typeof setInterval>;

  constructor(private http: HttpClient) {}

  ngOnInit(): void {
    this.loadHoldings();
    this.http.get<Stock[]>('/data/sp500.json').subscribe({
      next: stocks => { this.universe = stocks; this.loadingUniverse = false; },
      error: () => { this.loadingUniverse = false; this.error = 'Could not load the S&P 500 stock list.'; }
    });
    this.refreshQuotes();
    this.refreshHandle = setInterval(() => this.refreshQuotes(), 60_000);
  }

  ngOnDestroy(): void {
    if (this.refreshHandle) clearInterval(this.refreshHandle);
  }

  private loadHoldings(): void {
    try {
      const saved = localStorage.getItem(this.storageKey);
      this.holdings = saved ? JSON.parse(saved) as Holding[] : [];
    } catch {
      this.holdings = [];
      this.error = 'Saved portfolio data could not be read from this browser.';
    }
  }

  private saveHoldings(): void {
    localStorage.setItem(this.storageKey, JSON.stringify(this.holdings));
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
    return this.holdings.reduce((sum, h) => sum + h.shares * (this.quotes[h.symbol]?.price ?? 0), 0);
  }

  get totalCost(): number {
    return this.holdings.reduce((sum, h) => sum + h.totalCost, 0);
  }

  get totalProfit(): number { return this.totalValue - this.totalCost; }
  get totalProfitPercent(): number { return this.totalCost ? this.totalProfit / this.totalCost * 100 : 0; }

  quote(symbol: string): StockQuote | undefined { return this.quotes[symbol]; }
  marketValue(h: Holding): number { return h.shares * (this.quote(h.symbol)?.price ?? 0); }
  profit(h: Holding): number { return this.marketValue(h) - h.totalCost; }
  profitPercent(h: Holding): number { return h.totalCost ? this.profit(h) / h.totalCost * 100 : 0; }
  averageCost(h: Holding): number { return h.shares ? h.totalCost / h.shares : 0; }

  addStock(stock: Stock): void {
    if (this.holdings.some(h => h.symbol === stock.symbol)) return;
    this.holdings = [...this.holdings, { ...stock, shares: 0, totalCost: 0 }];
    this.saveHoldings();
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
    this.selected = h;
    this.buyForm = { shares: null, totalSpent: null };
    this.showBuyDialog = true;
    this.error = '';
  }

  closeBuy(): void { this.showBuyDialog = false; this.selected = null; }

  saveBuy(): void {
    if (!this.selected || !this.buyForm.shares || !this.buyForm.totalSpent ||
        this.buyForm.shares <= 0 || this.buyForm.totalSpent <= 0) {
      this.error = 'Enter a share quantity and the total amount spent, both greater than zero.';
      return;
    }
    const holding = this.holdings.find(h => h.symbol === this.selected?.symbol);
    if (!holding) return;
    holding.shares += this.buyForm.shares;
    holding.totalCost += this.buyForm.totalSpent;
    this.saveHoldings();
    this.closeBuy();
    this.refreshQuotes();
  }

  removeStock(h: Holding): void {
    if (!confirm(`Remove ${h.symbol} and its recorded purchases from this portfolio?`)) return;
    this.holdings = this.holdings.filter(item => item.symbol !== h.symbol);
    delete this.quotes[h.symbol];
    this.saveHoldings();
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
        this.error = '';
      },
      error: () => {
        this.loading = false;
        this.error = 'Live quotes are temporarily unavailable. Your saved holdings are unchanged.';
      }
    });
  }

  formatMoney(value: number, currency = 'USD'): string {
    return new Intl.NumberFormat('en-US', { style: 'currency', currency, maximumFractionDigits: 2 }).format(value);
  }
}
