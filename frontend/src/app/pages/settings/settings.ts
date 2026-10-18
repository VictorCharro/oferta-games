import { ChangeDetectorRef, Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from '../../services/auth';
import { supabase } from '../../services/supabase';
import {
  PreferencesService,
  PrivacyPreferences,
  UserPreferences,
} from '../../services/preferences';
import { ConexoesSteamService, StatusSteam } from '../../services/conexoes-steam';
import { ConexoesXboxService, StatusXbox, PreviaXbox } from '../../services/conexoes-xbox';
import { PerfisService } from '../../services/perfis';
import { ContaService } from '../../services/conta';
import { STORE_FILTER_OPTIONS } from '../../services/store-brand';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';
import { Moeda } from '../../i18n/moeda';

type SettingsTab = 'conta' | 'conexoes' | 'preferencias' | 'privacidade';

@Component({
  selector: 'app-settings',
  imports: [TraduzirPipe, CommonModule, FormsModule],
  templateUrl: './settings.html',
  styleUrl: './settings.scss',
})
export class Settings implements OnInit {
  private readonly i18n = inject(Traducao);
  protected readonly moeda = inject(Moeda);
  activeTab: SettingsTab = 'conta';
  name = '';
  bio = '';
  currentPassword = '';
  newPassword = '';
  confirmPassword = '';
  preferences!: UserPreferences;
  privacy!: PrivacyPreferences;
  saving = false;
  success = '';
  error = '';
  steamStatus: StatusSteam | null = null;
  steamLoading = false;
  xboxStatus: StatusXbox | null = null;
  xboxLoading = false;
  xboxPrevia: PreviaXbox | null = null;
  profileHandle = '';
  confirmandoExclusao = false;
  textoConfirmacaoExclusao = '';
  excluindo = false;

  readonly storeOptions = STORE_FILTER_OPTIONS;

  readonly tabs: Array<{ id: SettingsTab; label: string }> = [
    { id: 'conta', label: this.i18n.t('Conta') },
    { id: 'conexoes', label: this.i18n.t('Conexões') },
    { id: 'preferencias', label: this.i18n.t('Preferências') },
    { id: 'privacidade', label: this.i18n.t('Privacidade') },
  ];

  constructor(
    public auth: AuthService,
    private preferencesService: PreferencesService,
    private steamService: ConexoesSteamService,
    private xboxService: ConexoesXboxService,
    private perfisService: PerfisService,
    private contaService: ContaService,
    private route: ActivatedRoute,
    private router: Router,
    private cdr: ChangeDetectorRef
  ) {}

  ngOnInit() {
    const metadata = this.auth.user?.user_metadata ?? {};
    this.name = metadata['name'] || this.auth.displayName;
    this.bio = metadata['bio'] || '';
    this.preferences = { ...this.preferencesService.preferences };
    this.privacy = { ...this.preferencesService.privacy };
    if (this.route.snapshot.queryParamMap.has('steam')) this.activeTab = 'conexoes';
    this.loadSteam();
    this.loadPublicProfile();
    this.handleXboxCallback();
  }

  private async handleXboxCallback() {
    const params = this.route.snapshot.queryParamMap;
    const code = params.get('code');
    const erro = params.get('xerr');
    if (!code && !erro) { this.loadXbox(); return; }
    this.activeTab = 'conexoes';
    this.router.navigate([], { queryParams: {}, replaceUrl: true });
    if (erro) {
      this.xboxService.cancelar();
      this.error = this.i18n.t('Não foi possível conectar a conta Xbox. Verifique se ela tem um perfil Xbox Live.');
      this.cdr.detectChanges();
      return;
    }
    this.xboxLoading = true;
    try {
      this.xboxPrevia = await this.xboxService.concluir(code!);
    } catch {
      this.error = this.i18n.t('Não foi possível conectar a conta Xbox.');
    }
    this.xboxLoading = false;
    await this.loadXbox();
  }

  async confirmarXbox() {
    if (!this.xboxPrevia || this.xboxLoading) return;
    this.xboxLoading = true;
    try {
      await this.xboxService.confirmar(this.xboxPrevia.confirmacao);
      this.success = this.i18n.t('Conta Xbox conectada com sucesso.');
    } catch {
      this.error = this.i18n.t('Não foi possível conectar a conta Xbox.');
    }
    this.xboxPrevia = null;
    this.xboxLoading = false;
    await this.loadXbox();
  }

  cancelarExclusao() {
    this.confirmandoExclusao = false;
    this.textoConfirmacaoExclusao = '';
  }

  async excluirConta() {
    if (this.textoConfirmacaoExclusao.trim() !== this.i18n.t('EXCLUIR') || this.excluindo) return;
    this.excluindo = true;
    this.clearMessages();
    this.cdr.detectChanges();
    try {
      await this.contaService.excluirConta();
      // Recarrega em vez de navegar: limpa todo estado em memoria (favoritos, perfil, preferencias)
      // que ainda pertencia a conta que acabou de deixar de existir.
      window.location.assign('/?conta=excluida');
    } catch {
      this.excluindo = false;
      this.error = this.i18n.t('Não foi possível excluir a conta agora. Tente de novo em instantes ou saia e entre novamente.');
      this.cdr.detectChanges();
    }
  }

  selectTab(tab: SettingsTab) {
    this.activeTab = tab;
    this.clearMessages();
  }

  async loadSteam() { try { this.steamStatus = await this.steamService.status(); } catch { this.steamStatus = null; } this.cdr.detectChanges(); }
  async connectSteam() { this.steamLoading = true; try { await this.steamService.conectar(); } catch { this.error = this.i18n.t('Não foi possível iniciar a conexão com a Steam.'); this.steamLoading = false; this.cdr.detectChanges(); } }
  async syncSteam() { this.steamLoading = true; try { await this.steamService.sincronizar(); this.success = this.i18n.t('Sincronização da biblioteca iniciada.'); } catch { this.error = this.i18n.t('Não foi possível iniciar a sincronização da Steam.'); } this.steamLoading = false; this.cdr.detectChanges(); }
  // Desconectar apaga biblioteca, horas e conquistas importadas (Steam e Xbox): pergunta antes, pra
  // um clique sem querer nao sumir com o perfil. Reconectar reimporta na proxima sincronizacao.
  private confirmarDesconexao(plataforma: string): boolean {
    return window.confirm(this.i18n.t('Desconectar {plataforma}? A biblioteca, as horas e as conquistas importadas dessa conta serão removidas do seu perfil. Se conectar de novo, elas voltam na próxima sincronização.', { plataforma }));
  }

  async disconnectSteam() { if (!this.confirmarDesconexao(this.i18n.t('a Steam'))) return; this.steamLoading = true; this.clearMessages(); try { await this.steamService.desconectar(); this.steamStatus = null; this.success = this.i18n.t('Conta Steam desconectada.'); } catch { this.error = this.i18n.t('Não foi possível desconectar a Steam.'); } this.steamLoading = false; this.cdr.detectChanges(); }

  async loadXbox() { try { this.xboxStatus = await this.xboxService.status(); } catch { this.xboxStatus = null; } this.cdr.detectChanges(); }
  async connectXbox() { this.xboxLoading = true; try { await this.xboxService.conectar(); } catch { this.error = this.i18n.t('Não foi possível iniciar a conexão com a Xbox.'); this.xboxLoading = false; this.cdr.detectChanges(); } }
  async syncXbox() { this.xboxLoading = true; this.clearMessages(); try { await this.xboxService.sincronizar(); this.success = this.i18n.t('Sincronização da biblioteca Xbox iniciada.'); } catch { this.error = this.i18n.t('Não foi possível iniciar a sincronização da Xbox.'); } this.xboxLoading = false; this.cdr.detectChanges(); }
  async disconnectXbox() { if (!this.confirmarDesconexao(this.i18n.t('o Xbox'))) return; this.xboxLoading = true; this.clearMessages(); try { await this.xboxService.desconectar(); this.xboxStatus = null; this.success = this.i18n.t('Conta Xbox desconectada.'); } catch { this.error = this.i18n.t('Não foi possível desconectar o Xbox.'); } this.xboxLoading = false; this.cdr.detectChanges(); }

  async loadPublicProfile() { try { const perfil = await this.perfisService.proprio(); if (perfil) { this.profileHandle = perfil.handle || ''; this.privacy = { publicProfile: perfil.publico, showGameHours: perfil.mostrarHoras, showAchievements: perfil.mostrarConquistas, showLibrary: perfil.mostrarBiblioteca, showFavoriteGames: perfil.mostrarFavoritos, showRecentActivity: perfil.mostrarAtividades, showCollections: perfil.mostrarColecoes }; } } catch {} this.cdr.detectChanges(); }
  async salvarPrivacidade() { try { await this.salvarPerfilPublico(); this.success = this.i18n.t('Preferências de privacidade salvas.'); this.error = ''; } catch { this.error = this.i18n.t('Defina uma URL válida e disponível para publicar o perfil.'); } this.cdr.detectChanges(); }
  perfilPublicoUrl(): string { return this.profileHandle ? `${window.location.origin}/${this.profileHandle}` : ''; }
  private async salvarPerfilPublico() { await this.perfisService.salvar({ handle: this.profileHandle, nomeExibicao: this.name.trim(), bio: this.bio.trim(), publico: this.privacy.publicProfile, mostrarHoras: this.privacy.showGameHours, mostrarConquistas: this.privacy.showAchievements, mostrarBiblioteca: this.privacy.showLibrary, mostrarFavoritos: this.privacy.showFavoriteGames, mostrarAtividades: this.privacy.showRecentActivity, mostrarColecoes: this.privacy.showCollections }); }

  async saveAccount() {
    this.clearMessages();
    const name = this.name.trim();
    if (!name) { this.error = this.i18n.t('Informe seu nome.'); return; }
    this.saving = true;
    const metadata = this.auth.user?.user_metadata ?? {};
    const { error } = await supabase.auth.updateUser({
      data: { ...metadata, name, bio: this.bio.trim() },
    });
    if (!error) await this.salvarPerfilPublico();
    this.saving = false;
    this.success = error ? '' : this.i18n.t('Informações salvas com sucesso.');
    this.error = error ? this.i18n.t('Não foi possível salvar as informações.') : '';
    this.cdr.detectChanges();
  }

  isStoreSelected(key: string): boolean {
    return this.preferences.preferredStores.includes(key);
  }

  toggleStore(key: string) {
    const selecionadas = this.preferences.preferredStores;
    this.preferences.preferredStores = selecionadas.includes(key)
      ? selecionadas.filter(s => s !== key)
      : [...selecionadas, key];
  }

  savePreferences() {
    this.preferencesService.savePreferences(this.preferences);
    this.success = this.i18n.t('Preferências salvas. Elas já serão aplicadas na home e no catálogo.');
    this.error = '';
  }

  savePrivacy() {
    this.preferencesService.savePrivacy(this.privacy);
    this.salvarPrivacidade();
  }

  async changePassword() {
    this.clearMessages();
    if (!this.currentPassword || !this.newPassword || !this.confirmPassword) {
      this.error = this.i18n.t('Preencha todos os campos.');
      return;
    }
    if (this.newPassword !== this.confirmPassword) {
      this.error = this.i18n.t('As senhas não coincidem.');
      return;
    }
    if (this.newPassword.length < 6) {
      this.error = this.i18n.t('A senha deve ter pelo menos 6 caracteres.');
      return;
    }

    this.saving = true;
    const email = this.auth.user?.email;
    const { error: authError } = await supabase.auth.signInWithPassword({
      email: email!,
      password: this.currentPassword,
    });
    if (authError) {
      this.saving = false;
      this.error = this.i18n.t('Senha atual incorreta.');
      this.cdr.detectChanges();
      return;
    }

    const { error } = await supabase.auth.updateUser({ password: this.newPassword });
    this.saving = false;
    if (error) {
      this.error = this.i18n.t('Erro ao alterar senha. Tente novamente.');
    } else {
      this.success = this.i18n.t('Senha alterada com sucesso.');
      this.currentPassword = '';
      this.newPassword = '';
      this.confirmPassword = '';
    }
    this.cdr.detectChanges();
  }

  logout() { this.auth.logout(); }

  private clearMessages() {
    this.success = '';
    this.error = '';
  }
}
