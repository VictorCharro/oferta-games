import { ChangeDetectorRef, Component, ElementRef, HostListener, OnDestroy, PLATFORM_ID, afterNextRender, inject } from '@angular/core';
import { NgIf, isPlatformBrowser } from '@angular/common';
import { Router } from '@angular/router';
import { Traducao, TraduzirPipe } from '../../i18n/traducao';
import { Idioma, PREFIXO_INGLES } from '../../i18n/idioma';
import { Moeda, Regiao } from '../../i18n/moeda';

const CHAVE_PREFERENCIA = 'oferta-games-idioma';
/** Tempo ate a sugestao de idioma aparecer: depois da pagina assentar, nao no meio do carregamento. */
const ATRASO_SUGESTAO_MS = 1500;

/**
 * Bandeirinha no topo (16/10/2026), no lugar do antigo botao de tema: mostra a regiao atual e abre
 * Idioma e Moeda.
 *
 * <p>Trocar o idioma recarrega a MESMA pagina no outro prefixo ("/catalogo" <-> "/en/catalogo"): o
 * idioma vem da URL (ver i18n/idioma.ts) e nunca muda com o app rodando.
 *
 * <p>Nao redireciona sozinho pela localizacao: o Google rastreia de IP dos EUA com navegador em
 * ingles, e redirecionar tiraria o portugues do indice. No lugar, quem tem o navegador em outro
 * idioma ve uma sugestao discreta UMA vez; qualquer escolha (aceitar, recusar, usar o seletor) fica
 * salva e ela nao volta.
 *
 * <p>Moeda (17/10/2026): real (precos do Brasil) ou dolar (precos dos EUA, os de verdade de la, nao
 * conversao). O padrao segue o idioma; trocar so recarrega os dados da pagina (ver i18n/moeda.ts).
 */
@Component({
  selector: 'app-seletor-regiao',
  standalone: true,
  imports: [NgIf, TraduzirPipe],
  templateUrl: './seletor-regiao.html',
  styleUrl: './seletor-regiao.scss',
})
export class SeletorRegiao implements OnDestroy {
  private readonly i18n = inject(Traducao);
  private readonly router = inject(Router);
  private readonly el = inject(ElementRef<HTMLElement>);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly noNavegador = isPlatformBrowser(inject(PLATFORM_ID));
  readonly moeda = inject(Moeda);

  readonly idioma: Idioma = this.i18n.idioma;
  aberto = false;
  /** Idioma sugerido pelo navegador da pessoa, quando difere do da pagina e ela nunca escolheu. */
  sugestao: Idioma | null = null;
  private timerSugestao?: ReturnType<typeof setTimeout>;

  constructor() {
    afterNextRender(() => {
      const sugerido = this.idiomaSugerido();
      if (!sugerido) return;
      this.timerSugestao = setTimeout(() => {
        this.sugestao = sugerido;
        this.cdr.markForCheck();
      }, ATRASO_SUGESTAO_MS);
    });
  }

  get bandeira(): string {
    return this.idioma === 'en' ? 'bandeiras/us.svg' : 'bandeiras/br.svg';
  }

  alternar(evento: Event) {
    evento.stopPropagation();
    this.aberto = !this.aberto;
    this.sugestao = null;
  }

  escolherIdioma(idioma: Idioma) {
    this.salvarPreferencia(idioma);
    this.aberto = false;
    this.sugestao = null;
    if (idioma === this.idioma) return;
    // O idioma novo vem com a moeda dele (real/dolar), nao com a escolhida no outro.
    this.moeda.esquecerPreferencia();
    location.assign(this.urlNoIdioma(idioma));
  }

  escolherMoeda(regiao: Regiao) {
    this.aberto = false;
    void this.moeda.trocar(regiao);
  }

  recusarSugestao() {
    this.salvarPreferencia(this.idioma);
    this.sugestao = null;
  }

  /** Mesmo caminho (com busca e #) no outro prefixo. router.url ja vem sem o prefixo (APP_BASE_HREF). */
  urlNoIdioma(idioma: Idioma): string {
    const caminho = this.router.url || '/';
    if (idioma === 'pt') return caminho;
    return PREFIXO_INGLES + (caminho === '/' ? '' : caminho);
  }

  @HostListener('document:click', ['$event'])
  fecharAoClicarFora(evento: Event) {
    if (this.aberto && !this.el.nativeElement.contains(evento.target as Node)) this.aberto = false;
  }

  @HostListener('document:keydown.escape')
  fecharNoEsc() {
    this.aberto = false;
  }

  ngOnDestroy() {
    if (this.timerSugestao) clearTimeout(this.timerSugestao);
  }

  private idiomaSugerido(): Idioma | null {
    if (!this.noNavegador) return null;
    try {
      if (localStorage.getItem(CHAVE_PREFERENCIA)) return null;
    } catch {
      return null;
    }
    const linguas = navigator.languages?.length ? navigator.languages : [navigator.language];
    const primeira = (linguas[0] ?? '').toLowerCase();
    const preferido: Idioma = primeira.startsWith('pt') ? 'pt' : 'en';
    return preferido === this.idioma ? null : preferido;
  }

  private salvarPreferencia(idioma: Idioma) {
    try { localStorage.setItem(CHAVE_PREFERENCIA, idioma); } catch { /* sem storage: so nao lembra */ }
  }
}
