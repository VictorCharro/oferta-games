import { ApplicationRef, Injectable, PLATFORM_ID, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { ActivatedRouteSnapshot, BaseRouteReuseStrategy, Router } from '@angular/router';
import { Traducao } from './traducao';
import { Idioma } from './idioma';

/**
 * Regiao dos precos (17/10/2026): a mesma do backend (comum/Regiao.java). Nao e conversao de cambio:
 * a ITAD devolve o preco de verdade de cada pais, e a Steam tem preco regional.
 */
export type Regiao = 'BR' | 'US';

const MOEDA_DA_REGIAO: Record<Regiao, string> = { BR: 'BRL', US: 'USD' };
const CHAVE_PREFERENCIA = 'oferta-games-moeda';

/** Moeda padrao de cada idioma: o site em ingles abre em dolar, o em portugues em real. */
export function regiaoPadrao(idioma: Idioma): Regiao {
  return idioma === 'en' ? 'US' : 'BR';
}

/**
 * "R$ 10,00", "US$ 10,00" (portugues) ou "$10.00", "R$10.00" (ingles). Funcao solta pra quem nao e
 * componente (ex.: mensagemMeta) e pros precos que carregam a propria moeda (alertas e jogos
 * monitorados ficam na moeda em que a meta foi definida, nao na que a pessoa escolheu agora).
 */
export function formatarPreco(valor: number, moeda: string | null | undefined, locale: string): string {
  return valor.toLocaleString(locale, { style: 'currency', currency: moeda || 'BRL' });
}

/**
 * Recria as paginas abertas quando a moeda muda (ver Moeda.trocar): o Angular normalmente reaproveita
 * o componente da rota atual, e ele nao buscaria os precos de novo.
 */
@Injectable({ providedIn: 'root' })
export class ReusoDeRotas extends BaseRouteReuseStrategy {
  recriar = false;

  override shouldReuseRoute(futura: ActivatedRouteSnapshot, atual: ActivatedRouteSnapshot): boolean {
    return !this.recriar && super.shouldReuseRoute(futura, atual);
  }
}

/**
 * Moeda escolhida (17/10/2026). O padrao vem do idioma da URL (ver regiaoPadrao) e e o que o
 * servidor sempre renderiza: o HTML fica cacheado na CDN por URL, entao nao pode depender de
 * preferencia de quem pediu. Quem escolheu a outra moeda no seletor (salvo no navegador) ve a
 * pagina do servidor e, assim que ela termina de carregar, os precos trocam (aplicarPreferenciaSalva).
 *
 * <p>As chamadas de preco levam {@code ?regiao=US} so fora do padrao do backend (Brasil): as URLs em
 * real continuam iguais as de antes e nao perdem o cache.
 */
@Injectable({ providedIn: 'root' })
export class Moeda {
  private readonly i18n = inject(Traducao);
  private readonly router = inject(Router);
  private readonly reuso = inject(ReusoDeRotas);
  private readonly appRef = inject(ApplicationRef);
  private readonly noNavegador = isPlatformBrowser(inject(PLATFORM_ID));

  readonly padrao: Regiao = regiaoPadrao(this.i18n.idioma);
  readonly regiao = signal<Regiao>(this.padrao);

  /** Codigo ISO da moeda atual ("BRL", "USD"). */
  get codigo(): string {
    return MOEDA_DA_REGIAO[this.regiao()];
  }

  /** Simbolo curto pros rotulos ("R$", "US$" / "$"), no formato do idioma da pagina. */
  get simbolo(): string {
    return new Intl.NumberFormat(this.i18n.locale, { style: 'currency', currency: this.codigo })
      .formatToParts(0).find(parte => parte.type === 'currency')?.value ?? this.codigo;
  }

  formatar(valor: number): string {
    return formatarPreco(valor, this.codigo, this.i18n.locale);
  }

  /** Acrescenta a regiao na URL da API quando ela nao e o padrao do backend. */
  naUrl(url: string): string {
    if (this.regiao() === 'BR') return url;
    return url + (url.includes('?') ? '&' : '?') + 'regiao=' + this.regiao();
  }

  /** Chamado uma vez, no navegador: aplica a moeda salva depois que a pagina do servidor assentou. */
  aplicarPreferenciaSalva() {
    if (!this.noNavegador) return;
    const salva = this.lerPreferencia();
    if (!salva || salva === this.regiao()) return;
    void this.appRef.whenStable().then(() => this.trocar(salva, false));
  }

  /** Troca a moeda e recarrega so os dados da pagina aberta (sem recarregar o site). */
  async trocar(regiao: Regiao, salvar = true) {
    if (salvar) this.salvarPreferencia(regiao);
    if (regiao === this.regiao()) return;
    this.regiao.set(regiao);
    this.reuso.recriar = true;
    try {
      await this.router.navigateByUrl(this.router.url, { onSameUrlNavigation: 'reload', replaceUrl: true });
    } finally {
      this.reuso.recriar = false;
    }
  }

  private lerPreferencia(): Regiao | null {
    try {
      const valor = localStorage.getItem(CHAVE_PREFERENCIA);
      return valor === 'BR' || valor === 'US' ? valor : null;
    } catch {
      return null;
    }
  }

  /**
   * Esquece a moeda escolhida: chamado ao trocar de idioma (17/10/2026). Quem volta pro portugues
   * espera real e quem vai pro ingles espera dolar; manter a escolha antiga deixava o site em
   * portugues em dolar sem a pessoa entender por que. A moeda so muda de novo pelo seletor.
   */
  esquecerPreferencia() {
    try { localStorage.removeItem(CHAVE_PREFERENCIA); } catch { /* sem storage: nada salvo */ }
  }

  private salvarPreferencia(regiao: Regiao) {
    try { localStorage.setItem(CHAVE_PREFERENCIA, regiao); } catch { /* sem storage: so nao lembra */ }
  }
}
