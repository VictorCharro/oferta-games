import { Component, OnInit, ChangeDetectorRef, inject } from '@angular/core';
import { GameService, TopDeal } from '../../services/game';
import { separarGratuitos } from '../../services/gratuitos';
import { PlatformBrand, storeBrand, storePlatforms } from '../../services/store-brand';
import { SeoService } from '../../services/seo';
import { Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

@Component({
  selector: 'app-free-games',
  standalone: false,
  templateUrl: './free-games.html',
  styleUrl: './free-games.scss',
})
export class FreeGames implements OnInit {
  private readonly i18n = inject(Traducao);
  private readonly moeda = inject(Moeda);
  /** Brindes da Epic desta semana, numa secao propria. */
  epic: TopDeal[] = [];
  games: TopDeal[] = [];
  loading = true;
  error = false;

  constructor(private gameService: GameService, private cdr: ChangeDetectorRef, private seo: SeoService) {}

  ngOnInit() {
    this.seo.set({
      title: this.i18n.t('Jogos gratuitos'),
      description: this.i18n.t('Jogos disponíveis gratuitamente agora nas principais lojas.'),
      path: '/gratuitos',
    });
    this.load();
  }

  load() {
    this.loading = true;
    this.error = false;
    this.gameService.getGratuitos().subscribe({
      next: (temporarios) => {
        const { epic, outros } = separarGratuitos(temporarios);
        this.epic = epic;
        this.games = outros;
        this.loading = false;
        this.cdr.detectChanges();
      },
      error: () => { this.loading = false; this.error = true; this.cdr.detectChanges(); }
    });
  }

  formatPrice(price: number | string | null): string {
    const n = Number(price);
    if (price == null || isNaN(n)) return '—';
    return this.moeda.formatar(n);
  }
  storeLogo(storeName?: string | null): string {
    return storeBrand(storeName).logo;
  }

  platforms(storeName?: string | null, url?: string | null): PlatformBrand[] {
    return storePlatforms(storeName, url);
  }
}
