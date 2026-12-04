# Frontend do Oferta Games

Angular 21 com SSR (zoneless). Em producao roda no container `oferta-games-frontend` da VM Oracle, atras do Caddy.

## Comandos

```bash
npm install --legacy-peer-deps
npm start                       # http://localhost:4200
npm test -- --watch=false       # testes (Vitest)
npm run i18n:verificar          # todo texto traduzivel tem versao em ingles
npm run build                   # build de producao com SSR
```

O site local usa a API de producao (`src/app/configuracao/url-api.ts`). Para apontar pra uma API local, troque a URL sem commitar.

## Organizacao

- `src/app/pages/`: uma pasta por pagina. `components/`: pecas compartilhadas. `services/`: API, sessao, preferencias e regras.
- `src/app/i18n/`: portugues e ingles (`en.ts`).
- `src/server.ts`: Express do SSR, cabecalhos de seguranca e cache de HTML.
- `public/`: estaticos, `robots.txt` e `.well-known/security.txt`.

Decisoes e regras: [`doc.md`](../doc.md).
