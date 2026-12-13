import {
  AngularNodeAppEngine,
  createNodeRequestHandler,
  isMainModule,
  writeResponseToNodeResponse,
} from '@angular/ssr/node';
import express from 'express';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { CacheHtmlSsr, EstadoCache, RespostaCache } from './app/configuracao/cache-html-ssr';
import { chaveCacheHtml } from './app/configuracao/chave-cache-html';
import { inlinarCssGlobal } from './app/configuracao/inlinar-css-global';
import { LimiteRenderizacao, RenderizacaoRecusada } from './app/configuracao/limite-renderizacao';
import { urlMalformada } from './app/configuracao/url-malformada';

const browserDistFolder = join(import.meta.dirname, '../browser');

const app = express();
// Nao anuncia "Express" nos cabecalhos: quem faz varredura procura por tecnologia conhecida (issue #74).
app.disable('x-powered-by');

/**
 * `trustProxyHeaders` e obrigatorio atras de um proxy (a edge da Vercel ate 10/11/2026; agora o
 * Caddy da VM).
 *
 * Sem isso o engine ignora `X-Forwarded-Host`/`X-Forwarded-Proto`, nao consegue montar a URL real
 * da requisicao e devolve a casca CSR em vez de renderizar — silenciosamente, com HTTP 200. O
 * unico sinal e um warning no log ("Received x-forwarded-for header but trustProxyHeaders was not
 * set up to allow it").
 *
 * Confiar nesses headers e seguro aqui porque este servidor so e alcancavel pelo Caddy (o container
 * so faz `expose`, sem `ports:`, ver deploy/oracle/compose.yml) e porque `security.allowedHosts` no
 * angular.json restringe o host aceito — e essa validacao que impede um Host forjado de virar SSRF.
 */
const angularApp = new AngularNodeAppEngine({ trustProxyHeaders: true });

// Scripts inline nao sao permitidos (script-src 'self'). Estilos inline continuam necessarios
// aos blocos personalizados e ao Angular; scripts e conexoes usam restricoes aplicadas.
const CSP_APLICADA = [
  "default-src 'self'",
  "script-src 'self'",
  "script-src-attr 'none'",
  "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
  "font-src 'self' data: https://fonts.gstatic.com",
  "img-src 'self' data: blob: https:",
  "media-src 'self' blob: https:",
  "connect-src 'self' https://api.ofertagames.com https://gxukrzmiloqdmtcgigqm.supabase.co wss://gxukrzmiloqdmtcgigqm.supabase.co https://*.steamstatic.com https://*.steamcontent.com https://*.steamusercontent.com https://*.akamaized.net https://*.akamaihd.net",
  "worker-src 'self' blob:",
  "frame-src https://www.youtube.com https://www.youtube-nocookie.com",
  "object-src 'none'", "base-uri 'self'", "form-action 'self'", "frame-ancestors 'none'",
].join('; ');

// Headers de seguranca em toda resposta renderizada pela function (HTML do SSR).
app.use((_req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Permissions-Policy', 'camera=(), microphone=(), geolocation=()');
  res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
  res.setHeader('Content-Security-Policy', CSP_APLICADA);
  next();
});

/**
 * URL com percent-encoding invalido (ex.: /jogo/%E0%A4%A) vira 400 antes de chegar ao Angular:
 * sem isto o roteador estoura `URIError: URI malformed` e o SSR responde 500. Nao e pagina que
 * valha cache, entao `no-store`.
 */
app.use((req, res, next) => {
  if (!urlMalformada(req.originalUrl)) {
    next();
    return;
  }
  res.status(400);
  res.setHeader('Cache-Control', 'no-store');
  res.type('text/plain').send('URL invalida.');
});

/**
 * Example Express Rest API endpoints can be defined here.
 * Uncomment and define endpoints as necessary.
 *
 * Example:
 * ```ts
 * app.get('/api/{*splat}', (req, res) => {
 *   // Handle API request
 * });
 * ```
 */

/**
 * Serve static files from /browser.
 *
 * Na VM quem serve os estaticos e o Caddy, direto do disco (ver deploy/oracle/Caddyfile); isto so
 * atende o `ng serve`/`node server.mjs` local e e a rede de seguranca se o Caddy mudar. Mesma regra
 * de cache dele: so arquivo com hash no nome (nunca muda) fica 1 ano; o resto revalida. Antes era
 * 1 ano pra tudo, o que prenderia robots.txt e logos no navegador por um ano.
 */
const ARQUIVO_COM_HASH = /[\\/]((main|polyfills|styles|chunk)-[A-Z0-9]{8}\.(js|css)|media[\\/].+)$/;
app.use(
  express.static(browserDistFolder, {
    index: false,
    redirect: false,
    setHeaders: (res, caminho) => {
      if (ARQUIVO_COM_HASH.test(caminho)) {
        res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
      }
    },
  }),
);

/**
 * Health check do Docker (so o Node responde, sem renderizar nem chamar a API): se a API cair, o
 * container do front nao deve ser reiniciado por isso.
 */
app.get('/healthz', (_req, res) => {
  res.type('text/plain').send('ok');
});

/**
 * Cache do HTML renderizado (ver cache-html-ssr.ts): faz na VM o papel que a CDN da Vercel fazia,
 * seguindo o Cache-Control de cada rota (app.routes.server.ts). 128 MB de HTML guardado, alem do
 * heap do Node; o container tem mem_limit proprio no compose.
 */
const cacheHtml = new CacheHtmlSsr(128 * 1024 * 1024, Date.now, (chave, erro) => {
  // Renovacao recusada pelo limite e esperada sob carga: a copia anterior segue valendo, sem log.
  if (erro instanceof RenderizacaoRecusada) return;
  console.warn(`Falha ao renovar ${chave} em segundo plano; mantida a copia anterior.`, erro);
});

