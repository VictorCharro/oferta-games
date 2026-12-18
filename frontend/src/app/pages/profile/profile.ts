import { Component, ChangeDetectorRef, OnDestroy, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { Router } from '@angular/router';
import { AuthService, CHAVE_NOME_PERSONALIZADO } from '../../services/auth';
import { supabase } from '../../services/supabase';
import { FavoriteGame, FavoritesService } from '../../services/favorites';
import { Subscription } from 'rxjs';
import { ConexoesSteamService, JogoBibliotecaSteam, StatusSteam } from '../../services/conexoes-steam';
import { PerfisService } from '../../services/perfis';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

@Component({
  selector: 'app-profile',
  imports: [TraduzirPipe, CommonModule, FormsModule, RouterModule],
  templateUrl: './profile.html',
  styleUrl: './profile.scss',
})
export class Profile implements OnInit, OnDestroy {
  private readonly i18n = inject(Traducao);
  private readonly moeda = inject(Moeda);
  name = '';
  email = '';
  bio = '';
  bioDraft = '';
  editingBio = false;
  avatarUrl = '';
  saving = false;
  savingBio = false;
  success = '';
  error = '';
  activeTab: 'resumo' | 'jogosFavoritos' | 'biblioteca' = 'resumo';
  favorites: FavoriteGame[] = [];
  platformHours: Array<{ name: string; logo: string; hours: string }> = [];
  steamStatus: StatusSteam | null = null;
  libraryGames: JogoBibliotecaSteam[] = [];
  publicProfileUrl = '';
  private favoritesSub?: Subscription;

  constructor(
    public auth: AuthService,
    private favoritesService: FavoritesService,
    private steamService: ConexoesSteamService,
    private perfisService: PerfisService,
    private router: Router,
    private cdr: ChangeDetectorRef
  ) {
    this.name = auth.displayName;
    this.email = auth.user?.email ?? '';
    this.bio = auth.user?.user_metadata?.['bio'] || '';
    this.bioDraft = this.bio;
    this.avatarUrl = auth.avatarUrl;
  }

  async ngOnInit() {
    this.favoritesSub = this.favoritesService.list$.subscribe(list => {
      this.favorites = list;
      this.cdr.detectChanges();
    });
    this.favoritesSub.add(this.auth.avatar$.subscribe(avatarUrl => {
      this.avatarUrl = avatarUrl;
      this.cdr.detectChanges();
    }));
    this.favoritesService.load();
    if (await this.redirecionarParaPerfilCanonico()) return;
    this.loadSteam();
    this.loadPublicProfile();
  }

  private async redirecionarParaPerfilCanonico(): Promise<boolean> {
    try {
      let profile = await this.perfisService.proprio();
      if (!profile?.handle) {
        const base = this.auth.displayName.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '') || 'jogador';
        const handle = `${base}-${this.auth.user?.id.slice(0, 4) || 'user'}`;
        await this.perfisService.salvar({ handle, nomeExibicao: this.auth.displayName, bio: this.bio, publico: true, mostrarHoras: true, mostrarConquistas: true, mostrarBiblioteca: true, mostrarFavoritos: true, mostrarAtividades: true, mostrarColecoes: true });
        profile = await this.perfisService.proprio();
      }
      if (profile?.handle) { await this.router.navigateByUrl(`/${profile.handle}`, { replaceUrl: true }); return true; }
    } catch { /* Mantem /perfil como fallback caso a configuracao ainda nao exista. */ }
    return false;
  }

  async loadSteam() {
    try {
      this.steamStatus = await this.steamService.status();
      if (this.steamStatus.conectada) {
        this.platformHours = [{ name: 'Steam', logo: 'store-logos/steam.svg', hours: this.formatHours(this.steamStatus.totalMinutos) }];
        this.libraryGames = await this.steamService.biblioteca();
      }
    } catch { this.steamStatus = null; }
    this.cdr.detectChanges();
  }

  async loadPublicProfile() {
    try {
      const profile = await this.perfisService.proprio();
      this.publicProfileUrl = profile?.publico && profile.handle ? `${window.location.origin}/${profile.handle}` : '';
    } catch { this.publicProfileUrl = ''; }
    this.cdr.detectChanges();
  }

  async copyPublicProfileUrl() {
    if (!this.publicProfileUrl) return;
    try {
      await navigator.clipboard.writeText(this.publicProfileUrl);
      this.success = this.i18n.t('Link do perfil copiado.');
    } catch {
      this.error = this.i18n.t('Não foi possível copiar o link.');
    }
    this.cdr.detectChanges();
  }

  formatHours(minutes: number): string { return `${Math.floor(minutes / 60)}h ${minutes % 60}m`; }

  steamIcon(game: JogoBibliotecaSteam): string { return game.iconeHash ? `https://media.steampowered.com/steamcommunity/public/images/apps/${game.appId}/${game.iconeHash}.jpg` : 'store-logos/steam.svg'; }

  ngOnDestroy() {
    this.favoritesSub?.unsubscribe();
  }

  get initial(): string {
    return (this.auth.displayName || this.name || 'U').charAt(0).toUpperCase();
  }

  get bioLabel(): string {
    return this.bio || this.i18n.t('Adicionar uma bio');
  }

  get latestMonitoredGames(): FavoriteGame[] {
    return this.favorites.slice(0, 3);
  }

  get monitoredCount(): number {
    return this.favorites.length;
  }

  get activityItems(): Array<{ icon: string; title: string; time: string; tone: string }> {
    const items = this.latestMonitoredGames.map((game, index) => ({
      icon: 'jogos-monitorados-modo-escuro.png',
      title: this.i18n.t('Adicionou {jogo} aos jogos monitorados', { jogo: game.title }),
      time: index === 0 ? this.i18n.t('recentemente') : this.i18n.t('monitorado'),
      tone: 'favorite',
    }));

    if (items.length) return items;

    return [
      {
        icon: 'jogos-monitorados-modo-escuro.png',
        title: this.i18n.t('Seus jogos monitorados aparecerão aqui'),
        time: this.i18n.t('comece pelo catálogo'),
        tone: 'muted',
      },
    ];
  }

  async save() {
    this.saving = true; this.success = ''; this.error = '';
    const nome = this.name.trim();
    const { error } = await supabase.auth.updateUser({ data: { name: nome, [CHAVE_NOME_PERSONALIZADO]: nome } });
    // Igual a Configuracoes: o nome do perfil publico acompanha, mantendo o resto do perfil como esta.
    if (!error) await this.atualizarNomePublico(nome);
    this.saving = false;
    if (error) { this.error = this.i18n.t('Erro ao salvar. Tente novamente.'); }
    else { this.success = this.i18n.t('Perfil atualizado com sucesso!'); }
    this.cdr.detectChanges();
  }

  /** Muda so o nome publico; handle e privacidade seguem os atuais. Sem perfil com handle, nao cria nada. */
  async atualizarNomePublico(nome: string) {
    try {
      const p = await this.perfisService.proprio();
      if (!p?.handle || p.nomeExibicao === nome) return;
      await this.perfisService.salvar({
        handle: p.handle, nomeExibicao: nome, bio: p.bio ?? '', publico: p.publico, mostrarHoras: p.mostrarHoras,
        mostrarConquistas: p.mostrarConquistas, mostrarBiblioteca: p.mostrarBiblioteca, mostrarFavoritos: p.mostrarFavoritos,
        mostrarAtividades: p.mostrarAtividades, mostrarColecoes: p.mostrarColecoes,
      });
    } catch { /* o nome da conta ja foi salvo; o publico acompanha na proxima edicao */ }
  }

  editBio() {
    this.bioDraft = this.bio;
    this.editingBio = true;
  }

  cancelBio() {
    this.bioDraft = this.bio;
    this.editingBio = false;
  }

  async saveBio() {
    const nextBio = this.bioDraft.trim();
    this.savingBio = true;
    this.success = '';
    this.error = '';

    const currentMetadata = this.auth.user?.user_metadata ?? {};
    const { error } = await supabase.auth.updateUser({
      data: { ...currentMetadata, bio: nextBio },
    });

    this.savingBio = false;
    if (error) {
      this.error = this.i18n.t('Erro ao salvar a bio. Tente novamente.');
    } else {
      this.bio = nextBio;
      this.bioDraft = nextBio;
      this.editingBio = false;
      this.success = this.i18n.t('Bio atualizada com sucesso!');
    }
    this.cdr.detectChanges();
  }

  onAvatarSelected(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;

    if (!file.type.startsWith('image/')) {
      this.error = this.i18n.t('Selecione um arquivo de imagem.');
      input.value = '';
      return;
    }

    const reader = new FileReader();
    reader.onload = () => {
      this.avatarUrl = String(reader.result || '');
      this.auth.updateAvatar(this.avatarUrl);
      this.success = '';
      this.error = '';
      input.value = '';
      this.cdr.detectChanges();
    };
    reader.readAsDataURL(file);
  }

  formatPrice(price: number | string | null | undefined): string {
    const n = Number(price);
    if (price == null || isNaN(n)) return this.i18n.t('Preço indisponível');
    return this.moeda.formatar(n);
  }
}
