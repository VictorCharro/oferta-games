import { Component, afterNextRender, inject } from '@angular/core';
import { NgIf } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ConsentimentoService } from '../../services/consentimento';
import { TraduzirPipe } from '../../i18n/traducao';

/**
 * Aviso de cookies (17/12/2026). Aparece na primeira visita e quando a pessoa pede pelo rodape. Os
 * dois botoes tem o mesmo peso visual: recusar tem de ser tao facil quanto aceitar (LGPD, art. 8º).
 * So existe no navegador; o HTML do servidor nunca o traz (ver ConsentimentoService).
 */
@Component({
  selector: 'app-aviso-cookies',
  standalone: true,
  imports: [NgIf, RouterLink, TraduzirPipe],
  templateUrl: './aviso-cookies.html',
  styleUrl: './aviso-cookies.scss',
})
export class AvisoCookies {
  readonly consentimento = inject(ConsentimentoService);

  constructor() {
    afterNextRender(() => this.consentimento.mostrarSePreciso());
  }
}
