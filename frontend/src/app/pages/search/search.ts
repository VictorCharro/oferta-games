import { Component, OnInit, ChangeDetectorRef, inject } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { GameService, GameSummary } from '../../services/game';
import { SeoService } from '../../services/seo';
import { Traducao } from '../../i18n/traducao';

@Component({
  selector: 'app-search',
  standalone: false,
  templateUrl: './search.html',
  styleUrl: './search.scss',
})
export class Search implements OnInit {
  private readonly i18n = inject(Traducao);
  query = '';
  results: GameSummary[] = [];
  loading = false;
  searched = false;
  error = false;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private gameService: GameService,
    private cdr: ChangeDetectorRef,
    private seo: SeoService
  ) {}

  ngOnInit() {
    this.route.queryParamMap.subscribe(params => {
      const q = params.get('q') || '';
      if (q && q !== this.query) {
        this.query = q;
        this.doSearch();
      }
    });
  }

  doSearch() {
    if (!this.query.trim()) return;
    this.seo.set({
      title: this.i18n.t('Busca: {busca}', { busca: this.query }),
      description: this.i18n.t('Resultados da busca por "{busca}" no catálogo de jogos.', { busca: this.query }),
      // Pagina de resultado de busca fora do indice: uma URL por termo digitado vira conteudo
      // raso duplicado aos olhos do Google. O catalogo e as paginas de jogo e que devem ranquear.
      noindex: true,
    });
    this.loading = true;
    this.searched = false;
    this.error = false;
    this.gameService.searchGames(this.query).subscribe({
      next: (data) => { this.results = data; this.loading = false; this.searched = true; this.cdr.detectChanges(); },
      error: () => { this.loading = false; this.searched = true; this.error = true; this.cdr.detectChanges(); }
    });
  }

  onSubmit() {
    this.router.navigate(['/busca'], { queryParams: { q: this.query } });
    this.doSearch();
  }
}
