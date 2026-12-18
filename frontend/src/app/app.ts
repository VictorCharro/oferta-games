import { Component, ViewContainerRef, afterNextRender, inject } from '@angular/core';
import { Router, NavigationEnd, NavigationError } from '@angular/router';
import { PrimeiraPintura } from './services/primeira-pintura';
import { ehChunkDesatualizado, recarregarNaVersaoNova } from './configuracao/versao-nova';
import { Moeda } from './i18n/moeda';

@Component({
  selector: 'app-root',
  templateUrl: './app.html',
  standalone: false,
  styleUrl: './app.scss'
})
export class App {
  showShell = true;
  private readonly vcr = inject(ViewContainerRef);

  // PrimeiraPintura injetado aqui so pra nascer junto com a aplicacao (ver o servico).
  constructor(private router: Router, _pintura: PrimeiraPintura, moeda: Moeda) {
    // Moeda escolhida no seletor (salva no navegador) entra depois da pagina do servidor assentar.
    moeda.aplicarPreferenciaSalva();
    afterNextRender(() => this.carregarAvisosLegais());
    this.router.events.subscribe(e => {
      if (e instanceof NavigationEnd) {
        const noShell = ['/login'];
        this.showShell = !noShell.some(p => e.urlAfterRedirects.startsWith(p));
      }
      // Aba aberta de antes de um deploy pedindo chunk que nao existe mais: recarrega ja no
      // destino, que vem com a versao nova (ver configuracao/versao-nova.ts). So no navegador.
      if (e instanceof NavigationError && typeof window !== 'undefined' && ehChunkDesatualizado(e.error)) {
        recarregarNaVersaoNova(e.url);
      }
    });
  }

  /**
   * Aviso de cookies (LGPD) e aceite dos Termos so existem no navegador e nao precisam estar no
   * bundle inicial: o codigo vem em chunk proprio, quando o navegador esta livre (ou em 3 s), e os
   * dois entram na tela depois da pagina. Assim nao disputam banda e pintura com o conteudo.
   */
  private carregarAvisosLegais() {
    const carregar = async () => {
      const [{ AvisoCookies }, { AceiteTermos }] = await Promise.all([
        import('./components/aviso-cookies/aviso-cookies'),
        import('./components/aceite-termos/aceite-termos'),
      ]);
      this.vcr.createComponent(AvisoCookies);
      this.vcr.createComponent(AceiteTermos);
    };
    if (typeof requestIdleCallback === 'function') requestIdleCallback(() => void carregar(), { timeout: 3000 });
    else setTimeout(() => void carregar(), 1);
  }
}
