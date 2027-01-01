import { CommonModule } from '@angular/common';
import { ChangeDetectorRef, Component, OnDestroy, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { environment } from '../../../environments/environment';

interface Winner {
  ticker: string;
  name: string;
  returnPercent: string;
  status: 'confirmed' | 'pending' | 'provisional';
  source?: string;
}

interface MonthRow {
  label: string;
  winner: Winner;
  message: string;
}

interface ScreenerSnapshot {
  months: MonthRow[];
  annual: MonthRow[];
  calculating: boolean;
  methodology: string;
}

@Component({
  selector: 'app-screener',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './screener.component.html',
  styleUrl: './screener.component.css'
})
export class ScreenerComponent implements OnInit, OnDestroy {
  loading = true;
  loadError = '';
  refreshedAt: Date | null = null;
  months: MonthRow[] = [];
  annual: { year: string; winner: Winner }[] = [];
  calculating = false;
  methodology = '';
  private readonly apiUrl = `${environment.apiUrl}/screener/winners`;
  private pollTimer?: ReturnType<typeof setTimeout>;

  constructor(private http: HttpClient, private cdr: ChangeDetectorRef) {}

  ngOnInit(): void { this.loadSheet(); }

  loadSheet(): void {
    this.loading = true;
    this.loadError = '';
    this.http.get<ScreenerSnapshot>(this.apiUrl).subscribe({
      next: sheet => {
        this.months = sheet.months;
        this.annual = sheet.annual.map(row => ({ year: row.label, winner: row.winner }));
        this.calculating = sheet.calculating;
        this.methodology = sheet.methodology;
        this.refreshedAt = new Date();
        this.loading = false;
        this.cdr.markForCheck();
        if (this.calculating) {
          clearTimeout(this.pollTimer);
          this.pollTimer = setTimeout(() => this.loadSheet(), 12000);
        }
      },
      error: () => {
        this.loading = false;
        this.loadError = 'Could not load or calculate the screener data. Check that the backend is available, then try again.';
        this.cdr.markForCheck();
      }
    });
  }

  ngOnDestroy(): void { clearTimeout(this.pollTimer); }

  statusLabel(status: Winner['status']): string {
    return status === 'confirmed' ? 'Calculated' : status === 'provisional' ? 'Partial data' : 'Pending';
  }

  statusDescription(status: Winner['status']): string {
    if (status === 'confirmed') return 'The price history was available for all stocks included in this period’s calculation.';
    if (status === 'provisional') return 'Some stocks in the combined list had no usable price history. This winner was calculated from the stocks with data, so another stock could have performed better.';
    return 'This period has not been calculated yet. It may still be open, or the backend/data source may not have completed the calculation.';
  }
}
