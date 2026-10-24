import { Component, ElementRef, HostListener, ChangeDetectorRef, OnInit, OnDestroy, ViewChild, inject } from '@angular/core';
import { Router, NavigationEnd } from '@angular/router';
import { Subject, Subscription, catchError, of } from 'rxjs';
import { debounceTime, distinctUntilChanged, filter, switchMap } from 'rxjs/operators';
import { MenuMobileService } from '../../services/menu-mobile';
import { AuthService } from '../../services/auth';
import { GameService, GameSummary } from '../../services/game';
import { SearchService } from '../../services/search';
import { PerfisService } from '../../services/perfis';
import { MinhaMensagem, NotificationsService, PriceNotification } from '../../services/notifications';
import { AcessoAdminService } from '../../services/acesso-admin';
import { Traducao } from '../../i18n/traducao';
import { Moeda, formatarPreco } from '../../i18n/moeda';

/** Igual a duracao da animacao de fechar a busca em topbar.scss (200ms). */
const DURACAO_FECHAR_BUSCA_MS = 200;

/** Navegacao global e sugestoes; falhas de uma consulta nao encerram a entrada de busca. */
@Component({
  selector: 'app-topbar',
  standalone: false,
  templateUrl: './topbar.html',
  styleUrl: './topbar.scss',
})
export class Topbar implements OnInit, OnDestroy {
  private readonly i18n = inject(Traducao);
  private readonly moeda = inject(Moeda);
  searchQuery = '';
  dropdownOpen = false;
  notificationsOpen = false;
  suggestions: GameSummary[] = [];
  notifications: PriceNotification[] = [];
  showSuggestions = false;
  // A busca e uma lupa que abre o campo por cima do menu (computador e celular, 21/10/2026).
  buscaAberta = false;
  // Janelinha da animacao de fechar: o campo ainda esta na tela enquanto recolhe pra direita.
  buscaFechando = false;
  private fecharTimer?: ReturnType<typeof setTimeout>;
  // Barra transparente no alto da pagina; ao rolar vira vidro escuro (classe .rolou).
  rolou = false;
  @ViewChild('searchInput') private searchInputRef?: ElementRef<HTMLInputElement>;
  private isCatalogPage = false;
  private sub!: Subscription;
  private avatarSub!: Subscription;
  private routeSub!: Subscription;
  private searchSub!: Subscription;
  private notificationsSub!: Subscription;
  private mensagensSub?: Subscription;
  private sessaoSub!: Subscription;
  private searchInput$ = new Subject<string>();

  constructor(
    public auth: AuthService,
    public menuMobile: MenuMobileService,
    private router: Router,
    private gameService: GameService,
    private searchService: SearchService,
    private perfisService: PerfisService,
    private notificationsService: NotificationsService,
    private cdr: ChangeDetectorRef,
    private acessoAdmin: AcessoAdminService
  ) {}

