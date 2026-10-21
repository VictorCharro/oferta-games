import { Component, OnInit, OnDestroy, ChangeDetectorRef, HostListener, ViewChild, ElementRef, afterNextRender, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { GameCard } from '../../components/game-card/game-card';
import { PriceHistoryChart } from '../../components/price-history-chart/price-history-chart';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import { of, Subscription } from 'rxjs';
import { catchError, distinctUntilChanged, filter, map, switchMap, tap } from 'rxjs/operators';
import type Hls from 'hls.js';
import { temHistoricoParaGrafico } from '../../components/price-history-chart/price-history-chart';
import {
  GameService,
  GameDetail as GameDetailModel,
  GameSummary,
  Offer,
  GameDetails,
  RespostaAvaliacoesSteam,
  RespostaConquistas,
  PontoHistoricoPreco
} from '../../services/game';
import { FavoritesService } from '../../services/favorites';
import { ProfileFavoritesService } from '../../services/profile-favorites';
import { ColecoesPerfilService } from '../../services/colecoes-perfil';
import { ColecaoPerfil } from '../../services/perfis';
import { GameReviewsService, RespostaAvaliacoes } from '../../services/game-reviews';
import { AuthService } from '../../services/auth';
import { PlatformBrand, storeBrand, storePlatforms } from '../../services/store-brand';
import { SeoService, urlNoIdioma } from '../../services/seo';
import { StatusResposta } from '../../services/status-resposta';
import { irParaLogin } from '../../services/ir-para-login';
import { AvisosService } from '../../services/avisos';
import { mensagemMeta } from '../../services/mensagem-monitoramento';
import { registrarLojaClicada } from '../../services/estatisticas';
import { MudancaOferta, compararOfertas } from './comparar-ofertas';
import { AbasDeslizantes } from '../../diretivas/abas-deslizantes';
import { EntradaAnimada } from '../../diretivas/entrada-animada';
import { descricaoSeoJogo, tituloSeoJogo } from './seo-jogo';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

@Component({
  selector: 'app-game-detail',
  imports: [TraduzirPipe, CommonModule, FormsModule, RouterModule, GameCard, PriceHistoryChart, AbasDeslizantes, EntradaAnimada],
  templateUrl: './game-detail.html',
  styleUrl: './game-detail.scss',
})
export class GameDetail implements OnInit, OnDestroy {
  private readonly i18n = inject(Traducao);
  protected readonly moeda = inject(Moeda);
  /**
   * O conteudo da aba so entra com fade DEPOIS da primeira renderizacao no navegador. Sem isto o
   * conteudo que ja veio pronto do servidor sumia e reaparecia a cada carregamento de pagina. Toda
   * troca de aba depois disso (clique na aba, "Ver todos", etc.) anima. afterNextRender nao roda no SSR.
   */
  animarTrocaDeAba = false;
  private readonly ligarAnimacaoDeAba = afterNextRender(() => { this.animarTrocaDeAba = true; });
  game: GameDetailModel | null = null;
  loading = true;
  /** A API falhou (nao foi 404): a tela diz "tente de novo" e o SSR responde 503, nao 404. */
  falhaCarregamento = false;
  private readonly statusResposta = inject(StatusResposta);
  refreshing = false;
  /**
   * O que mudou em cada loja no ultimo "Atualizar preços" (ver compararOfertas). Fica preenchido so
   * o tempo da animacao de destaque da linha; depois volta a vazio.
   */
  mudancasOfertas = new Map<string, MudancaOferta>();
  /** O menor preco da pagina baixou no ultimo "Atualizar preços": o preco do topo pisca. */
  melhorPrecoCaiu = false;
  private timerMudancas?: ReturnType<typeof setTimeout>;
  cooldownSegundos = 0;
  private cooldownInterval?: ReturnType<typeof setInterval>;
  activeTab: 'precos' | 'sobre' | 'review' | 'conquistas' = 'precos';
  detalhes: GameDetails | null = null;
  conquistas: RespostaConquistas | null = null;
  midiaAtiva = 0;
  trailerTocando = false;
  @ViewChild('trailerVideo') trailerVideoRef?: ElementRef<HTMLVideoElement>;
  private hls?: Hls;
  menuColecoesAberto = false;
  menuMetaAberto = false;
  metaPrecoInput = '';
  salvandoMeta = false;
  colecoes: ColecaoPerfil[] = [];
  carregandoColecoes = false;
  novaListaNome = '';
  criandoLista = false;
  subTabReview: 'steam' | 'ofertagames' = 'steam';
  avaliacoes: RespostaAvaliacoes | null = null;
  avaliacoesSteam: RespostaAvaliacoesSteam | null = null;
  carregandoAvaliacoesSteam = false;
  carregandoMaisAvaliacoesSteam = false;
  ordenacaoAvaliacoesSteam: 'recent' | 'all' | 'updated' = 'recent';
  minhaNota = 0;
  estrelaEmFoco = 0;
  meuComentario = '';
  enviandoAvaliacao = false;
  filtroConquistas: 'todas' | 'desbloqueadas' | 'bloqueadas' = 'todas';
  priceHistory: PontoHistoricoPreco[] = [];
  heroCoverWidth = 400;
  capaCarregada = false;
  private imagemCapaCarregada = false;
  private fichaTecnicaResolvida = false;
  // O link "Ver na Steam" (dentro da ficha tecnica) so aparece depois que avaliacoesSteam chega -
  // uma chamada separada de "detalhes" (ver linkSteam getter e carregarAvaliacoesSteam) - sem
  // esperar isso tambem, o cartao ganhava mais uma linha e crescia depois da capa ja revelada.
  private avaliacoesSteamResolvida = false;
  // Nao reseta por navegacao (as fontes carregam uma vez por sessao, nao por jogo) - evita esperar
  // de novo em toda troca de jogo.
  private fontesProntas = false;
  // Chute inicial pra 1a pintura, antes do <img> real carregar e onCoverLoad() corrigir pro
  // formato exato - a maioria das capas do catalogo e mais larga que 16:9, entao ~2.1:1 erra menos
  // (fica mais perto do formato final, reduzindo o quanto a caixa muda quando a imagem chega).
  private coverNaturalRatio = 2.1;
  private heroFactsHeight = 0;
  private factsEl?: HTMLElement;
  private medicaoAgendada = false;
  private routeSub?: Subscription;
  private favoriteSub?: Subscription;
  private profileFavoriteSub?: Subscription;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private gameService: GameService,
    private favoritesService: FavoritesService,
    private profileFavoritesService: ProfileFavoritesService,
    private colecoesService: ColecoesPerfilService,
    private reviewsService: GameReviewsService,
    private auth: AuthService,
    private cdr: ChangeDetectorRef,
    private seo: SeoService,
    private avisos: AvisosService
  ) {}

  /** Estatisticas: clique que leva pra loja (a conversao do site). */
  lojaClicada(loja: string | null | undefined) {
    registrarLojaClicada(loja);
  }

  // A capa acompanha a altura do cartao de ficha tecnica (medida em runtime, ja que o conteudo do
  // cartao varia por jogo) mantendo a proporcao real da propria imagem - so assim da pra encher a
  // caixa inteira sem cortar nada nem sobrar borda (uma proporcao fixa tipo 16:9 nao bate com o
  // formato real das capas, que sao mais largas, tipo 2.1:1).
  //
  // O JS aqui calcula SO a largura ideal (altura da ficha x proporcao). O limite pra capa nao
  // espremer o bloco de titulo/preco/botoes numa tela estreita e feito 100% em CSS, pelo proprio
  // grid (ver .hero-content/.hero-cover-wrap no .scss): a coluna da capa encolhe e a altura vem de
  // aspect-ratio. Isso e proposital - a versao anterior media a largura de .hero-content pra
  // calcular esse limite, e essa medida e circular: a altura da capa muda a altura da pagina, que
  // faz a barra de rolagem aparecer/sumir, que muda a largura disponivel, que muda a largura da
  // capa... O navegador abortava esse ciclo no meio ("ResizeObserver loop completed with
  // undelivered notifications"), deixando a capa num tamanho diferente a cada vez - era isso que
  // fazia ela mudar de tamanho ao trocar de aba. Sem medir largura, o ciclo nao existe.
  @ViewChild('factsRef') set factsRefSetter(ref: ElementRef<HTMLElement> | undefined) {
    this.factsEl = ref?.nativeElement;
    if (!this.factsEl) this.heroFactsHeight = 0;
    this.medirEAtualizarCapa();
  }

  // Nao usa ResizeObserver de proposito. A ficha tecnica vive numa coluna de largura fixa (260px),
  // entao a altura dela so muda quando o CONTEUDO dela muda - e isso acontece em pontos conhecidos:
  // quando "detalhes" chega, quando avaliacoesSteam chega (traz o link "Ver na Steam"), quando as
  // fontes web carregam e quando a janela cruza o breakpoint de 900px. Todos ja chamam
  // medirEAtualizarCapa(). Observar continuamente so criava risco: o zone.js do Angular intercepta
  // o callback do ResizeObserver e dispara change detection a cada notificacao, o que re-renderiza
  // e pode gerar novas notificacoes - o navegador aborta esse ciclo com "ResizeObserver loop
  // completed with undelivered notifications", que era o erro que inundava o console ao trocar de
  // aba na pagina do jogo.
  @HostListener('window:resize')
  onJanelaRedimensionada() {
    if (this.medicaoAgendada) return;
    this.medicaoAgendada = true;
    requestAnimationFrame(() => {
      this.medicaoAgendada = false;
      this.medirEAtualizarCapa();
    });
  }

  private medirEAtualizarCapa() {
    // No SSR o DOM e simulado (domino) e nao implementa getBoundingClientRect - sem essa guarda a
    // medicao lancava excecao nao tratada toda vez que a pagina do jogo era aberta direto (sem vir
    // de navegacao dentro do site), quebrando a renderizacao no servidor e so se corrigindo quando
    // o JS do cliente assumia - o que na pratica aparecia pro usuario como a capa "pulando" de
    // tamanho ~1-2s depois de a pagina abrir.
    if (this.factsEl?.getBoundingClientRect) this.heroFactsHeight = this.factsEl.getBoundingClientRect().height;
    this.recomputarTamanhoCapa();
  }

  private recomputarTamanhoCapa() {
    const alturaAlvo = Math.max(160, this.heroFactsHeight || 225);
    const novaLargura = Math.round(alturaAlvo * this.coverNaturalRatio);
    if (novaLargura === this.heroCoverWidth) return;
    this.heroCoverWidth = novaLargura;
    this.cdr.detectChanges();
  }

  get coverAspectRatioCss(): string {
    return String(this.coverNaturalRatio);
  }

  onCoverLoad(event: Event) {
    const img = event.target as HTMLImageElement;
    if (img.naturalWidth && img.naturalHeight) {
      this.coverNaturalRatio = img.naturalWidth / img.naturalHeight;
      this.recomputarTamanhoCapa();
    }
    this.imagemCapaCarregada = true;
    this.atualizarCapaVisivel();
  }

  // So revela a capa quando IMAGEM e ficha tecnica (que muda a altura-alvo) ja estao no tamanho
  // final - senao o fade some o salto da proporcao mas nao o salto de altura que vem depois, quando
  // "detalhes" chega e o cartao de ficha tecnica muda de tamanho (ver carregarDetalhesEConquistasEReviews).
  private atualizarCapaVisivel() {
    this.capaCarregada = this.imagemCapaCarregada && this.fichaTecnicaResolvida
      && this.avaliacoesSteamResolvida && this.fontesProntas;
  }

  // Fontes web ainda carregando trocam a altura do texto da ficha tecnica (FOUT/FOIT) depois que
  // imagem e "detalhes" ja pareciam prontos - sem esperar isso tambem, a capa podia revelar 2x
  // (uma vez cedo demais, outra quando a fonte troca e o cartao reflui). So roda uma vez por sessao.
  private aguardarFontesEEntao(cb: () => void) {
    const fonts = typeof document !== 'undefined' ? (document as any).fonts : undefined;
    if (this.fontesProntas || !fonts || fonts.status === 'loaded') {
      this.fontesProntas = true;
      cb();
      return;
    }
    fonts.ready.then(() => {
      this.fontesProntas = true;
      cb();
    });
  }

  ngOnInit() {
    this.aguardarFontesEEntao(() => {
      // Fonte web trocando muda a altura do texto da ficha tecnica - remede antes de revelar.
      this.medirEAtualizarCapa();
      this.atualizarCapaVisivel();
      this.cdr.detectChanges();
    });
    this.favoriteSub = this.favoritesService.slugs$.subscribe(() => this.cdr.detectChanges());
    this.profileFavoriteSub = this.profileFavoritesService.slugs$.subscribe(() => this.cdr.detectChanges());
    this.profileFavoritesService.load().catch(() => {});
    this.routeSub = this.route.paramMap.pipe(
      map(params => params.get('slug')),
      filter((slug): slug is string => !!slug),
      distinctUntilChanged(),
      tap(slug => {
        this.game = null;
        this.detalhes = null;
        this.conquistas = null;
        this.avaliacoes = null;
        this.avaliacoesSteam = null;
        this.carregandoAvaliacoesSteam = true;
        this.carregandoMaisAvaliacoesSteam = false;
        this.ordenacaoAvaliacoesSteam = 'recent';
        this.loading = true;
        this.falhaCarregamento = false;
        this.refreshing = false;
        this.limparMudancas();
        this.pararCooldown();
        this.activeTab = 'precos';
        this.subTabReview = 'steam';
        this.midiaAtiva = 0;
        this.pararTrailer();
        this.resetarFormularioAvaliacao();
        this.filtroConquistas = 'todas';
        this.priceHistory = [];
        this.coverNaturalRatio = 2.1;
        this.capaCarregada = false;
        this.imagemCapaCarregada = false;
        this.fichaTecnicaResolvida = false;
        this.avaliacoesSteamResolvida = false;
        this.heroFactsHeight = 0;
        this.recomputarTamanhoCapa();
        this.cdr.detectChanges();
        this.carregarDetalhesEConquistasEReviews(slug);
        this.carregarHistoricoPrecos(slug);
      }),
      // 404 da API = jogo nao existe; qualquer outra falha (API fora, timeout) nao pode ser
      // anunciada como "nao encontrado" — nem pro usuario, nem pro Google, nem pra CDN.
      switchMap(slug => this.gameService.getGame(slug).pipe(catchError((erro: HttpErrorResponse) => {
        this.falhaCarregamento = erro.status !== 404;
        return of(null);
      })))
    ).subscribe(data => {
      this.game = data;
      this.loading = false;
      if (data) {
        // Titulo com preco e desconto e descricao com loja e preco antigo: ver seo-jogo.ts.
        this.seo.set({
          title: tituloSeoJogo(data.title, data.offers, this.i18n.t, this.formatarValor),
          description: descricaoSeoJogo(data.title, data.offers, this.i18n.t, this.formatarValor),
          image: data.coverUrl,
          path: `/jogo/${data.slug}`,
        });
        this.seo.dadosEstruturados(this.jsonLdJogo(data));
      } else if (this.falhaCarregamento) {
        this.statusResposta.indisponivel();
        this.seo.set({ title: this.i18n.t('Jogo indisponível'), description: this.i18n.t('Não foi possível carregar este jogo agora.'), noindex: true });
      } else {
        this.statusResposta.naoEncontrado();
        this.seo.naoEncontrado();
      }
      this.cdr.detectChanges();
    });
  }

  ngOnDestroy() {
    this.routeSub?.unsubscribe();
    this.favoriteSub?.unsubscribe();
    this.profileFavoriteSub?.unsubscribe();
    this.hls?.destroy();
    if (this.cooldownInterval) clearInterval(this.cooldownInterval);
    clearTimeout(this.timerMudancas);
    this.seo.reset();
  }

  /**
   * Carrega as conquistas e, se o backend avisar que acabou de disparar a coleta na Steam,
   * reconsulta sozinho — senão a aba só apareceria depois de um F5 do usuário.
   *
   * A nova tentativa acontece só quando vem `coletando`. A maioria dos jogos sem conquista
   * realmente não tem nenhuma (a Steam já confirmou), e reconsultar em todos eles seria uma
   * requisição desperdiçada por visita.
   */
  private carregarConquistas(slug: string, tentativa = 0) {
    this.gameService.getGameAchievements(slug).then(conquistas => {
      this.conquistas = conquistas;
      this.cdr.detectChanges();
      // Uma nova tentativa só, com folga para a ida à Steam. Se ainda não chegou, a aba aparece na
      // próxima visita — não vale ficar consultando em laço por causa de um caso raro.
      if (conquistas.coletando && !conquistas.total && tentativa < 1) {
        setTimeout(() => this.carregarConquistas(slug, tentativa + 1), 5000);
      }
    }).catch(() => {});
  }

  private carregarDetalhesEConquistasEReviews(slug: string) {
    this.gameService.getGameDetails(slug).pipe(catchError(() => of(null))).subscribe(detalhes => {
      this.detalhes = detalhes;
      this.cdr.detectChanges();
      // O cartao de ficha tecnica so existe/muda de tamanho depois que "detalhes" chega; espera o
      // DOM assentar (setTimeout 0) antes de medir de novo e so entao liberar a capa (evita
      // mostrar a capa e, alguns instantes depois, ela pular de tamanho quando o cartao chegar).
      setTimeout(() => {
        this.medirEAtualizarCapa();
        this.fichaTecnicaResolvida = true;
        this.atualizarCapaVisivel();
        this.cdr.detectChanges();
      });
    });
    this.carregarConquistas(slug);
    this.reviewsService.listar(slug).then(avaliacoes => {
      this.avaliacoes = avaliacoes;
      this.minhaNota = avaliacoes.minha?.nota ?? 0;
      this.meuComentario = avaliacoes.minha?.comentario ?? '';
      this.cdr.detectChanges();
    }).catch(() => {});
    this.carregarAvaliacoesSteam(slug);
  }

  private carregarHistoricoPrecos(slug: string) {
    this.gameService.getPriceHistory(slug).pipe(catchError(() => of([]))).subscribe(historico => {
      this.priceHistory = historico;
      this.cdr.detectChanges();
    });
  }

  get temHistoricoSuficiente(): boolean {
    return temHistoricoParaGrafico(this.priceHistory);
  }

  get historicoMenorPreco(): number | null {
    return this.priceHistory.length ? Math.min(...this.priceHistory.map(p => Number(p.price))) : null;
  }

  get historicoMenorPrecoLoja(): string | null {
    if (!this.priceHistory.length) return null;
    return this.priceHistory.reduce((menor, p) => Number(p.price) < Number(menor.price) ? p : menor).lojaNome;
  }

  get historicoUltimoPreco(): number | null {
    return this.priceHistory.length ? Number(this.priceHistory[this.priceHistory.length - 1].price) : null;
  }

  // So mostra a aba quando ha conteudo real (destaques ou trailer): descricao/screenshots sozinhos
  // tambem existem pra trilhas sonoras e outros itens que nao sao jogo de fato.
  get temSobre(): boolean {
    const d = this.detalhes;
    return !!d && ((d.destaques?.length ?? 0) > 0 || !!d.trailerUrl);
  }

  // A aba precisa existir mesmo sem avaliacoes para que alguem possa publicar a primeira.
  get temReview(): boolean {
    return !!this.game;
  }

  get temFichaTecnica(): boolean {
    const d = this.detalhes;
    if (!d) return false;
    return !!(d.dataLancamento || d.desenvolvedores?.length || d.publicadoras?.length || d.generos?.length || this.modoJogo || this.linkSteam);
  }

  // A Steam nao manda um campo "modo de jogo" separado; aproxima pelas categorias (mesma fonte
  // usada em about-badges), procurando palavras-chave conhecidas de single/multiplayer.
  get modoJogo(): string | null {
    const categorias = (this.detalhes?.categorias ?? []).map(c => c.toLowerCase());
    if (!categorias.length) return null;
    const multiplayer = categorias.some(c => c.includes('multi') || c.includes('co-op') || c.includes('coop') || c.includes('mmo') || c.includes('pvp'));
    // "single" e o ingles (site em /en); "um jogador" e o portugues da Steam, que antes de
    // 17/10/2026 nao era reconhecido e escondia o modo de jogo de ~77 mil jogos.
    const umJogador = categorias.some(c => c.includes('single') || c.includes('um jogador'));
    if (multiplayer && umJogador) return this.i18n.t('Um jogador e multiplayer');
    if (multiplayer) return this.i18n.t('Multiplayer');
    if (umJogador) return this.i18n.t('Um jogador');
    return null;
  }

  // steamAppId vem da resposta de reviews (ja buscada pra aba Review), sem precisar de outra
  // chamada so pra montar esse link.
  get linkSteam(): string | null {
    const appId = this.avaliacoesSteam?.steamAppId;
    return appId ? `https://store.steampowered.com/app/${appId}` : null;
  }

  get temConquistas(): boolean {
    return (this.conquistas?.total ?? 0) > 0;
  }

  get conquistasFiltradas() {
    const lista = this.conquistas?.conquistas ?? [];
    if (this.filtroConquistas === 'desbloqueadas') return lista.filter(c => c.desbloqueada);
    if (this.filtroConquistas === 'bloqueadas') return lista.filter(c => !c.desbloqueada);
    return lista;
  }

  definirFiltroConquistas(filtro: 'todas' | 'desbloqueadas' | 'bloqueadas') {
    this.filtroConquistas = filtro;
  }

  // A Steam nao classifica raridade: aproximamos pelo percentual global de quem desbloqueou.
  raridade(percentualGlobal: number | null): string {
    if (percentualGlobal == null) return 'Raro';
    if (percentualGlobal >= 20) return 'Comum';
    if (percentualGlobal >= 5) return 'Incomum';
    return 'Raro';
  }

  get midias(): { tipo: 'trailer' | 'imagem'; url: string; thumb: string }[] {
    const d = this.detalhes;
    if (!d) return [];
    const itens: { tipo: 'trailer' | 'imagem'; url: string; thumb: string }[] = [];
    if (d.trailerUrl) {
      itens.push({ tipo: 'trailer', url: d.trailerUrl, thumb: d.trailerThumbnail || d.screenshots[0] || '' });
    }
    for (const url of d.screenshots) {
      itens.push({ tipo: 'imagem', url, thumb: url });
    }
    return itens;
  }

  get midiaAtual() {
    return this.midias[this.midiaAtiva] ?? null;
  }

  selecionarMidia(indice: number) {
    this.midiaAtiva = indice;
    this.pararTrailer();
  }

  proximaMidia() {
    const total = this.midias.length;
    if (total) this.midiaAtiva = (this.midiaAtiva + 1) % total;
    this.pararTrailer();
  }

  midiaAnterior() {
    const total = this.midias.length;
    if (total) this.midiaAtiva = (this.midiaAtiva - 1 + total) % total;
    this.pararTrailer();
  }

  async tocarTrailer() {
    const midia = this.midiaAtual;
    if (!midia || midia.tipo !== 'trailer') return;
    this.trailerTocando = true;
    this.cdr.detectChanges();
    const video = this.trailerVideoRef?.nativeElement;
    if (!video) return;

    if (video.canPlayType('application/vnd.apple.mpegurl')) {
      video.src = midia.url;
      video.play().catch(() => {});
      return;
    }

    const { default: HlsImpl } = await import('hls.js');
    if (!HlsImpl.isSupported()) return;
    this.hls?.destroy();
    this.hls = new HlsImpl();
    this.hls.loadSource(midia.url);
    this.hls.attachMedia(video);
    this.hls.on(HlsImpl.Events.MANIFEST_PARSED, () => video.play().catch(() => {}));
  }

  private pararTrailer() {
    this.trailerTocando = false;
    this.hls?.destroy();
    this.hls = undefined;
  }

  reviewPositividade(): number | null {
    const d = this.detalhes;
    if (!d) return null;
    const total = (d.reviewsPositivas ?? 0) + (d.reviewsNegativas ?? 0);
    return total > 0 ? Math.round(((d.reviewsPositivas ?? 0) / total) * 100) : null;
  }

  totalReviewsSteam(): number {
    return (this.detalhes?.reviewsPositivas ?? 0) + (this.detalhes?.reviewsNegativas ?? 0);
  }

  horasReviewSteam(minutos: number | null): string {
    if (!minutos) return this.i18n.t('Sem tempo de jogo público');
    const horas = Math.floor(minutos / 60);
    const resto = minutos % 60;
    return resto
      ? this.i18n.t('{horas}h {min}min jogadas', { horas, min: resto })
      : this.i18n.t('{horas}h jogadas', { horas });
  }

  perfilAutorSteam(steamId: string | null): string | null {
    return steamId ? `https://steamcommunity.com/profiles/${steamId}` : null;
  }

  get temMaisAvaliacoesSteam(): boolean {
    return !!this.avaliacoesSteam?.temMais && !!this.avaliacoesSteam.proximoCursor;
  }

  mostrarMaisAvaliacoesSteam() {
    const slug = this.game?.slug;
    const cursor = this.avaliacoesSteam?.proximoCursor;
    if (!slug || !cursor || this.carregandoMaisAvaliacoesSteam) return;

    this.carregandoMaisAvaliacoesSteam = true;
    this.gameService.getSteamReviews(slug, {
      cursor,
      ordenacao: this.ordenacaoAvaliacoesSteam,
      idioma: this.avaliacoesSteam?.idiomaConsulta ?? 'all',
    }).pipe(
      catchError(() => of(null))
    ).subscribe(proximaPagina => {
      if (proximaPagina && this.avaliacoesSteam) {
        const existentes = new Set(this.avaliacoesSteam.avaliacoes.map(item => item.id));
        const novas = proximaPagina.avaliacoes.filter(item => !existentes.has(item.id));
        this.avaliacoesSteam = {
          ...proximaPagina,
          avaliacoes: [...this.avaliacoesSteam.avaliacoes, ...novas],
        };
      }
      this.carregandoMaisAvaliacoesSteam = false;
      this.cdr.detectChanges();
    });
  }

  alterarOrdenacaoAvaliacoesSteam() {
    const slug = this.game?.slug;
    if (!slug) return;
    this.carregandoAvaliacoesSteam = true;
    this.avaliacoesSteam = null;
    this.carregarAvaliacoesSteam(slug);
  }

  private carregarAvaliacoesSteam(slug: string) {
    this.gameService.getSteamReviews(slug, {
      ordenacao: this.ordenacaoAvaliacoesSteam,
      idioma: this.gameService.idiomaAvaliacoes,
    }).pipe(
      catchError(() => of({
        steamAppId: null,
        avaliacoes: [],
        proximoCursor: null,
        temMais: false,
        idiomaConsulta: this.gameService.idiomaAvaliacoes,
        ordenacao: this.ordenacaoAvaliacoesSteam,
      }))
    ).subscribe(avaliacoes => {
      this.avaliacoesSteam = avaliacoes;
      this.carregandoAvaliacoesSteam = false;
      this.cdr.detectChanges();
      if (!this.avaliacoesSteamResolvida) {
        // O link "Ver na Steam" da ficha tecnica depende de avaliacoesSteam.steamAppId (linkSteam
        // getter) - espera o DOM assentar (setTimeout 0) antes de medir de novo, mesmo padrao do
        // "detalhes" (ver carregarDetalhesEConquistasEReviews).
        setTimeout(() => {
          this.medirEAtualizarCapa();
          this.avaliacoesSteamResolvida = true;
          this.atualizarCapaVisivel();
          this.cdr.detectChanges();
        });
      }
    });
  }

  reviewDescricaoSteam(): string {
    const descricao = this.detalhes?.notaReviews?.trim().toLowerCase();
    const traducoes: Record<string, string> = {
      'overwhelmingly positive': this.i18n.t('Extremamente positivas'),
      'very positive': this.i18n.t('Muito positivas'),
      'mostly positive': this.i18n.t('Majoritariamente positivas'),
      'positive': this.i18n.t('Positivas'),
      'mixed': this.i18n.t('Neutras'),
      'mostly negative': this.i18n.t('Majoritariamente negativas'),
      'negative': this.i18n.t('Negativas'),
      'very negative': this.i18n.t('Muito negativas'),
      'overwhelmingly negative': this.i18n.t('Extremamente negativas'),
    };
    return descricao ? (traducoes[descricao] ?? this.detalhes?.notaReviews ?? '') : '';
  }

  trocarSubTabReview(tab: 'steam' | 'ofertagames') {
    this.subTabReview = tab;
  }

  readonly estrelas = [1, 2, 3, 4, 5];

  distribuicaoPercentual(nota: number): number {
    const resumo = this.avaliacoes?.resumo;
    if (!resumo || !resumo.total) return 0;
    return Math.round(((resumo.distribuicao[nota] ?? 0) / resumo.total) * 100);
  }

  private resetarFormularioAvaliacao() {
    this.minhaNota = 0;
    this.estrelaEmFoco = 0;
    this.meuComentario = '';
  }

  definirEstrela(nota: number) {
    if (!this.auth.isLoggedIn) { irParaLogin(this.router, this.i18n.t('avaliar este jogo')); return; }
    this.minhaNota = nota;
  }

  async enviarAvaliacao() {
    if (!this.auth.isLoggedIn) { irParaLogin(this.router, this.i18n.t('avaliar este jogo')); return; }
    if (!this.game || !this.minhaNota || this.enviandoAvaliacao) return;
    this.enviandoAvaliacao = true;
    this.cdr.detectChanges();
    try {
      await this.reviewsService.avaliar(this.game.slug, this.minhaNota, this.meuComentario.trim());
      this.avaliacoes = await this.reviewsService.listar(this.game.slug);
    } catch { /* silencioso: formulario permanece pro usuario tentar de novo */ }
    this.enviandoAvaliacao = false;
    this.cdr.detectChanges();
  }

  async excluirAvaliacao() {
    if (!this.game) return;
    try {
      await this.reviewsService.remover(this.game.slug);
      this.avaliacoes = await this.reviewsService.listar(this.game.slug);
      this.resetarFormularioAvaliacao();
    } catch { /* silencioso */ }
    this.cdr.detectChanges();
  }

  relativeTime(value: string): string {
    const elapsed = Math.max(0, Date.now() - new Date(value).getTime());
    const minutos = Math.floor(elapsed / 60000);
    const t = this.i18n.t;
    if (minutos < 1) return t('agora mesmo');
    if (minutos < 60) return t('há {n} min', { n: minutos });
    const horas = Math.floor(minutos / 60);
    if (horas < 24) return t(horas === 1 ? 'há {n} hora' : 'há {n} horas', { n: horas });
    const dias = Math.floor(horas / 24);
    if (dias < 30) return t(dias === 1 ? 'há {n} dia' : 'há {n} dias', { n: dias });
    const meses = Math.floor(dias / 30);
    return t(meses === 1 ? 'há {n} mês' : 'há {n} meses', { n: meses });
  }

  async votarUtil(reviewId: number, util: boolean) {
    if (!this.game) return;
    if (!this.auth.isLoggedIn) { irParaLogin(this.router, this.i18n.t('votar nas avaliações')); return; }
    try {
      await this.reviewsService.votar(this.game.slug, reviewId, util);
      this.avaliacoes = await this.reviewsService.listar(this.game.slug);
      this.cdr.detectChanges();
    } catch { /* silencioso */ }
  }

  get monitoring(): boolean {
    return this.game ? this.favoritesService.isFavorited(this.game.slug) : false;
  }

  // Abre o popover de meta de preco, tanto pra comecar a monitorar quanto pra editar a meta de
  // um jogo ja monitorado - nos dois casos o usuario ve/preenche o campo antes de confirmar.
  abrirMenuMeta(event: Event) {
    event.preventDefault();
    event.stopPropagation();
    if (!this.game) return;
    if (!this.auth.isLoggedIn) {
      irParaLogin(this.router, this.i18n.t('monitorar o preço deste jogo'));
      return;
    }
    const atual = this.favoritesService.getFavorite(this.game.slug)?.targetPrice;
    this.metaPrecoInput = atual != null ? String(atual) : '';
    this.menuMetaAberto = true;
  }

  fecharMenuMeta() {
    this.menuMetaAberto = false;
    this.metaPrecoInput = '';
  }

  async salvarMeta() {
    if (!this.game || this.salvandoMeta) return;
    const valor = this.metaPrecoInput.trim().replace(',', '.');
    const targetPrice = valor ? Number(valor) : null;
    if (valor && (isNaN(targetPrice!) || targetPrice! < 0)) return;

    const jaMonitorava = this.monitoring;
    const titulo = this.game.title;
    this.salvandoMeta = true;
    try {
      await this.favoritesService.add(this.game.slug, targetPrice);
      this.fecharMenuMeta();
      this.avisos.sucesso(mensagemMeta(titulo, jaMonitorava, targetPrice, this.i18n.t, this.formatarValor));
    } catch {
      this.avisos.erro(this.i18n.t('Não foi possível salvar o monitoramento. Tente novamente.'));
    } finally {
      this.salvandoMeta = false;
      this.cdr.detectChanges();
    }
  }

  async removerMonitoramento() {
    if (!this.game || this.salvandoMeta) return;
    this.salvandoMeta = true;
    try {
      await this.favoritesService.remove(this.game.slug);
      this.fecharMenuMeta();
      this.avisos.info(this.i18n.t('{titulo} não está mais sendo monitorado.', { titulo: this.game.title }));
    } catch {
      this.avisos.erro(this.i18n.t('Não foi possível remover o monitoramento. Tente novamente.'));
    } finally {
      this.salvandoMeta = false;
      this.cdr.detectChanges();
    }
  }

  get personalFavorite(): boolean {
    return this.game ? this.profileFavoritesService.isFavorite(this.game.slug) : false;
  }

  async togglePersonalFavorite(event: Event) {
    event.preventDefault();
    event.stopPropagation();
    if (!this.game) return;
    if (!this.auth.isLoggedIn) { irParaLogin(this.router, this.i18n.t('favoritar este jogo')); return; }
    await this.profileFavoritesService.toggle(this.gameSummary(this.game));
    this.cdr.detectChanges();
  }

  async toggleMenuColecoes(event: Event) {
    event.preventDefault();
    event.stopPropagation();
    if (!this.auth.isLoggedIn) { irParaLogin(this.router, this.i18n.t('adicionar este jogo a uma lista')); return; }
    this.menuColecoesAberto = !this.menuColecoesAberto;
    if (this.menuColecoesAberto) await this.carregarColecoes();
    this.cdr.detectChanges();
  }

  fecharMenuColecoes() {
    this.menuColecoesAberto = false;
    this.novaListaNome = '';
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent) {
    if (this.menuColecoesAberto && !(event.target as HTMLElement).closest('.detail-collections')) {
      this.fecharMenuColecoes();
    }
    if (this.menuMetaAberto && !(event.target as HTMLElement).closest('.detail-monitor')) {
      this.fecharMenuMeta();
    }
  }

  private async carregarColecoes() {
    this.carregandoColecoes = true;
    this.cdr.detectChanges();
    try {
      this.colecoes = await this.colecoesService.listar();
    } catch {
      this.colecoes = [];
    }
    this.carregandoColecoes = false;
    this.cdr.detectChanges();
  }

  jogoNaColecao(colecao: ColecaoPerfil): boolean {
    return this.game ? colecao.jogos.some(jogo => jogo.slug === this.game!.slug) : false;
  }

  async alternarColecao(colecao: ColecaoPerfil) {
    if (!this.game) return;
    try {
      if (this.jogoNaColecao(colecao)) await this.colecoesService.removerJogo(colecao.id, this.game.slug);
      else await this.colecoesService.adicionarItem(colecao.id, { slug: this.game.slug });
      await this.carregarColecoes();
    } catch { /* silencioso: o menu apenas nao reflete a mudanca */ }
    this.cdr.detectChanges();
  }

  async criarListaComJogo() {
    const nome = this.novaListaNome.trim();
    if (!this.game || !nome || this.criandoLista) return;
    this.criandoLista = true;
    try {
      const idsAntes = new Set(this.colecoes.map(lista => lista.id));
      await this.colecoesService.criar(nome);
      const listas = await this.colecoesService.listar();
      // A colecao recem-criada e a que ainda nao existia antes de criar.
      const nova = listas.find(lista => !idsAntes.has(lista.id));
      if (nova) await this.colecoesService.adicionarItem(nova.id, { slug: this.game.slug });
      this.novaListaNome = '';
      await this.carregarColecoes();
    } catch { /* silencioso */ }
    this.criandoLista = false;
    this.cdr.detectChanges();
  }

  get isLoggedIn(): boolean {
    return this.auth.isLoggedIn;
  }

  private gameSummary(game: GameDetailModel): GameSummary {
    const bestOffer = game.offers.reduce<Offer | null>(
      (best, offer) => !best || offer.price < best.price ? offer : best,
      null
    );

    return {
      slug: game.slug,
      title: game.title,
      coverUrl: game.coverUrl,
      minPrice: bestOffer?.price ?? null,
      regularPrice: bestOffer?.regularPrice ?? null,
    };
  }

  // Cooldown de 5min por jogo no backend (ver ServicoCatalogo.COOLDOWN_REFRESH_MANUAL): ao ter
  // sucesso ja sabemos que o proximo clique vai ser barrado, entao inicia a contagem sem esperar
  // pelo 429. O botao mostra a contagem regressiva em vez de uma mensagem separada embaixo.
  private static readonly COOLDOWN_PADRAO_SEGUNDOS = 300;

  /**
   * "Atualizar preços". O botao so para de girar quando os precos NOVOS ja estao na tela: antes a
   * mensagem "Ofertas atualizadas" aparecia assim que o backend respondia, com a tabela ainda
   * antiga, e ficava la pra sempre. Agora as linhas que mudaram piscam e um aviso resume o que
   * aconteceu (ou diz que nada mudou, pra pessoa saber que o botao funcionou).
   */
  refresh() {
    if (!this.game || this.refreshing || this.cooldownSegundos > 0) return;
    this.refreshing = true;
    this.limparMudancas();
    this.cdr.detectChanges();
    const slug = this.game.slug;
    const antes = this.game.offers;
    this.gameService.refreshGame(slug).subscribe({
      next: (resultado) => {
        this.iniciarCooldown(GameDetail.COOLDOWN_PADRAO_SEGUNDOS);
        const parcial = !!resultado.regioesPendentes?.length;
        this.gameService.getGame(slug).subscribe({
          next: (d) => {
            const comparacao = compararOfertas(antes, d.offers, this.i18n.t);
            this.game = d;
            this.refreshing = false;
            this.mostrarMudancas(comparacao.porLoja, comparacao.melhorPrecoCaiu);
            if (parcial) this.avisos.info(this.i18n.t('Atualização parcial: não foi possível atualizar todos os preços em dólar. Tente novamente mais tarde.'));
            else if (comparacao.houveMudanca) this.avisos.sucesso(comparacao.resumo);
            else this.avisos.info(comparacao.resumo);
            this.cdr.detectChanges();
          },
          error: () => {
            // O backend atualizou, so a releitura falhou: nao da pra mostrar o que mudou.
            this.refreshing = false;
            this.avisos.info(this.i18n.t(parcial
              ? 'Atualização parcial: não foi possível atualizar todos os preços em dólar. Tente novamente mais tarde.'
              : 'Preços atualizados. Recarregue a página pra ver os valores novos.'));
            this.cdr.detectChanges();
          },
        });
        this.carregarHistoricoPrecos(slug);
      },
      error: (erro: HttpErrorResponse) => {
        this.refreshing = false;
        if (erro.status === 429) {
          // O proprio botao mostra a contagem regressiva; aviso aqui seria redundante.
          this.iniciarCooldown(erro.error?.segundosRestantes ?? GameDetail.COOLDOWN_PADRAO_SEGUNDOS);
        } else {
          this.avisos.erro(this.i18n.t('Não foi possível atualizar os preços. Tente novamente.'));
        }
        this.cdr.detectChanges();
      }
    });
  }

  mudancaDaOferta(loja: string): MudancaOferta | undefined {
    return this.mudancasOfertas.get(loja);
  }

  private mostrarMudancas(porLoja: Map<string, MudancaOferta>, melhorPrecoCaiu: boolean) {
    clearTimeout(this.timerMudancas);
    this.mudancasOfertas = porLoja;
    this.melhorPrecoCaiu = melhorPrecoCaiu;
    // Um pouco mais que a animacao oferta-destaque em game-detail.scss (1.6s).
    this.timerMudancas = setTimeout(() => { this.limparMudancas(); this.cdr.detectChanges(); }, 1800);
  }

  private limparMudancas() {
    clearTimeout(this.timerMudancas);
    this.mudancasOfertas = new Map();
    this.melhorPrecoCaiu = false;
  }

  private iniciarCooldown(segundos: number) {
    this.pararCooldown();
    this.cooldownSegundos = Math.max(0, Math.round(segundos));
    if (this.cooldownSegundos === 0) return;
    this.cooldownInterval = setInterval(() => {
      this.cooldownSegundos--;
      if (this.cooldownSegundos <= 0) {
        this.pararCooldown();
      }
      this.cdr.detectChanges();
    }, 1000);
  }

  private pararCooldown() {
    if (this.cooldownInterval) clearInterval(this.cooldownInterval);
    this.cooldownInterval = undefined;
    this.cooldownSegundos = 0;
  }

  get rotuloBotaoRefresh(): string {
    if (this.refreshing) return this.i18n.t('Atualizando...');
    if (this.cooldownSegundos > 0) {
      const minutos = Math.floor(this.cooldownSegundos / 60);
      const segundos = this.cooldownSegundos % 60;
      return this.i18n.t('Aguarde {tempo}', { tempo: `${minutos}:${segundos.toString().padStart(2, '0')}` });
    }
    return this.i18n.t('Atualizar preços');
  }

  /**
   * Dados estruturados (schema.org) da pagina do jogo: nome, capa e a faixa de preco entre as lojas.
   * E o que permite o Google mostrar o preco direto no resultado da busca. Sem oferta, vai so o jogo
   * (AggregateOffer sem preco e invalido).
   *
   * <p>Tipo duplo de proposito (05/10/2026): o trecho de preco do Google so existe pra `Product`; com
   * `VideoGame` sozinho o resultado saia sem preco nenhum. `VideoGame` fica pra dizer o que o
   * produto e.
   */
  private jsonLdJogo(jogo: GameDetailModel): object {
    const precos = jogo.offers.map(o => o.price).filter(p => p != null && p >= 0);
    return {
      '@context': 'https://schema.org',
      '@type': ['Product', 'VideoGame'],
      name: jogo.title,
      description: descricaoSeoJogo(jogo.title, jogo.offers, this.i18n.t, this.formatarValor),
      url: urlNoIdioma(`/jogo/${jogo.slug}`, this.i18n.idioma),
      ...(jogo.coverUrl ? { image: jogo.coverUrl } : {}),
      ...(precos.length ? {
        offers: {
          '@type': 'AggregateOffer',
          priceCurrency: this.moeda.codigo,
          lowPrice: Math.min(...precos).toFixed(2),
          highPrice: Math.max(...precos).toFixed(2),
          offerCount: precos.length,
        },
      } : {}),
    };
  }

  bestPrice(offers: Offer[]): number | null {
    if (!offers.length) return null;
    return Math.min(...offers.map(o => o.price));
  }

  bestOffer(offers: Offer[]): Offer | null {
    return offers.reduce<Offer | null>((best, offer) => !best || offer.price < best.price ? offer : best, null);
  }

  /** Preco regular da melhor oferta, so quando e maior que o preco atual (senao nao ha o que riscar). */
  precoAnteriorDaMelhor(offers: Offer[]): number | null {
    const melhor = this.bestOffer(offers);
    return melhor?.regularPrice && melhor.regularPrice > melhor.price ? melhor.regularPrice : null;
  }

  discount(offer: Offer): number {
    if (!offer.regularPrice) return 0;
    return Math.round((1 - offer.price / offer.regularPrice) * 100);
  }

  /** Arrow pra passar como funcao (SEO, aviso de meta) sem perder o this. */
  private readonly formatarValor = (valor: number) => this.moeda.formatar(valor);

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
