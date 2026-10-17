import { InjectionToken, REQUEST, inject } from '@angular/core';

/**
 * Idioma da pagina (16/10/2026). Portugues continua na raiz ("/catalogo", tudo que ja existia e o
 * Google ja indexou), ingles fica sob "/en" ("/en/catalogo"). O idioma sai SEMPRE da URL, nunca de
 * cookie ou preferencia salva: assim o HTML do servidor (cacheado na CDN por URL) e o do navegador
 * concordam, e cada idioma tem o proprio endereco pro Google.
 *
 * <p>Os links internos nao sabem do prefixo: o APP_BASE_HREF (ver app-module) vira "/en" nas paginas
 * em ingles, e o Router poe e tira o prefixo sozinho. Trocar de idioma recarrega a pagina no outro
 * prefixo (ver SeletorRegiao), entao o idioma nunca muda com o app rodando.
 */
export type Idioma = 'pt' | 'en';

export const PREFIXO_INGLES = '/en';

export function idiomaDoCaminho(caminho: string): Idioma {
  return caminho === PREFIXO_INGLES || caminho.startsWith(PREFIXO_INGLES + '/') ? 'en' : 'pt';
}

/** Caminho da pagina atual: da requisicao no servidor (SSR), da barra de endereco no navegador. */
function caminhoAtual(): string {
  const requisicao = inject(REQUEST, { optional: true });
  if (requisicao) return new URL(requisicao.url).pathname;
  return typeof location !== 'undefined' ? location.pathname : '/';
}

export const IDIOMA = new InjectionToken<Idioma>('IDIOMA', {
  providedIn: 'root',
  factory: () => idiomaDoCaminho(caminhoAtual()),
});

/** Base dos links internos: "/en" em ingles, "/" em portugues (ver o comentario do topo). */
export function baseDoIdioma(idioma: Idioma): string {
  return idioma === 'en' ? PREFIXO_INGLES : '/';
}

/** LOCALE_ID do Angular (pipes de numero e data) pra cada idioma. */
export function localeDoIdioma(idioma: Idioma): string {
  return idioma === 'en' ? 'en-US' : 'pt-BR';
}