  ngOnInit() {
    // Pagina restaurada ja rolada (voltar do navegador): a barra ja nasce com fundo.
    this.rolou = typeof window !== 'undefined' && window.scrollY > 8;
    // Trocou de conta (ou saiu): o atalho de admin some ate o menu perguntar de novo.
    this.sub = this.auth.user$.subscribe(() => { this.ehAdmin = false; this.cdr.detectChanges(); });
    // Sem isto o bloco de login fica escondido: o template depende de sessaoResolvida, e a virada
    // dela pode nao coincidir com uma emissao de user$ (quando ja estava null e continua null).
    this.sessaoSub = this.auth.sessaoResolvida$.subscribe(() => this.cdr.detectChanges());
    this.avatarSub = this.auth.avatar$.subscribe(() => this.cdr.detectChanges());
    this.notificationsSub = this.notificationsService.list$.subscribe(notifications => { this.notifications = notifications; this.cdr.detectChanges(); });
    this.mensagensSub = this.notificationsService.mensagens$.subscribe(() => this.cdr.detectChanges());

    this.isCatalogPage = this.router.url.startsWith('/catalogo');
    this.routeSub = this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd))
      .subscribe(e => {
        // Fecha o drawer tambem em navegacao que nao veio de clicar num link da sidebar (voltar
        // do navegador, redirect programatico) — sem isso ele ficaria aberto sobre a pagina nova.
        this.menuMobile.close();
        this.buscaAberta = false;
        this.buscaFechando = false;
        this.isCatalogPage = e.urlAfterRedirects.startsWith('/catalogo');
        this.searchQuery = '';
        this.suggestions = [];
        this.showSuggestions = false;
        this.searchService.setQuery('');
        // Idem acima: fechar menu animado precisa do ciclo completo (markForCheck) pra sair do DOM.
        this.cdr.markForCheck();
      });

    this.searchSub = this.searchInput$
      .pipe(
        debounceTime(250),
        distinctUntilChanged(),
        switchMap(q => {
          const trimmed = q.trim();
          if (trimmed.length < 2) return of([]);
          // Recuperar dentro do switchMap mantem a inscricao para os proximos termos.
          return this.gameService.searchGames(trimmed).pipe(catchError(() => of([])));
        })
      )
      .subscribe(results => {
        this.suggestions = results.slice(0, 6);
        this.showSuggestions = this.suggestions.length > 0;
        // markForCheck, e nao detectChanges: o menu de sugestoes tem animate.enter/animate.leave, e o
        // Angular so insere/remove esse elemento no ciclo completo da aplicacao. Com detectChanges
        // local o menu nao aparecia ate a proxima tecla (26/09/2026).
        this.cdr.markForCheck();
      });
  }

  ngOnDestroy() {
    clearTimeout(this.fecharTimer);
    this.sub?.unsubscribe();
    this.avatarSub?.unsubscribe();
    this.routeSub?.unsubscribe();
    this.searchSub?.unsubscribe();
    this.notificationsSub?.unsubscribe();
    this.mensagensSub?.unsubscribe();
    this.sessaoSub?.unsubscribe();
  }

  onSearchInput(value: string) {
    if (this.isCatalogPage) {
      this.suggestions = [];
      this.showSuggestions = false;
      this.searchService.setQuery(value);
      return;
    }
    if (!value.trim()) {
      this.suggestions = [];
      this.showSuggestions = false;
    }
    this.searchInput$.next(value);
  }

  onSearchFocus() {
    if (this.suggestions.length && !this.isCatalogPage) this.showSuggestions = true;
  }

  onSearch(event: KeyboardEvent) {
    if (event.key === 'Enter' && this.searchQuery.trim() && !this.isCatalogPage) {
      this.showSuggestions = false;
      this.router.navigate(['/busca'], { queryParams: { q: this.searchQuery.trim() } });
    } else if (event.key === 'Escape') {
      this.fecharBusca();
    }
  }

  /**
   * Abre a busca por cima da barra (computador e celular), ja com o cursor no campo. O campo e o
   * MESMO elemento sempre usado, so a visibilidade muda via CSS; nao ha um segundo input.
   */
  abrirBusca() {
    clearTimeout(this.fecharTimer);
    this.buscaFechando = false;
    this.buscaAberta = true;
    this.cdr.detectChanges();
    // setTimeout(0): a troca de classe que torna o input visivel (display:none -> flex) precisa
    // renderizar antes do focus — focar um elemento ainda display:none e um no-op silencioso.
    setTimeout(() => {
      const campo = this.searchInputRef?.nativeElement;
      campo?.focus();
      campo?.select();
    });
  }

  /** Recolhe o campo pra direita (animacao) e so depois tira ele da tela. */
  fecharBusca() {
    if (!this.buscaAberta || this.buscaFechando) return;
    this.showSuggestions = false;
    this.buscaFechando = true;
    this.cdr.markForCheck();
    this.fecharTimer = setTimeout(() => {
      this.buscaAberta = false;
      this.buscaFechando = false;
      this.cdr.markForCheck();
    }, DURACAO_FECHAR_BUSCA_MS);
  }

  @HostListener('window:scroll')
  aoRolar() {
    const rolou = window.scrollY > 8;
    if (rolou !== this.rolou) {
      this.rolou = rolou;
      this.cdr.markForCheck();
    }
  }

  /** "/" ou Ctrl+K abrem a busca (fora de campos de texto); Esc fecha. */
  @HostListener('document:keydown', ['$event'])
  atalhosDeBusca(e: KeyboardEvent) {
    if (e.key === 'Escape' && this.buscaAberta) { this.fecharBusca(); return; }
    const alvo = e.target as HTMLElement | null;
    const digitando = !!alvo && (alvo.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(alvo.tagName));
    const ctrlK = (e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k';
    const barra = e.key === '/' && !digitando && !e.ctrlKey && !e.metaKey && !e.altKey;
    if (ctrlK || barra) {
      e.preventDefault();
      this.abrirBusca();
    }
  }

  closeSuggestions() {
    this.showSuggestions = false;
    this.searchQuery = '';
    this.suggestions = [];
  }

  formatPrice(price: number | string | null): string {
    const n = Number(price);
    if (price == null || isNaN(n)) return '—';
    return this.moeda.formatar(n);
  }

  /**
   * Mostra o atalho "Administração" no menu da conta pra quem e admin (26/09/2026). A pergunta ao
   * backend so acontece ao abrir o menu (e fica guardada), e nao em todo carregamento de pagina pra
   * todo visitante.
   */
  ehAdmin = false;

  toggleDropdown() {
    this.dropdownOpen = !this.dropdownOpen;
    if (this.dropdownOpen && this.auth.isLoggedIn) {
      this.acessoAdmin.ehAdmin().then(sim => { this.ehAdmin = sim; this.cdr.markForCheck(); });
    }
  }
  toggleNotifications() {
    this.notificationsOpen = !this.notificationsOpen;
    // Busca respostas novas ao abrir o sino: sem isso so chegariam no proximo login/recarga.
    if (this.notificationsOpen) this.notificationsService.loadMensagens();
  }

  get unreadNotifications(): number { return this.notificationsService.unreadCount; }
  get respostasNaoLidas(): MinhaMensagem[] { return this.notificationsService.respostasNaoLidas; }

  abrirResposta() {
    this.notificationsOpen = false;
    this.router.navigate(['/contato'], { fragment: 'minhas' });
  }

  // Alerta na moeda em que o jogo e monitorado, que pode nao ser a escolhida agora.
  formatNotificationPrice(price: number, moeda?: string): string { return formatarPreco(Number(price), moeda, this.i18n.locale); }

  relativeNotificationTime(value: string): string {
    const minutes = Math.max(0, Math.floor((Date.now() - new Date(value).getTime()) / 60000));
    if (minutes < 1) return this.i18n.t('agora');
    if (minutes < 60) return `${minutes} min`;
    const hours = Math.floor(minutes / 60);
    if (hours < 24) return `${hours} h`;
    return `${Math.floor(hours / 24)} d`;
  }

  async markNotificationRead(notification: PriceNotification) {
    if (!notification.lida) await this.notificationsService.markRead(notification.id);
  }

  async markAllNotificationsRead() { await this.notificationsService.markAllRead(); }

  async removeNotification(event: MouseEvent, id: number) {
    event.preventDefault();
    event.stopPropagation();
    await this.notificationsService.remove(id);
  }

  async abrirPerfil() {
    this.dropdownOpen = false;
    try {
      const perfil = await this.perfisService.proprio();
      if (perfil?.handle) { await this.router.navigateByUrl(`/${perfil.handle}`); return; }
    } catch { /* O fallback cria a URL temporaria na pagina privada. */ }
    await this.router.navigateByUrl('/perfil');
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent) {
    const target = event.target as HTMLElement;
    if (!target.closest('.user-menu')) this.dropdownOpen = false;
    if (!target.closest('.notifications-menu')) this.notificationsOpen = false;
    if (!target.closest('.search-wrapper')) this.showSuggestions = false;
    if (!target.closest('.search-wrapper') && !target.closest('.search-toggle-btn')) this.fecharBusca();
  }

  logout() {
    this.dropdownOpen = false;
    this.auth.logout();
  }
}
