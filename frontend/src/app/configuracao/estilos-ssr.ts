import { createHash } from 'node:crypto';

/**
 * Estilos de componente que o Angular cola no <head> durante o SSR (25/11/2026).
 *
 * Numa pagina de jogo isso passa de 90 kB e empurrava canonical e hreflang pro fim do <head>
 * (por volta do byte 90.000). O CSS continua o mesmo: sai num arquivo servido pelo proprio Node
 * em /estilos-ssr/<hash>.css, com <link> no <head> (o navegador espera o arquivo antes de pintar,
 * entao nao ha flash sem estilo). O hash e o conteudo, entao todas as paginas de jogo dividem um
 * arquivo so.
 *
 * O mapa vive no processo, junto com o cache de HTML (cache-html-ssr.ts). Reiniciar o Node esvazia
 * os dois ao mesmo tempo: nao fica HTML apontando pra um CSS que nao existe mais. O Caddy nao
 * atende esse caminho (so arquivos .css na raiz do site); a rota cai no Node.
 */
const estilos = new Map<string, string>();

export function lerEstiloSsr(hash: string): string | undefined {
  return estilos.get(hash);
}

export function extrairEstilosDoHtml(html: string): string {
  if (!html.includes('ng-app-id="ng"')) return html;
  const blocos: string[] = [];
  const semEstilos = html.replace(/<style\b[^>]*\bng-app-id="ng"[^>]*>[\s\S]*?<\/style>/g, tag => {
    blocos.push(tag.replace(/^<style\b[^>]*>/i, '').replace(/<\/style>$/i, ''));
    return '';
  });
  if (!blocos.length) return html;
  const css = blocos.join('');
  const hash = createHash('sha256').update(css).digest('base64url').slice(0, 16);
  estilos.set(hash, css);
  const link = `<link rel="stylesheet" href="/estilos-ssr/${hash}.css" data-estilos-ssr>`;
  const fechaHead = semEstilos.indexOf('</head>');
  if (fechaHead === -1) return semEstilos;
  return semEstilos.slice(0, fechaHead) + link + semEstilos.slice(fechaHead);
}
