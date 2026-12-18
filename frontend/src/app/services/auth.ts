import { Injectable, PLATFORM_ID, inject } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Router } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { supabase } from './supabase';
import type { User, Session } from '@supabase/supabase-js';
import { PerfisService } from './perfis';

/**
 * Trava antiga da recuperacao de senha. O login por e-mail e senha saiu em 17/12/2026 (so Google e
 * Discord, pra nao guardar senha de ninguem); a chave so e apagada de quem ainda a tenha no navegador.
 */
const CHAVE_RECUPERACAO_ANTIGA = 'oferta-games-recuperacao-pendente';

/** Provedores de login aceitos. Cadastro por e-mail e senha foi desligado em 17/12/2026 (LGPD). */
export type ProvedorLogin = 'google' | 'discord';

/**
 * Chave da foto enviada pelo usuario no user_metadata do Supabase. NAO pode ser `avatar_url`: a cada
 * login por Google/Discord o Supabase regrava os campos do provedor (avatar_url, name, picture...)
 * no user_metadata, e a foto personalizada voltava a ser a do Google (bug relatado em 26/09/2026).
 */
export const CHAVE_AVATAR_PERSONALIZADO = 'avatar_personalizado';

/**
 * Nome (apelido) editado pelo usuario, no user_metadata. Mesma razao do avatar: o login por
 * Google/Discord regrava `name` com o nome do provedor (ex.: "fulano#0" no Discord) e o nome editado
 * voltava ao original a cada entrada (bug relatado em 17/12/2026). O nome mostrado e este primeiro,
 * com `name` do provedor so como reserva.
 */
export const CHAVE_NOME_PERSONALIZADO = 'nome_personalizado';

/**
 * Aceite dos Termos e da Politica (17/12/2026): versao aceita (a data de REVISAO_TEXTOS_LEGAIS) e
 * quando, no user_metadata do Supabase. Sem tabela nova: so data e versao, nada alem disso.
 */
