import { CommonModule } from '@angular/common';
import { ChangeDetectorRef, Component, Input, OnDestroy, OnInit, inject } from '@angular/core';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { AuthService } from '../../services/auth';
import { AvisosService } from '../../services/avisos';
import { FavoritesService } from '../../services/favorites';
import type { GameSummary } from '../../services/game';
import { irParaLogin } from '../../services/ir-para-login';
import { mensagemMeta } from '../../services/mensagem-monitoramento';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';

/**
 * Botao de monitorar solto, pra listas que nao usam o card (placar de Mais Vendidos, 25/11/2026).
 * Mesmo comportamento do GameCard: so confirma depois do servidor, pede login a quem nao entrou e
 * avisa o que mudou.
 */
@Component({
  selector: 'app-botao-monitorar',
  imports: [CommonModule, TraduzirPipe],
  template: `
    <button type="button" class="monitorar" [class.ativo]="monitorando" [class.salvando]="salvando"
      [attr.aria-pressed]="monitorando" [attr.aria-busy]="salvando"
      [attr.aria-label]="(monitorando ? 'Remover dos jogos monitorados' : 'Adicionar aos jogos monitorados') | t"
      [title]="(monitorando ? 'Remover dos jogos monitorados' : 'Adicionar aos jogos monitorados') | t"
      (click)="alternar($event)">
      <img src="jogos-monitorados-modo-escuro.png" alt="" />
    </button>
  `,
  styles: [`
    .monitorar {
      display: inline-flex; align-items: center; justify-content: center;
      width: 40px; height: 40px; flex-shrink: 0;
      border: 1px solid var(--border-color); border-radius: var(--border-radius-sm);
      background: transparent; cursor: pointer;
      transition: background var(--dur-rapido), border-color var(--dur-rapido);
    }
    .monitorar:hover { border-color: var(--color-action); }
    .monitorar.ativo { background: rgba(41, 168, 224, 0.22); border-color: var(--color-action); }
    .monitorar.salvando { opacity: 0.55; }
    .monitorar img { width: 20px; height: 20px; object-fit: contain; opacity: 0.75; }
    .monitorar.ativo img { opacity: 1; }
    @media (pointer: coarse) { .monitorar { width: 44px; height: 44px; } }
  `],
})
export class BotaoMonitorar implements OnInit, OnDestroy {
  private readonly i18n = inject(Traducao);
  private readonly favoritos = inject(FavoritesService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly avisos = inject(AvisosService);
  private readonly cdr = inject(ChangeDetectorRef);
  private inscricao?: Subscription;
  salvando = false;

  @Input({ required: true }) jogo!: GameSummary;

  ngOnInit() {
    this.inscricao = this.favoritos.slugs$.subscribe(() => this.cdr.detectChanges());
  }

  ngOnDestroy() {
    this.inscricao?.unsubscribe();
  }

  get monitorando(): boolean {
    return this.favoritos.isFavorited(this.jogo?.slug);
  }

  async alternar(evento: Event) {
    evento.preventDefault();
    evento.stopPropagation();
    if (!this.auth.isLoggedIn) {
      irParaLogin(this.router, 'monitorar este jogo');
      return;
    }
    if (this.salvando) return;
    const estava = this.monitorando;
    this.salvando = true;
    this.cdr.markForCheck();
    try {
      await this.favoritos.toggle(this.jogo);
      if (estava) this.avisos.info(this.i18n.t('{titulo} não está mais sendo monitorado.', { titulo: this.jogo.title }));
      else this.avisos.sucesso(mensagemMeta(this.jogo.title, false, null, this.i18n.t));
    } catch {
      this.avisos.erro(this.i18n.t('Não foi possível alterar o monitoramento. Tente novamente.'));
    } finally {
      this.salvando = false;
      this.cdr.detectChanges();
    }
  }
}
