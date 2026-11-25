import {
  AngularNodeAppEngine,
  createNodeRequestHandler,
  isMainModule,
  writeResponseToNodeResponse,
} from '@angular/ssr/node';
import express from 'express';
import { join } from 'node:path';
import { CacheHtmlSsr, EstadoCache, RespostaCache } from './app/configuracao/cache-html-ssr';
import { extrairEstilosDoHtml, lerEstiloSsr } from './app/configuracao/estilos-ssr';

const browserDistFolder = join(import.meta.dirname, '../browser');

const app = express();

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

// CSS de componente tirado do HTML do SSR (ver estilos-ssr.ts). Nao e arquivo do build: o conteudo
// so existe depois da primeira renderizacao deste processo.
app.get('/estilos-ssr/:arquivo', (req, res) => {
  const arquivo = String(req.params['arquivo'] ?? '');
  const hash = arquivo.endsWith('.css') ? arquivo.slice(0, -4) : '';
  const css = /^[A-Za-z0-9_-]{8,32}$/.test(hash) ? lerEstiloSsr(hash) : undefined;
  if (!css) {
    res.status(404).type('text/plain').send('nao encontrado');
    return;
  }
  res.setHeader('Content-Type', 'text/css; charset=utf-8');
  res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
  res.send(css);
});

/**
 * Cache do HTML renderizado (ver cache-html-ssr.ts): faz na VM o papel que a CDN da Vercel fazia,
 * seguindo o Cache-Control de cada rota (app.routes.server.ts). 128 MB de HTML guardado, alem do
 * heap do Node; o container tem mem_limit proprio no compose.
 */
const cacheHtml = new CacheHtmlSsr(128 * 1024 * 1024, Date.now, (chave, erro) =>
  console.warn(`Falha ao renovar ${chave} em segundo plano; mantida a copia anterior.`, erro),
);

/**
 * Handle all other requests by rendering the Angular application.
 */
app.use((req, res, next) => {
  // So GET entra no cache; o resto (e qualquer erro de render) segue o caminho original.
  if (req.method !== 'GET') {
    angularApp
      .handle(req)
      .then((response) => (response ? writeResponseToNodeResponse(response, res) : next()))
      .catch(next);
    return;
  }

  let semResposta = false;
  const renderizar = async (): Promise<RespostaCache> => {
    const response = await angularApp.handle(req);
    if (!response) {
      semResposta = true;
      return { status: 404, cabecalhos: [], corpo: new Uint8Array() };
    }
    const tipo = response.headers.get('content-type') ?? '';
    let corpo = new Uint8Array(await response.arrayBuffer());
    if (tipo.includes('text/html')) {
      const html = new TextDecoder().decode(corpo);
      const semCssInline = extrairEstilosDoHtml(html);
      if (semCssInline !== html) corpo = new TextEncoder().encode(semCssInline);
    }
    return {
      status: response.status,
      cabecalhos: [...response.headers.entries()],
      corpo,
    };
  };

  cacheHtml
    .obter(req.originalUrl, renderizar)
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
    .catch(next);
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
