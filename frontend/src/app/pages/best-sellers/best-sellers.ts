import { Component, OnInit, ChangeDetectorRef, inject } from '@angular/core';
import { GameService, GameSummary } from '../../services/game';
import { SeoService } from '../../services/seo';
import { Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

@Component({
  selector: 'app-best-sellers',
  standalone: false,
  templateUrl: './best-sellers.html',
  styleUrl: './best-sellers.scss',
})
export class BestSellers implements OnInit {
  private readonly i18n = inject(Traducao);
  private readonly moeda = inject(Moeda);
  games: GameSummary[] = [];
  loading = true;
  error = false;

  constructor(private gameService: GameService, private cdr: ChangeDetectorRef, private seo: SeoService) {}

  ngOnInit() {
    this.seo.set({
      title: this.i18n.t('Mais vendidos'),
      description: this.i18n.t('Os jogos mais populares do momento, com os melhores preços encontrados nas principais lojas.'),
      path: '/mais-vendidos',
    });
    this.load();
  }

  formatPrice(price: number | string | null): string {
    const n = Number(price);
    if (price == null || isNaN(n)) return '—';
    return this.moeda.formatar(n);
  }

  load() {
    this.loading = true;
    this.error = false;
    this.gameService.getGames(0, 40).subscribe({
      next: (data) => { this.games = data; this.loading = false; this.cdr.detectChanges(); },
      error: () => { this.loading = false; this.error = true; this.cdr.detectChanges(); }
    });
  }
}