export const CHAVE_TERMOS_VERSAO = 'termos_aceitos_versao';
export const CHAVE_TERMOS_EM = 'termos_aceitos_em';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private _user = new BehaviorSubject<User | null>(null);
  private _avatar = new BehaviorSubject<string>('');
  private readonly perfis = inject(PerfisService);
  private readonly noNavegador = isPlatformBrowser(inject(PLATFORM_ID));
  /** Usuarios cuja foto ja foi conferida no perfil nesta visita (getSession e onAuthStateChange chamam os dois). */
  private readonly avatarConferido = new Set<string>();
  private readonly nomeConferido = new Set<string>();
  private readonly sessaoInicial: Promise<void>;
  user$ = this._user.asObservable();
  avatar$ = this._avatar.asObservable();

  /**
   * Se a sessão inicial já foi consultada.
   *
   * `isLoggedIn` sozinho não distingue "deslogado" de "ainda não sei" — `_user` começa `null` e o
   * `getSession()` é assíncrono. Quem monta interface a partir do estado de login precisa checar
   * isto antes, senão mostra a versão de visitante por um instante para quem está logado.
   *
   * <b>Fica `false` para sempre no servidor</b>, mesmo depois do `getSession()` responder: a sessão
   * mora no browser do visitante, então o que o servidor obtém é sempre "deslogado" — uma resposta
   * que ele não tem como saber se é verdade. Marcá-la como resolvida faria o SSR renderizar
   * "Entrar / Criar conta" no HTML de todo mundo, que é exatamente a piscada que isto evita.
   */
  private _sessaoResolvida = new BehaviorSubject<boolean>(false);
  sessaoResolvida$ = this._sessaoResolvida.asObservable();
  get sessaoResolvida(): boolean { return this._sessaoResolvida.value; }

  constructor(private router: Router) {
    // Carrega sessão existente
    this.sessaoInicial = supabase.auth.getSession().then(({ data }) => {
      this._user.next(data.session?.user ?? null);
      this.loadAvatar(data.session?.user ?? null);
      if (typeof window !== 'undefined') this._sessaoResolvida.next(true);
    });

    // Escuta mudanças de sessão. SO NO NAVEGADOR: o cliente do Supabase e um so pro processo inteiro
    // e este servico e recriado a cada pagina que o servidor renderiza. Um ouvinte registrado la
    // nunca saia e segurava o app inteiro daquela requisicao, ate o servidor cair por falta de
    // memoria (25/11/2026). No servidor nao existe sessao, entao nao ha o que ouvir.
    if (this.noNavegador) this.ouvirSessao();

    if (this.noNavegador) {
      try { localStorage.removeItem(CHAVE_RECUPERACAO_ANTIGA); } catch { /* storage bloqueado */ }
    }
  }

  private ouvirSessao() {
    supabase.auth.onAuthStateChange((event, session) => {
      this._user.next(session?.user ?? null);
      this.loadAvatar(session?.user ?? null);
      if (event === 'SIGNED_OUT') {
        // Nao reutilizar uma tentativa Xbox iniciada antes do logout, mesmo ao entrar na mesma conta.
        try { if (typeof window !== 'undefined') sessionStorage.removeItem('oferta-games-xbox-tentativa'); } catch { /* storage indisponivel */ }
      }
    });
  }

  get user(): User | null { return this._user.value; }
  get avatarUrl(): string { return this._avatar.value; }
  get isLoggedIn(): boolean { return this._user.value !== null; }

  async aguardarSessaoInicial() {
    await this.sessaoInicial;
  }

  get displayName(): string {
    const u = this._user.value;
    if (!u) return '';
    const m = u.user_metadata ?? {};
    return m[CHAVE_NOME_PERSONALIZADO] || m['name'] || u.email?.split('@')[0] || 'Usuário';
  }

  // destino: caminho interno ja validado (ver destinoSeguro em login.ts). Se ele nao estiver na
  // lista de URLs permitidas do Supabase, o Supabase volta pra raiz — nunca pra fora do site.
  async entrarCom(provedor: ProvedorLogin, destino = '/') {
    await supabase.auth.signInWithOAuth({
      provider: provedor,
      options: { redirectTo: window.location.origin + destino }
    });
  }

  /** Versao dos Termos que a pessoa logada aceitou ('' se nunca aceitou). */
  get versaoTermosAceita(): string {
    return this._user.value?.user_metadata?.[CHAVE_TERMOS_VERSAO] ?? '';
  }

  /** Grava o aceite dos Termos e da Politica nesta versao. Devolve a mensagem de erro, ou null. */
  async aceitarTermos(versao: string): Promise<string | null> {
    const { data, error } = await supabase.auth.updateUser({
      data: { [CHAVE_TERMOS_VERSAO]: versao, [CHAVE_TERMOS_EM]: new Date().toISOString() },
    });
    if (!error && data.user) this._user.next(data.user);
    return error?.message ?? null;
  }

  /** Provedores ligados a conta (ex.: ['google'] ou ['discord', 'google']). */
  get provedores(): string[] {
    const lista = this._user.value?.app_metadata?.['providers'];
    return Array.isArray(lista) ? lista : [];
  }

  async logout() {
    await supabase.auth.signOut();
    this.router.navigate(['/']);
  }

  updateAvatar(value: string) {
    const userId = this.user?.id;
    if (!userId) return;
    localStorage.setItem(`oferta-games-avatar-${userId}`, value);
    this._avatar.next(value);
  }

  /** Foto personalizada primeiro; a do provedor (Google/Discord) so quando a pessoa nunca enviou uma. */
  private loadAvatar(user: User | null) {
    if (!user) { this._avatar.next(''); return; }
    const metadata = user.user_metadata ?? {};
    const personalizado = metadata[CHAVE_AVATAR_PERSONALIZADO];
    this._avatar.next(personalizado || metadata['avatar_url'] || this.avatarLocal(user.id) || '');
    if (!personalizado) void this.recuperarAvatarPersonalizado(user);
    if (!metadata[CHAVE_NOME_PERSONALIZADO]) void this.recuperarNomePersonalizado(user);
  }

  /**
   * Conserta quem editou o nome ANTES da chave propria existir: ele so ficou em `name`, que o login
   * ja sobrescreveu. A copia que sobrou esta no perfil (profiles.nome_exibicao, que o login nao toca).
   * Se for diferente do `name` atual, volta pra tela e e gravada na chave nova; uma vez por conta.
   */
  private async recuperarNomePersonalizado(user: User) {
    if (typeof window === 'undefined' || this.nomeConferido.has(user.id)) return;
    this.nomeConferido.add(user.id);
    const marcador = `oferta-games-nome-conferido-${user.id}`;
    try { if (localStorage.getItem(marcador)) return; } catch { /* storage bloqueado: confere mesmo assim */ }
    try {
      const nome = (await this.perfis.proprio())?.nomeExibicao?.trim();
      if (nome && nome !== (user.user_metadata?.['name'] ?? '')) {
        const { data, error } = await supabase.auth.updateUser({ data: { [CHAVE_NOME_PERSONALIZADO]: nome } });
        if (!error && data.user && this._user.value?.id === user.id) this._user.next(data.user);
      } else {
        try { localStorage.setItem(marcador, '1'); } catch { /* so pergunta de novo na proxima visita */ }
      }
    } catch { /* backend fora: fica o nome do provedor e tenta de novo na proxima visita */ }
  }

  private avatarLocal(userId: string): string | null {
    if (typeof window === 'undefined') return null;
    try { return localStorage.getItem(`oferta-games-avatar-${userId}`); } catch { return null; }
  }

  /**
   * Conserta quem trocou a foto ANTES da chave propria existir: essa foto so ficou em
   * `avatar_url`, que o login pelo Google ja sobrescreveu. A copia que sobrou esta no perfil
   * (profiles.avatar_url, que o login nao toca). Se ela for do nosso bucket, volta pra tela e e
   * gravada na chave nova, entao isto roda uma vez por conta. Sem foto enviada, marca no navegador
   * pra nao perguntar ao backend a cada visita.
   */
  private async recuperarAvatarPersonalizado(user: User) {
    if (typeof window === 'undefined' || this.avatarConferido.has(user.id)) return;
    this.avatarConferido.add(user.id);
    const marcador = `oferta-games-avatar-conferido-${user.id}`;
    try { if (localStorage.getItem(marcador)) return; } catch { /* storage bloqueado: confere mesmo assim */ }
    try {
      const url = (await this.perfis.proprio())?.avatarUrl;
      if (url && url.includes(`/avatars/${user.id}/`)) {
        if (this._user.value?.id === user.id) this._avatar.next(url);
        await supabase.auth.updateUser({ data: { [CHAVE_AVATAR_PERSONALIZADO]: url } });
      } else {
        try { localStorage.setItem(marcador, '1'); } catch { /* sem marcador: so pergunta de novo na proxima visita */ }
      }
    } catch { /* backend fora: fica a foto do provedor e tenta de novo na proxima visita */ }
  }
}
