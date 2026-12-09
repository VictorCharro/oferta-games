/**
 * Poe a folha de estilos global dentro do HTML do SSR (#88, render-blocking-resources).
 *
 * O `<link rel="stylesheet" href="styles-XXXX.css">` bloqueia a primeira pintura ate o arquivo
 * chegar (um round-trip a mais, em rede lenta mede mais de 200 ms). O `inlineCritical` do Angular
 * nao serve aqui: o beasties adia o resto da folha com `onload=` inline, que a nossa CSP
 * (`script-src-attr 'none'`) bloqueia, e a pagina ficaria sem estilo. Entao a folha inteira (~28 KB,
 * ~6 KB comprimida) vai inline, so no HTML renderizado pelo servidor; o que o navegador nao precisa
 * mais baixar compensa o HTML maior. Falha ao ler o arquivo mantem o `<link>` como esta.
 * Nao entra no bundle do navegador: so o server.ts importa.
 */
const LINK_ESTILOS = /<link rel="stylesheet" href="(styles-[A-Za-z0-9]+\.css)">/;

export type LeitorArquivo = (nome: string) => string | null;

export function inlinarCssGlobal(html: string, ler: LeitorArquivo): string {
  const achado = LINK_ESTILOS.exec(html);
  if (!achado) return html;
  const css = ler(achado[1]);
  // "</style" dentro do CSS fecharia a tag antes da hora; nao ha no nosso, mas nao custa conferir.
  if (css === null || css.toLowerCase().includes('</style')) return html;
  return html.replace(LINK_ESTILOS, () => `<style>${css}</style>`);
}
