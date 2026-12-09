/**
 * Chave do cache de HTML do SSR (issue #81).
 *
 * Antes a chave era a URL crua: variar um parametro qualquer (?a=1, ?a=2...) forcava uma renderizacao
 * completa por requisicao e enchia o cache. Agora:
 * - parametros que o app realmente le (CONHECIDOS) entram na chave, ordenados, porque mudam o HTML;
 * - qualquer outro parametro vira so um marcador ("tem parametro desconhecido"), porque a PRESENCA
 *   de um parametro ja muda o HTML do catalogo (noindex em catalogoFacetado), mas o valor nao;
 * - URL fora dos limites (caminho/valor/quantidade grandes) devolve null: renderiza sem guardar,
 *   pra nao reaproveitar a copia de outra URL nem encher a memoria.
 * Nao entra no bundle do navegador: so o server.ts importa.
 */

/** Nomes de query lidos pelo app (catalogo, busca, login, perfil, admin, configuracoes). */
const PARAMETROS_CONHECIDOS: ReadonlySet<string> = new Set([
  'type', 'sort', 'platform', 'q', 'returnUrl', 'motivo', 'editor', 'aba', 'steam',
]);

const MAX_CAMINHO = 300;
const MAX_VALOR = 100;
const MAX_PARAMETROS = 10;

export function chaveCacheHtml(urlOriginal: string): string | null {
  const interrogacao = urlOriginal.indexOf('?');
  const caminho = interrogacao < 0 ? urlOriginal : urlOriginal.slice(0, interrogacao);
  if (caminho.length > MAX_CAMINHO) return null;
  if (interrogacao < 0) return caminho;

  const textoQuery = urlOriginal.slice(interrogacao + 1).split('#')[0];
  if (textoQuery === '') return caminho;

  let params: URLSearchParams;
  try {
    params = new URLSearchParams(textoQuery);
  } catch {
    return null;
  }
  const conhecidos: [string, string][] = [];
  let desconhecido = false;
  let total = 0;
  for (const [nome, valor] of params) {
    if (++total > MAX_PARAMETROS) return null;
    if (PARAMETROS_CONHECIDOS.has(nome)) {
      if (valor.length > MAX_VALOR) return null;
      conhecidos.push([nome, valor]);
    } else {
      desconhecido = true;
    }
  }
  conhecidos.sort((a, b) => (a[0] === b[0] ? a[1].localeCompare(b[1]) : a[0].localeCompare(b[0])));
  const partes = conhecidos.map(([n, v]) => `${encodeURIComponent(n)}=${encodeURIComponent(v)}`);
  if (desconhecido) partes.push('_desconhecido=1');
  // Query so com chaves vazias/ignoradas ainda e "tem parametro" (muda o HTML do catalogo).
  return partes.length ? `${caminho}?${partes.join('&')}` : `${caminho}?_vazio=1`;
}
