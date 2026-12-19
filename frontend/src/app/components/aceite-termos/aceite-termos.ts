import { Component, ElementRef, ViewChild, computed, inject, signal } from '@angular/core';
import { AsyncPipe, NgIf } from '@angular/common';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import { combineLatest, filter, map, startWith } from 'rxjs';
import { AuthService, CHAVE_TERMOS_VERSAO } from '../../services/auth';
import { REVISAO_TEXTOS_LEGAIS } from '../../configuracao/contato';
import { ConsentimentoService } from '../../services/consentimento';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';

/**
 * Aceite dos Termos de Uso e da Politica de Privacidade (17/12/2026). Aparece pra quem esta logado e
 * ainda nao aceitou a versao atual (REVISAO_TEXTOS_LEGAIS): no primeiro login e sempre que os textos
 * mudarem. Cobre a tela ate a pessoa marcar a caixa e continuar, ou sair da conta. Nas paginas
 * /termos e /privacidade fica escondido, pra dar pra ler antes de aceitar. Visitante sem login nao
 * ve nada (so o aviso de cookies). So no navegador: no servidor nao existe sessao.
 *
 * Ordem com o aviso de cookies: o aviso vem primeiro. Enquanto ele estiver aberto o aceite espera, pra
 * pessoa conseguir responder os dois (o aceite cobriria o aviso). Ao abrir, o foco vai pra caixa e o
 * Tab fica preso nela (aria-modal sozinho nao prende o foco).
 */
@Component({
  selector: 'app-aceite-termos',
  standalone: true,
  imports: [NgIf, AsyncPipe, RouterLink, TraduzirPipe],
  templateUrl: './aceite-termos.html',
  styleUrl: './aceite-termos.scss',
})
export class AceiteTermos {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly i18n = inject(Traducao);
  private readonly consentimento = inject(ConsentimentoService);
  readonly versao = REVISAO_TEXTOS_LEGAIS;
  readonly marcado = signal(false);
  readonly salvando = signal(false);
  readonly erro = signal('');

  /** Pagina de leitura dos textos legais aberta: o aceite espera ela fechar. */
  private readonly lendoTextos$ = this.router.events.pipe(
    filter((e): e is NavigationEnd => e instanceof NavigationEnd),
    map(e => e.urlAfterRedirects),
    startWith(this.router.url),
    map(url => /^\/(en\/)?(termos|privacidade)(\?|#|$)/.test(url)),
  );

  /**
   * null = nao mostra; 'novo' = nunca aceitou; 'mudou' = aceitou uma versao anterior. Observavel (e
   * nao getter) porque o app e zoneless: a troca de usuario no AuthService nao redesenha sozinha.
   */
  /** Aviso de cookies por responder (primeira visita) ou reaberto pelo rodape. */
  readonly cookiesPendentes = computed(() => this.consentimento.avisoAberto() || this.consentimento.escolha() === null);

  readonly situacao$ = combineLatest([this.auth.user$, this.auth.sessaoResolvida$, this.lendoTextos$]).pipe(
    map(([usuario, resolvida, lendo]) => {
      if (!resolvida || !usuario || lendo) return null;
      const aceita = usuario.user_metadata?.[CHAVE_TERMOS_VERSAO] ?? '';
      if (aceita === this.versao) return null;
      return aceita ? 'mudou' : 'novo';
    }),
  );

  /** Foca a caixa assim que ela entra na tela (o ngIf cria o elemento depois da sessao resolver). */
  @ViewChild('dialogo') set dialogo(el: ElementRef<HTMLElement> | undefined) {
    this.caixa = el?.nativeElement;
    this.caixa?.focus();
  }
  private caixa?: HTMLElement;

  /** Tab e Shift+Tab giram entre os controles da caixa: o resto da pagina fica inalcancavel. */
  prenderTab(evento: Event, voltando: boolean) {
    const caixa = this.caixa;
    if (!caixa) return;
    const itens = Array.from(caixa.querySelectorAll<HTMLElement>('a[href], button:not([disabled]), input:not([disabled])'));
    if (!itens.length) return;
    const primeiro = itens[0];
    const ultimo = itens[itens.length - 1];
    const ativo = document.activeElement;
    if (voltando && (ativo === primeiro || ativo === caixa)) {
      evento.preventDefault();
      ultimo.focus();
    } else if (!voltando && ativo === ultimo) {
      evento.preventDefault();
      primeiro.focus();
    }
  }

  async aceitar() {
    if (!this.marcado() || this.salvando()) return;
    this.salvando.set(true);
    this.erro.set('');
    const erro = await this.auth.aceitarTermos(this.versao);
    this.salvando.set(false);
    if (erro) this.erro.set(this.i18n.t('Não foi possível salvar agora. Tente de novo em instantes.'));
    else {
      this.marcado.set(false);
      // Depois de aceitar, leva pra home: ficar na tela do login deixava a pessoa sem saber o que fazer.
      void this.router.navigate(['/']);
    }
  }

  sair() {
    this.auth.logout();
  }
}
