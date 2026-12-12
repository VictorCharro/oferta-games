/**
 * Caminho ou query com percent-encoding invalido (ex.: /jogo/%E0%A4%A) derrubava o SSR com
 * `URIError: URI malformed` antes de qualquer pagina renderizar: o roteador do Angular decodifica
 * os segmentos e os parametros da URL, e `decodeURIComponent` nao aceita sequencias invalidas.
 * Node/Express aceitam a URL como veio, entao a checagem e feita aqui, no servidor.
 *
 * Nao entra no bundle do navegador: so o server.ts importa.
 */
export function urlMalformada(urlOriginal: string): boolean {
  try {
    decodeURIComponent(urlOriginal);
    return false;
  } catch {
    return true;
  }
}
