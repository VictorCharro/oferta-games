import { ChangeDetectorRef, Component, OnDestroy, OnInit } from '@angular/core';
import { Subscription } from 'rxjs';
import { FavoritesService } from '../../services/favorites';

/**
 * Navegacao principal na barra de topo (21/10/2026), no lugar da lista do menu lateral. So aparece
 * no computador; no celular o menu continua sendo a gaveta (Sidebar), aberta pelo hamburguer.
 */
@Component({
  selector: 'app-menu-principal',
  standalone: false,
  templateUrl: './menu-principal.html',
  styleUrl: './menu-principal.scss',
})
export class MenuPrincipal implements OnInit, OnDestroy {
  /**
   * Liga por um instante quando um jogo novo entra nos monitorados, pra o item do menu dar um
   * destaque e mostrar pra onde o jogo foi (mesmo comportamento que ja existia no menu lateral).
   */
  destacarMonitorados = false;
  private sub?: Subscription;
  private timer?: ReturnType<typeof setTimeout>;

  constructor(private favoritesService: FavoritesService, private cdr: ChangeDetectorRef) {}

  ngOnInit() {
    this.sub = this.favoritesService.adicionado$.subscribe(() => {
      clearTimeout(this.timer);
      // Desliga e religa no quadro seguinte: dois jogos seguidos reiniciam a animacao.
      this.destacarMonitorados = false;
      this.cdr.markForCheck();
      requestAnimationFrame(() => {
        this.destacarMonitorados = true;
        this.cdr.markForCheck();
        this.timer = setTimeout(() => { this.destacarMonitorados = false; this.cdr.markForCheck(); }, 1200);
      });
    });
  }

  ngOnDestroy() {
    this.sub?.unsubscribe();
    clearTimeout(this.timer);
  }
}