/** Folha global lida do disco uma vez por nome (o nome leva hash, entao so muda no deploy). */
const estilosGlobais = new Map<string, string | null>();
function lerEstiloGlobal(nome: string): string | null {
  if (!estilosGlobais.has(nome)) {
    try {
      estilosGlobais.set(nome, readFileSync(join(browserDistFolder, nome), 'utf-8'));
    } catch {
      estilosGlobais.set(nome, null);
    }
  }
  return estilosGlobais.get(nome) ?? null;
}

/** So renderizacao passa por aqui; o que sai do cache nao custa nada e nao e limitado. */
const limite = new LimiteRenderizacao();

/** 429 pro robo, 503 pra pessoa que nao conseguiu vaga. Nunca vai pra cache nenhum. */
function responderRecusa(res: express.Response, recusa: RenderizacaoRecusada): void {
  res.status(recusa.status);
  res.setHeader('Retry-After', String(recusa.segundos));
  res.setHeader('Cache-Control', 'no-store');
  res.type('html').send(
    '<!doctype html><meta charset="utf-8">' +
      (recusa.status === 503 ? `<meta http-equiv="refresh" content="${recusa.segundos}">` : '') +
      '<title>Oferta Games</title><p>Muitos acessos agora. Tente de novo em instantes.</p>',
  );
}

/**
 * IP do visitante: o Caddy manda um unico IP (o real, ja resolvido pelo CF-Connecting-IP, ver o
 * Caddyfile) em X-Forwarded-For; vale a ultima entrada, a que o nosso proxy escreveu. Sem o
 * cabecalho (ng serve, teste local) cai no IP da conexao.
 */
function ipDoVisitante(req: express.Request): string | undefined {
  const encaminhado = req.headers['x-forwarded-for'];
  const lista = Array.isArray(encaminhado) ? encaminhado.join(',') : encaminhado;
  const ultimo = lista?.split(',').pop()?.trim();
  return ultimo || req.socket.remoteAddress || undefined;
}

/**
 * Handle all other requests by rendering the Angular application.
 */
app.use((req, res, next) => {
  const userAgent = req.headers['user-agent'];
  const ip = ipDoVisitante(req);
  const falhar = (erro: unknown) =>
    erro instanceof RenderizacaoRecusada ? responderRecusa(res, erro) : next(erro);

  // Robo em teste tem o ritmo cobrado aqui, antes do cache.
  try {
    limite.admitir(userAgent);
  } catch (erro) {
    falhar(erro);
    return;
  }

  // So GET entra no cache; o resto (e qualquer erro de render) segue o caminho original.
  if (req.method !== 'GET') {
    limite
      .executar(userAgent, () => angularApp.handle(req), ip)
      .then((response) => (response ? writeResponseToNodeResponse(response, res) : next()))
      .catch(falhar);
    return;
  }

  let semResposta = false;
  const renderizar = (): Promise<RespostaCache> =>
    limite.executar(
      userAgent,
      async () => {
        const response = await angularApp.handle(req);
        if (!response) {
          semResposta = true;
          return { status: 404, cabecalhos: [], corpo: new Uint8Array() };
        }
        const bytes = new Uint8Array(await response.arrayBuffer());
        const ehHtml = (response.headers.get('content-type') ?? '').includes('text/html');
        return {
          status: response.status,
          cabecalhos: [...response.headers.entries()],
          // O corpo e lido dentro da vaga: e aqui que a renderizacao termina de fato.
          corpo: ehHtml ? new TextEncoder().encode(inlinarCssGlobal(new TextDecoder().decode(bytes), lerEstiloGlobal)) : bytes,
        };
      },
      ip,
    );

  // Chave normalizada (#81); null = URL fora dos limites: renderiza sem guardar.
  const chave = chaveCacheHtml(req.originalUrl);
  const obtida: Promise<{ resposta: RespostaCache; estado: EstadoCache }> = chave
    ? cacheHtml.obter(chave, renderizar)
    : renderizar().then((resposta) => ({ resposta, estado: 'MISS' as EstadoCache }));
  obtida
    .then(({ resposta, estado }: { resposta: RespostaCache; estado: EstadoCache }) => {
      if (semResposta) {
        next();
        return;
      }
      res.status(resposta.status);
      for (const [nome, valor] of resposta.cabecalhos) {
        // Quem comprime e o Caddy; o tamanho e o transfer-encoding originais nao valem mais.
        const minusculo = nome.toLowerCase();
        if (minusculo === 'content-length' || minusculo === 'transfer-encoding') continue;
        res.setHeader(nome, valor);
      }
      res.setHeader('X-Cache', estado);
      res.end(resposta.corpo);
    })
    .catch(falhar);
});

/**
 * Start the server if this module is the main entry point, or it is ran via PM2.
 * The server listens on the port defined by the `PORT` environment variable, or defaults to 4000.
 */
if (isMainModule(import.meta.url) || process.env['pm_id']) {
  const port = process.env['PORT'] || 4000;
  const servidor = app.listen(port, (error) => {
    if (error) {
      throw error;
    }

    console.log(`Node Express server listening on http://localhost:${port}`);
  });

  // Como PID 1 do container o Node ignora SIGTERM sem handler, e o deploy esperaria o SIGKILL.
  // Fecha o servidor (termina o que esta atendendo) e sai.
  process.on('SIGTERM', () => servidor.close(() => process.exit(0)));
}

/**
 * Request handler used by the Angular CLI (for dev-server and during build) or Firebase Cloud Functions.
 */
export const reqHandler = createNodeRequestHandler(app);
