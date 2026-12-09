import { Component, OnInit, OnDestroy, ChangeDetectorRef, HostListener, TransferState, PLATFORM_ID, inject } from '@angular/core';
import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { sortearHome } from '../../services/sorteio-home';
import { Subscription, catchError, forkJoin, of } from 'rxjs';
import { GameService, GratuitoTemporario, TopDeal, GameSummary, PontoHistoricoPreco } from '../../services/game';
import { FavoritesService, FavoriteGame } from '../../services/favorites';
import { resolveDlc } from '../../services/filters';
import { completarFileira, gratisDaSemana } from '../../services/gratuitos';
import { PlatformBrand, storeBrand, storePlatforms } from '../../services/store-brand';
import { PreferencesService, UserPreferences } from '../../services/preferences';
import { SeoService } from '../../services/seo';
import { temHistoricoParaGrafico } from '../../components/price-history-chart/price-history-chart';
import { trocarPorCapaPadrao } from '../../services/capa';
import { Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

/** Piso de desconto da secao de promocoes dos mais populares e do banner. */
const DESCONTO_MINIMO_DESTAQUE = 20;

export interface DealCardView {
  slug: string;
  title: string;
  coverUrl: string | null;
  discountPct: number;
  price: number | string | null;
  regularPrice: number | string | null;
  storeName?: string | null;
  url?: string | null;
  isDlc?: boolean | null;
}

/** Ofertas da Home com sorteio compartilhado pelo SSR e estados de falha por secao. */
@Component({
  selector: 'app-home',
  standalone: false,
  templateUrl: './home.html',
  styleUrl: './home.scss',
})
export class Home implements OnInit, OnDestroy {
  private readonly i18n = inject(Traducao);
  private readonly moeda = inject(Moeda);
  private readonly estado = inject(TransferState);
  private readonly navegador = isPlatformBrowser(inject(PLATFORM_ID));
  private readonly documento = inject(DOCUMENT);
  private linkCapaBanner: HTMLLinkElement | null = null;
  falhasSecoes: string[] = [];
  /** Capa que nao carregou vira a imagem padrao (ver services/capa). */
  readonly capaIndisponivel = trocarPorCapaPadrao;

  featuredDeals: TopDeal[] = [];
  famousGames: DealCardView[] = [];
  lancamentos: DealCardView[] = [];
  favoritesDeals: FavoriteGame[] = [];
  preferredPlatformDeals: DealCardView[] = [];
  freeWeek: DealCardView[] = [];
  topDiscountGames: DealCardView[] = [];
  topDiscountDlcs: DealCardView[] = [];
  featuredIndex = 0;
  historicoPorSlug: Record<string, PontoHistoricoPreco[]> = {};
  loading = true;
  error = false;
  preferredPlatformLabel = '';
  private favSub!: Subscription;
  private autoplayTimer?: ReturnType<typeof setInterval>;
  private readonly autoplayIntervalMs = 6000;
  /** Duracao da barra de progresso do ponto ativo; sai do mesmo numero do timer, nunca separado. */
  readonly intervaloAutoplayCss = `${this.autoplayIntervalMs}ms`;
  /** Conta os reinicios do timer (ver .ciclo-par em home.html). */
  cicloAutoplay = 0;

  constructor(
    private gameService: GameService,
    private favoritesService: FavoritesService,
    private preferencesService: PreferencesService,
    private cdr: ChangeDetectorRef,
    private seo: SeoService
  ) {}

  ngOnInit() {
    // Titulo so com o nome do site (decisao do dono, 26/09/2026): o que o site faz fica na descricao.
    // Antes era "Início", que nao dizia o que o site e, e o Google reescrevia pra "Oferta Games: Início".
    this.seo.set({
      title: 'Oferta Games',
      tituloCompleto: true,
      description: this.i18n.t('Compare preços de jogos na Steam, Epic, Nuuvem, Instant Gaming e outras lojas. Veja o menor preço, o histórico e seja avisado quando o jogo baixar.'),
      path: '/',
    });
    this.seo.dadosDoSite();
    this.carregarDestaques();

    this.carregarSecoes();

    // markForCheck, e nao detectChanges: a lista pode chegar no meio de uma renderizacao que ja esta
    // em andamento (ao abrir a Home logado, com os monitorados ja carregados, o BehaviorSubject
    // entrega a lista na hora da inscricao). O detectChanges ali era reentrante e disparava NG0100
    // ("0" -> "1" em favoritesDeals.length) no modo de desenvolvimento, pego pela aba Erros em
    // 26/09/2026. Sem zone.js, markForCheck agenda a renderizacao e o Angular refaz a tela marcada
    // antes de conferir, no mesmo ciclo.
    this.favSub = this.favoritesService.list$.subscribe(list => {
      this.favoritesDeals = list.slice(0, 15);
      this.cdr.markForCheck();
    });
  }

  carregarSecoes() {
    this.falhasSecoes = [];
    this.loadPreferredPlatformDeals();
    this.gameService.getTopDeals(200, 'discount').subscribe({
      next: (deals) => {
        const active = deals.filter(d => Number(d.discountPct) < 100 && this.matchesPreferences(d));
        this.topDiscountGames = active.filter(d => d.rank != null && !resolveDlc(d.title, d.isDlc)).slice(0, 20).map(d => this.fromTopDeal(d));
        this.cdr.detectChanges();
      },
      error: () => this.falhaSecao('ofertas'),
    });

    // "Gratis da semana": primeiro os brindes desta semana (Epic na frente) e, pra completar a
    // fileira, os sempre gratuitos populares. Se so um dos pedidos falhar, mostra o outro.
    const vazio = () => of([] as TopDeal[]);
    forkJoin({
      brindes: this.gameService.getGratuitos().pipe(catchError(vazio)),
      populares: this.gameService.getSempreGratis().pipe(catchError(vazio)),
    }).subscribe({
      next: ({ brindes, populares }) => {
        const cabe = (d: TopDeal) => !resolveDlc(d.title, d.isDlc) && this.matchesPreferences(d, true);
        this.freeWeek = completarFileira(gratisDaSemana(brindes as GratuitoTemporario[]).filter(cabe), populares.filter(cabe))
          .map(d => this.fromTopDeal(d));
        this.cdr.detectChanges();
      },
      error: () => this.falhaSecao('ofertas'),
    });

    // Busca DLCs direto (type=dlc) em vez de tentar achar dentro dos 200 mais descontados gerais:
    // DLC e uma fatia pequena do catalogo, entao raramente sobra alguma no topo do ranking geral -
    // ver ServicoAquecimentoCache/RepositorioDescontos no backend. Pede 50 (nao so 20) porque as
    // primeiras posicoes por desconto sao dominadas por entradas 100% off (gratis/preco zerado),
    // que o filtro abaixo descarta - com folga suficiente pra sobrar pelo menos 20 com desconto real.
    this.gameService.getTopDeals(50, 'discount', 'dlc').subscribe({
      next: (deals) => {
        this.topDiscountDlcs = deals
          .filter(d => Number(d.discountPct) < 100 && this.matchesPreferences(d))
          .slice(0, 20)
          .map(d => this.fromTopDeal(d));
        this.cdr.detectChanges();
      },
      error: () => this.falhaSecao('ofertas'),
    });

    // Lancamentos quase nunca estao em promocao, entao nunca apareciam nas secoes de desconto:
    // aqui entram pelo preco atual, com ou sem desconto.
    this.gameService.getLancamentos().subscribe({
      next: (jogos) => {
        this.lancamentos = jogos
          .filter(d => !resolveDlc(d.title, d.isDlc) && this.matchesPreferences(d))
          .slice(0, 20)
          .map(d => this.fromTopDeal(d));
        this.cdr.detectChanges();
      },
      error: () => this.falhaSecao('ofertas'),
    });

  }

  private falhaSecao(nome: string) {
    this.falhasSecoes = [...new Set([...this.falhasSecoes, nome])];
    this.cdr.markForCheck();
  }

  ngOnDestroy() {
    this.favSub?.unsubscribe();
    this.stopAutoplay();
    this.linkCapaBanner?.remove();
  }

  /**
   * A capa do primeiro destaque e o elemento de LCP da Home (issue #88). Sem isto o navegador so a
   * descobre depois de montar o carrossel; com o preload no HTML do SSR ele ja a baixa no inicio.
   */
  private precarregarCapaDoBanner() {
    const capa = this.featuredDeals[0]?.coverUrl;
    // So no servidor: o link vai no HTML inicial; no navegador (navegacao interna) a imagem ja carrega normal.
    if (this.navegador || !capa || this.linkCapaBanner) return;
    const link = this.documento.createElement('link');
    // setAttribute: as/rel/href como propriedade nao sao serializados pelo DOM do servidor (sem `as` o navegador ignora o preload).
    link.setAttribute('rel', 'preload');
    link.setAttribute('as', 'image');
    link.setAttribute('href', capa);
    link.setAttribute('fetchpriority', 'high');
    this.documento.head.appendChild(link);
    this.linkCapaBanner = link;
  }

  private carregarDestaques() {
    this.loading = true;
    this.error = false;
    this.gameService.getTopDeals(100, 'rank').subscribe({
      next: (deals) => {
        // Promocao de verdade nos jogos mais populares: a partir de 20%. Sem esse piso entravam
        // "descontos" de 2% e 10% em jogo famoso (EA FC 27, Elden Ring), que nao sao destaque.
        // A lista ja chega ordenada por popularidade (ranking diario); o sorteio entre os 40
        // primeiros so varia a Home a cada visita sem sair do topo.
        const paid = deals.filter(d => Number(d.discountPct) >= DESCONTO_MINIMO_DESTAQUE && Number(d.discountPct) < 100
          && !resolveDlc(d.title, d.isDlc) && this.matchesPreferences(d));
        const topo = paid.slice(0, 40);
        this.featuredDeals = sortearHome(topo, this.estado, 'banner', this.navegador).slice(0, 5);
        this.famousGames = sortearHome(topo, this.estado, 'populares', this.navegador).slice(0, 20).map(d => this.fromTopDeal(d));
        this.loading = false;
        this.precarregarCapaDoBanner();
        this.startAutoplay();
        this.carregarHistoricoSlideAtual();
        this.cdr.detectChanges();
      },
      error: () => { this.loading = false; this.error = true; this.cdr.detectChanges(); }
    });
  }

  retryDestaques() {
    this.carregarDestaques();
  }

  @HostListener('document:visibilitychange')
  onVisibilityChange() {
    if (document.hidden) {
      this.stopAutoplay();
    } else {
      this.startAutoplay();
    }
  }

  pausarAutoplay() {
    this.stopAutoplay();
  }

  // Arrastar o banner com o dedo (mobile): as setas somem em telas pequenas (ver @media no
  // home.scss) e o card de dicas passa a exigir arrastar pra navegar, no lugar delas.
  arrastandoBanner = false;
  private toqueInicioX = 0;
  bannerToqueDeltaX = 0;

  onBannerTouchStart(event: TouchEvent) {
    this.toqueInicioX = event.touches[0].clientX;
    this.bannerToqueDeltaX = 0;
    this.arrastandoBanner = false;
    this.pausarAutoplay();
  }

  onBannerTouchMove(event: TouchEvent) {
    const delta = event.touches[0].clientX - this.toqueInicioX;
    // So entra em modo "arrastando" depois de um limiar minimo — um toque quase parado (tremor
    // do dedo antes de soltar) nao pode acabar cancelando o clique de abrir o jogo.
    if (!this.arrastandoBanner && Math.abs(delta) < 8) return;
    this.arrastandoBanner = true;
    this.bannerToqueDeltaX = delta;
  }

  onBannerTouchEnd() {
    const LIMIAR_TROCA_PX = 50;
    if (this.arrastandoBanner) {
      if (this.bannerToqueDeltaX > LIMIAR_TROCA_PX) this.prevFeatured();
      else if (this.bannerToqueDeltaX < -LIMIAR_TROCA_PX) this.nextFeatured();
    }
    this.bannerToqueDeltaX = 0;
    this.retomarAutoplay();
    // O touchend dispara antes do "click" sintetico do browser no <a> do slide — mantem a flag
    // ligada mais um instante pra onBannerSlideClick conseguir cancelar a navegacao acidental.
    if (this.arrastandoBanner) {
      setTimeout(() => { this.arrastandoBanner = false; }, 100);
    }
  }

  onBannerSlideClick(event: MouseEvent) {
    if (this.arrastandoBanner) {
      event.preventDefault();
      event.stopPropagation();
    }
  }

  get bannerTrackTransform(): string {
    return `translateX(calc(-${this.featuredIndex * 100}% + ${this.bannerToqueDeltaX}px))`;
  }

  retomarAutoplay() {
    this.startAutoplay();
  }

  prevFeatured() {
    this.goToFeatured((this.featuredIndex - 1 + this.featuredDeals.length) % this.featuredDeals.length);
  }

  nextFeatured() {
    this.goToFeatured((this.featuredIndex + 1) % this.featuredDeals.length);
  }

  goToFeatured(i: number) {
    this.featuredIndex = i;
    this.startAutoplay();
    this.carregarHistoricoSlideAtual();
  }

  private startAutoplay() {
    this.stopAutoplay();
    if (!this.navegador || this.featuredDeals.length <= 1) return;
    // Menos movimento no sistema: o banner TROCA sozinho igual, mas sem deslizar (a transicao do
    // track vira instantanea em home.scss). Antes (ate 09/12/2026) nem trocava e parecia quebrado.
    this.cicloAutoplay++;
    this.autoplayTimer = setInterval(() => {
      this.featuredIndex = (this.featuredIndex + 1) % this.featuredDeals.length;
      this.carregarHistoricoSlideAtual();
      this.cdr.detectChanges();
    }, this.autoplayIntervalMs);
  }

  /** O banner esta trocando sozinho agora (false: pausado pelo mouse ou aba oculta). */
  get autoplayRodando(): boolean {
    return this.autoplayTimer != null;
  }

  temHistoricoParaChart(slug: string): boolean {
    return temHistoricoParaGrafico(this.historicoPorSlug[slug] ?? []);
  }

  /** Precos do historico de cada destaque, pro medidor (guardados: o array nao muda a cada ciclo). */
  private readonly precosPorSlug = new Map<string, { de: PontoHistoricoPreco[]; precos: number[] }>();

  precosDoHistorico(slug: string): number[] {
    const historico = this.historicoPorSlug[slug] ?? [];
    const guardado = this.precosPorSlug.get(slug);
    if (guardado?.de === historico) return guardado.precos;
    const precos = historico.map(p => Number(p.price));
    this.precosPorSlug.set(slug, { de: historico, precos });
    return precos;
  }

  readonly formatarValor = (valor: number) => this.formatPrice(valor);

  private carregarHistoricoSlideAtual() {
    const slide = this.featuredDeals[this.featuredIndex];
    if (!slide || this.historicoPorSlug[slide.slug]) return;
    this.gameService.getPriceHistory(slide.slug).pipe(catchError(() => of([]))).subscribe(historico => {
      this.historicoPorSlug[slide.slug] = historico;
      this.cdr.detectChanges();
    });
  }

  private stopAutoplay() {
    if (this.autoplayTimer) {
      clearInterval(this.autoplayTimer);
      this.autoplayTimer = undefined;
    }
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

  private matchesPreferences(deal: TopDeal, free = false): boolean {
    const preferences: UserPreferences = this.preferencesService.preferences;
    const dlcMatches = !preferences.hideDlcs || !resolveDlc(deal.title, deal.isDlc);
    const discountMatches = free || Number(deal.discountPct) >= preferences.minimumDiscount;
    const price = Number(deal.price);
    const priceMatches = preferences.maximumPrice == null || (!Number.isNaN(price) && price <= preferences.maximumPrice);
    return dlcMatches && discountMatches && priceMatches;
  }

  private loadPreferredPlatformDeals() {
    const preferences = this.preferencesService.preferences;
    if (preferences.preferredPlatform === 'all') return;

    this.preferredPlatformLabel = preferences.preferredPlatform === 'xbox' ? 'Xbox' : 'PC';
    this.gameService.getGames(0, 20, {
      sort: 'discount',
      platform: preferences.preferredPlatform,
      type: preferences.hideDlcs ? 'game' : 'all',
      minDiscount: preferences.minimumDiscount,
      maxPrice: preferences.maximumPrice,
    }).subscribe({
      next: games => {
        this.preferredPlatformDeals = games.map(game => this.fromGameSummary(game));
        this.cdr.detectChanges();
      },
      error: () => this.falhaSecao('plataforma favorita'),
    });
  }

  private fromTopDeal(d: TopDeal): DealCardView {
    return {
      slug: d.slug,
      title: d.title,
      coverUrl: d.coverUrl,
      discountPct: Number(d.discountPct),
      price: d.price,
      regularPrice: d.regularPrice,
      storeName: d.storeName,
      url: d.url,
      isDlc: d.isDlc,
    };
  }

  private fromGameSummary(g: GameSummary): DealCardView {
    const min = Number(g.minPrice);
    const reg = Number(g.regularPrice);
    const pct = reg > 0 && min >= 0 ? Math.round((1 - min / reg) * 100) : 0;
    return {
      slug: g.slug,
      title: g.title,
      coverUrl: g.coverUrl,
      discountPct: pct,
      price: g.minPrice,
      regularPrice: g.regularPrice ?? null,
      storeName: g.storeName ?? null,
      url: g.url ?? null,
      isDlc: g.isDlc,
    };
  }
}
