import { Component, afterNextRender, inject } from '@angular/core';
import { NgIf } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ConsentimentoService, EscolhaConsentimento } from '../../services/consentimento';
import { TraduzirPipe } from '../../i18n/traducao';

/**
 * Aviso de cookies (17/12/2026). Aparece na primeira visita e quando a pessoa pede pelo rodape.
 * Recusar, Personalizar e Aceitar todos tem o mesmo peso visual: recusar tem de ser tao facil quanto
 * aceitar (LGPD, art. 8º). Personalizar mostra as categorias: essenciais sempre ligados, estatisticas
 * opcional.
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
  personalizando = false;
  /** Caixa "Estatísticas" do Personalizar; comeca como a escolha atual (desligada se nunca aceitou). */
  estatisticas = false;

  constructor() {
    afterNextRender(() => this.consentimento.mostrarSePreciso());
  }

  abrirPersonalizar() {
    this.estatisticas = this.consentimento.escolha() === 'todos';
    this.personalizando = true;
  }

  salvarPersonalizado() {
    this.escolher(this.estatisticas ? 'todos' : 'essenciais');
  }

  /** Recusar ("essenciais"), Aceitar todos ou Salvar escolhas. Fecha o Personalizar pra proxima vez. */
  escolher(escolha: EscolhaConsentimento) {
    this.personalizando = false;
    this.consentimento.escolher(escolha);
  }
}
