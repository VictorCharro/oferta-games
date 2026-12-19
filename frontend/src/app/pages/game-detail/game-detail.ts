import { Component, OnInit, OnDestroy, ChangeDetectorRef, HostListener, ViewChild, ElementRef, afterNextRender, afterEveryRender, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { GameCard } from '../../components/game-card/game-card';
import { PriceHistoryChart } from '../../components/price-history-chart/price-history-chart';
import { MedidorPreco } from '../../components/medidor-preco/medidor-preco';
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
import { registrarCompartilhamento, registrarLojaClicada } from '../../services/estatisticas';
import { MudancaOferta, compararOfertas } from './comparar-ofertas';
import { resumoDoJogo, textoDoSobre } from './sobre-jogo';
import { resumoDePreco } from './resumo-preco';
import { perguntasDoJogo } from './texto-precos';
import { AbasDeslizantes } from '../../diretivas/abas-deslizantes';
import { EntradaAnimada } from '../../diretivas/entrada-animada';
import { descricaoSeoJogo, tituloSeoJogo } from './seo-jogo';
import { miniaturaSteam, srcsetCapturaSteam } from './miniatura-steam';
import { linkTelegram, linkWhatsApp, OrigemCompartilhamento, textoDeCompartilhamento, urlDeCompartilhamento } from './compartilhar';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

@Component({
  selector: 'app-game-detail',
  imports: [TraduzirPipe, CommonModule, FormsModule, RouterModule, GameCard, PriceHistoryChart, MedidorPreco, AbasDeslizantes, EntradaAnimada],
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

  /**
   * DLCs e "Jogos parecidos" mostram so uma fileira, com "Ver mais" / "Ver menos". Todos os cards ficam no
   * HTML (os links continuam existindo pro Google; so a fileira de baixo fica recolhida por CSS), e o numero de
   * cards por fileira vem do que a grade realmente calculou (muda com a largura da tela).
   */
  colunasGrade = 6;
  expandidos = { dlcs: false, parecidos: false };
  private readonly medirColunasGrade = afterEveryRender(() => {
    const grade = document.querySelector('.dlc-grid');
    if (!grade) return;
    const colunas = getComputedStyle(grade).gridTemplateColumns.split(' ').filter(Boolean).length;
    if (colunas > 0 && colunas !== this.colunasGrade) {
      this.colunasGrade = colunas;
      this.cdr.markForCheck();
    }
  });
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
  /** Jogos do mesmo genero e popularidade parecida (secao "Jogos parecidos"). */
  parecidos: GameSummary[] = [];
  conquistas: RespostaConquistas | null = null;
  midiaAtiva = 0;
  trailerTocando = false;
  @ViewChild('trailerVideo') trailerVideoRef?: ElementRef<HTMLVideoElement>;
  private hls?: Hls;
  menuColecoesAberto = false;
  menuMetaAberto = false;
  menuCompartilharAberto = false;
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
  /** So os precos do historico, pro medidor (guardado pra nao criar um array novo a cada ciclo). */
  precosHistorico: number[] = [];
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

  ngOnInit() {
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
        this.parecidos = [];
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
        this.menuCompartilharAberto = false;
        this.pararTrailer();
        this.resetarFormularioAvaliacao();
        this.filtroConquistas = 'todas';
        this.priceHistory = [];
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
      // Dados estruturados de novo, agora com descricao, genero e desenvolvedora (ver jsonLdJogo).
      if (this.game) this.seo.dadosEstruturados(this.jsonLdJogo(this.game));
      this.cdr.detectChanges();
    });
    this.gameService.getParecidos(slug).pipe(catchError(() => of([] as GameSummary[]))).subscribe(lista => {
      this.parecidos = lista;
      this.cdr.detectChanges();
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
      this.precosHistorico = historico.map(p => Number(p.price));
      // O FAQ (e o JSON-LD) inclui o piso de 90 dias, que so existe depois do historico.
      if (this.game) this.seo.dadosEstruturados(this.jsonLdJogo(this.game));
      this.cdr.detectChanges();
    });
  }

  get temHistoricoSuficiente(): boolean {
    return temHistoricoParaGrafico(this.priceHistory);
  }

  /** Perguntas visiveis e, as mesmas, no JSON-LD FAQPage. */
  get perguntasFaq() {
    if (!this.game) return [];
    return perguntasDoJogo({
      titulo: this.game.title,
      ofertas: this.game.offers,
      historico: this.priceHistory,
    }, this.formatarValor, this.i18n.locale, this.i18n.t);
  }

  /**
   * Texto de preco embaixo do grafico (23/11/2026, ver resumo-preco.ts): preco de hoje, menor preco com
   * data e loja, quantas vezes o melhor preco mudou e a distancia do minimo. E o dado que so o site tem.
   */
  get resumoPreco(): string {
    if (!this.game) return '';
    const melhor = this.bestOffer(this.game.offers);
    const lojas = new Set(this.game.offers.map(o => o.storeName.toLowerCase()));
    return resumoDePreco({
      titulo: this.game.title,
      melhorPreco: melhor?.price ?? null,
      melhorLoja: melhor?.storeName ?? null,
      totalLojas: lojas.size,
      precoRegular: melhor?.regularPrice ?? null,
      historico: this.priceHistory,
    }, valor => this.moeda.formatar(valor), this.i18n.locale, this.i18n.t);
  }

  get historicoUltimoPreco(): number | null {
    return this.priceHistory.length ? Number(this.priceHistory[this.priceHistory.length - 1].price) : null;
  }

  // So mostra a aba quando ha conteudo real (destaques ou trailer): descricao/screenshots sozinhos
  // tambem existem pra trilhas sonoras e outros itens que nao sao jogo de fato.
  get temSobre(): boolean {
    const d = this.detalhes;
    if (!d) return false;
    // A aba Sobre mostra a descricao completa, destaques, categorias, requisitos e dados do jogo. Existe se
    // houver qualquer coisa disso alem do que o resumo da aba Precos ja traz (antes so olhava destaques e
    // trailer, e jogos como o Civilization VI, com descricao e requisitos de sobra, ficavam sem a aba).
    const descricaoMaiorQueOResumo = (d.sobreCompleto?.trim().length ?? 0) > (d.descricao?.trim().length ?? 0);
    return (d.destaques?.length ?? 0) > 0
      || !!d.trailerUrl
      || (d.categorias?.length ?? 0) > 0
      || !!d.requisitosMinimos
      || !!d.requisitosRecomendados
      || descricaoMaiorQueOResumo;
  }

  /**
   * Quanto encolher o preco grande do heroi pra ele, o preco regular riscado e o selo de desconto caberem
   * na MESMA linha da caixa (0 = tamanho cheio, 1 = medio, 2 = pequeno). Depende do tamanho do texto
   * formatado ("R$ 89,50" cabe cheio; "R$ 209,30" precisa do medio; "R$ 1.299,00" do pequeno).
   */
  get tamanhoPrecoHeroi(): 0 | 1 | 2 {
    const melhor = this.bestPrice(this.game?.offers ?? []);
    const tamanho = melhor == null ? 0 : this.formatPrice(melhor).length;
    return tamanho >= 11 ? 2 : tamanho >= 9 ? 1 : 0;
  }

  /** Desconto da melhor oferta sobre o preco regular dela, em % (0 sem desconto). */
  get descontoDaMelhor(): number {
    const melhor = this.bestOffer(this.game?.offers ?? []);
    return melhor ? this.discount(melhor) : 0;
  }

  /** Arte da faixa atras da barra de topo: uma captura de tela (a segunda, a primeira vai na midia grande); sem elas, a capa. */
  get arteDeFundo(): string | null {
    const capturas = this.detalhes?.screenshots ?? [];
    const arte = capturas[1] ?? capturas[0];
    // Fica desfocada e escurecida: a de 600 px basta (a original de 1920 pesa ~600 KB).
    return arte ? miniaturaSteam(arte, '600x338') : this.game?.coverUrl ?? null;
  }

  /** Trecho da descricao na aba Precos. Sem aba "Sobre" pra abrir, mostra mais, pois nao ha outro lugar pra ler o resto. */
  get textoSobre(): string {
    return textoDoSobre(this.detalhes, this.temSobre ? 450 : 900);
  }

  get resumoJogo(): string {
    return this.game ? resumoDoJogo(this.game.title, this.detalhes, this.i18n.t) : '';
  }

  /** "Ver descricao completa": leva pra aba Sobre (midia, destaques, requisitos). */
  abrirSobre() {
    this.abrirAba('sobre');
  }

  /** Troca de aba e leva a tela ate as abas (usado pelo botao do "Sobre" e pelos "Ver todas" dos resumos). */
  abrirAba(aba: 'sobre' | 'review' | 'conquistas') {
    this.activeTab = aba;
    this.cdr.detectChanges();
    setTimeout(() => (document.querySelector('.detail-tabs') as HTMLElement | null)?.scrollIntoView?.({ block: 'start' }));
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

  /**
   * Guarda a lista pronta pra mesma resposta de detalhes: este getter roda a cada deteccao de
   * mudancas (o celular dispara uma a cada rolagem/barra de endereco que some), e uma lista nova
   * com objetos novos fazia o `*ngFor` recriar todas as miniaturas, que piscavam ao rolar.
   */
  private midiasCache?: { detalhes: unknown; itens: { tipo: 'trailer' | 'imagem'; url: string; thumb: string }[] };

  get midias(): { tipo: 'trailer' | 'imagem'; url: string; thumb: string }[] {
    const d = this.detalhes;
    if (!d) return [];
    if (this.midiasCache?.detalhes === d) return this.midiasCache.itens;
    const itens: { tipo: 'trailer' | 'imagem'; url: string; thumb: string }[] = [];
    if (d.trailerUrl) {
      itens.push({ tipo: 'trailer', url: d.trailerUrl, thumb: d.trailerThumbnail || miniaturaSteam(d.screenshots[0] ?? '', '600x338') });
    }
    for (const url of d.screenshots) {
      // A miniatura da fila e exibida a 90x50: a de 116x65 pesa ~6 KB, a original ~600 KB (issue #72).
      itens.push({ tipo: 'imagem', url, thumb: miniaturaSteam(url, '116x65') });
    }
    this.midiasCache = { detalhes: d, itens };
    return itens;
  }

  /** srcset da captura grande: o celular baixa a de 600 px, o desktop a original. */
  srcsetCaptura(url: string): string | null {
    return srcsetCapturaSteam(url);
  }

  /** Identifica a miniatura pelo tipo e endereco, nao pelo objeto: sobrevive a uma lista refeita. */
  chaveDaMidia(_indice: number, midia: { tipo: string; url: string }): string {
    return `${midia.tipo}:${midia.url}`;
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
    this.menuCompartilharAberto = false;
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
    this.menuCompartilharAberto = false;
    this.menuColecoesAberto = !this.menuColecoesAberto;
    if (this.menuColecoesAberto) await this.carregarColecoes();
    this.cdr.detectChanges();
  }

  fecharMenuColecoes() {
    this.menuColecoesAberto = false;
    this.novaListaNome = '';
  }

  /**
   * No celular, abre o compartilhamento do proprio aparelho. No computador (ou quando ele nao
   * existe), abre o menu com WhatsApp, Telegram e "Copiar link". O canonical continua limpo: os
   * UTM entram so no link compartilhado (ver compartilhar.ts).
   */
  compartilhar(event: Event) {
    event.preventDefault();
    event.stopPropagation();
    if (!this.game) return;
    if (this.usarCompartilhamentoNativo()) {
      this.compartilharNativo();
      return;
    }
    this.fecharMenuColecoes();
    this.fecharMenuMeta();
    this.menuCompartilharAberto = !this.menuCompartilharAberto;
    this.cdr.detectChanges();
    if (this.menuCompartilharAberto) this.focarPrimeiroItemCompartilhar();
  }

  /** "Celular" = ponteiro grosso (dedo); no desktop com mouse o menu de opcoes aparece direto. */
  private usarCompartilhamentoNativo(): boolean {
    return typeof navigator !== 'undefined'
      && typeof navigator.share === 'function'
      && typeof window !== 'undefined'
      && window.matchMedia?.('(pointer: coarse)')?.matches === true;
  }

  private compartilharNativo() {
    if (!this.game) return;
    navigator.share({
      title: this.game.title,
      text: this.textoCompartilhar(),
      url: this.urlCompartilhar('nativo'),
    }).then(() => {
      // So conta quando o aparelho conclui; cancelar cai no AbortError abaixo e nao e compartilhamento.
      registrarCompartilhamento('nativo');
    }).catch((erro: DOMException) => {
      // Cancelar o compartilhamento nao e erro; falha do aparelho cai no menu manual.
      if (erro?.name === 'AbortError') return;
      this.menuCompartilharAberto = true;
      this.cdr.detectChanges();
      this.focarPrimeiroItemCompartilhar();
    });
  }

  urlCompartilhar(origem: OrigemCompartilhamento): string {
    if (!this.game) return '';
    return urlDeCompartilhamento(urlNoIdioma(`/jogo/${this.game.slug}`, this.i18n.idioma), origem);
  }

  linkWhatsApp(): string {
    return linkWhatsApp(this.textoCompartilhar(), this.urlCompartilhar('whatsapp'));
  }

  linkTelegram(): string {
    return linkTelegram(this.textoCompartilhar(), this.urlCompartilhar('telegram'));
  }

  private textoCompartilhar(): string {
    if (!this.game) return '';
    const menor = this.bestPrice(this.game.offers);
    return textoDeCompartilhamento(this.game.title, menor != null ? this.formatPrice(menor) : null, this.i18n.t);
  }

  fecharMenuCompartilhar() {
    this.menuCompartilharAberto = false;
    this.cdr.detectChanges();
  }

  /** Estatisticas: clique em uma opcao do menu de compartilhar. */
  compartilharPorCanal(origem: OrigemCompartilhamento) {
    registrarCompartilhamento(origem);
    this.fecharMenuCompartilhar();
  }

  async copiarLinkCompartilhar() {
    try {
      await navigator.clipboard.writeText(this.urlCompartilhar('copiar'));
      registrarCompartilhamento('copiar');
      this.fecharMenuCompartilhar();
      document.querySelector<HTMLElement>('.detail-share-btn')?.focus();
      this.avisos.sucesso(this.i18n.t('Link copiado.'));
    } catch {
      this.avisos.erro(this.i18n.t('Não foi possível copiar o link.'));
    }
  }

  private focarPrimeiroItemCompartilhar() {
    setTimeout(() => {
      document.querySelector<HTMLElement>('.detail-share-menu a, .detail-share-menu button')?.focus();
    });
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent) {
    if (this.menuColecoesAberto && !(event.target as HTMLElement).closest('.detail-collections')) {
      this.fecharMenuColecoes();
    }
    if (this.menuMetaAberto && !(event.target as HTMLElement).closest('.detail-monitor')) {
      this.fecharMenuMeta();
    }
    if (this.menuCompartilharAberto && !(event.target as HTMLElement).closest('.detail-share')) {
      this.fecharMenuCompartilhar();
    }
  }

  @HostListener('document:keydown.escape')
  onEscape() {
    if (!this.menuCompartilharAberto) return;
    this.fecharMenuCompartilhar();
    document.querySelector<HTMLElement>('.detail-share-btn')?.focus();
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
    const produto = {
      '@type': ['Product', 'VideoGame'],
      name: jogo.title,
      description: textoDoSobre(this.detalhes, 300) || descricaoSeoJogo(jogo.title, jogo.offers, this.i18n.t, this.formatarValor),
      url: urlNoIdioma(`/jogo/${jogo.slug}`, this.i18n.idioma),
      ...(jogo.coverUrl ? { image: jogo.coverUrl } : {}),
      ...(this.detalhes?.generos?.length ? { genre: this.detalhes.generos } : {}),
      ...(this.detalhes?.publicadoras?.[0] ? { publisher: { '@type': 'Organization', name: this.detalhes.publicadoras[0] } } : {}),
      ...(this.detalhes?.desenvolvedores?.[0] ? { author: { '@type': 'Organization', name: this.detalhes.desenvolvedores[0] } } : {}),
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
    const faq = this.perguntasFaq;
    if (!faq.length) return { '@context': 'https://schema.org', ...produto };
    return {
      '@context': 'https://schema.org',
      '@graph': [
        produto,
        {
          '@type': 'FAQPage',
          mainEntity: faq.map(item => ({
            '@type': 'Question',
            name: item.pergunta,
            acceptedAnswer: { '@type': 'Answer', text: item.resposta },
          })),
        },
      ],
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
  readonly formatarValor = (valor: number) => this.moeda.formatar(valor);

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
