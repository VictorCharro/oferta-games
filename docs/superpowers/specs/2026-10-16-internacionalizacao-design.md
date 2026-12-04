# Internacionalização (inglês e dólar) — design

> **Documento histórico (design de 16/10/2026), já implementado:** inglês, região e preços em dólar estão no ar. O estado atual está no `doc.md`, seções "Idiomas" e "Precos por regiao".

Data: 16/10/2026. Pedido do dono: versão do site em inglês e preços em dólar para quem quiser,
com uma bandeirinha no topo (no lugar do antigo botão de tema) para trocar país/idioma/moeda.

## Partes (cada uma testada localmente antes de subir)

1. **Tema claro removido** — feito (só tema escuro).
2. **Deploy blue-green do backend** — feito localmente, verificar no primeiro deploy real.
3. **Interface em inglês** — feito localmente (seção "Idioma"; detalhes de implementação no doc.md, "Idiomas: portugues e ingles").
4. **Seletor de região (bandeirinha)** — feito localmente (idioma; moeda só BRL, USD "em breve").
5. **Preços em dólar (EUA)** — seção "Moeda"; depende de coleta nova no backend. **Pendente: desenhar com o dono** (mexe no banco e na coleta). Junto: dados da Steam em inglês (descrição, gêneros, lançamento) e formatação de preço por moeda/idioma.

## Idioma

- **URL decide o idioma.** Português na raiz (`/catalogo`, sem mudar nada do que já existe e o
  Google já indexou); inglês sob `/en` (`/en/catalogo`). Nunca por cookie: o HTML vai pra CDN da
  Vercel em cache por URL, então servidor e navegador precisam concordar só pela URL, e cada idioma
  ganha endereço próprio no Google (hreflang).
- **Links sem mudança.** `APP_BASE_HREF` vira `/en` nas páginas em inglês e o Router põe/tira o
  prefixo sozinho. O idioma é lido da requisição (`REQUEST`, no SSR) ou de `location` (navegador).
- **Rotas `en` duplicadas no Router e no `app.routes.server.ts`.** O servidor do Angular confere no
  build que cada rota de servidor existe no Router e casa `/en/...` com modo de renderização e cache
  por essa árvore. Em tempo de execução as páginas em inglês usam as rotas normais (base `/en`).
  `en` vem antes de `:handle` (senão `/en` seria um perfil); o handle `en` precisa ficar reservado.
- **Tradução em tempo de execução, texto em português como chave.** `{{ 'Jogos Monitorados' | t }}`;
  só o inglês tem dicionário (`i18n/en.ts`), em chunk separado, carregado antes da 1ª renderização
  (`provideAppInitializer`). Interpolação `{nome}`. Pipe puro: trocar de idioma recarrega a página.
  Texto sem tradução aparece em português (nunca vazio); um verificador acusa chave faltando.
- **Números/datas:** `LOCALE_ID` `en-US` no inglês. Preços passam por um formatador único.
- **SEO:** `<html lang>`, títulos/descrições traduzidos, `hreflang` pt-BR/en/x-default e canonical
  por idioma; sitemap com as URLs `/en` (backend).
- **Testado (spike):** SSR de `/en/catalogo` sai em inglês com links `/en/...` e o mesmo cache de
  CDN de `/catalogo`; no navegador a hidratação mantém `/en` e a navegação interna também.

## Seletor (bandeirinha)

- No lugar do botão de tema. Mostra a bandeira da região atual; ao clicar, abre Idioma
  (Português / English) e Moeda (BRL / USD).
- Trocar idioma = ir para a mesma página no outro prefixo (recarrega).
- **Sem redirecionamento automático por localização.** O Google rastreia de IP dos EUA com
  navegador em inglês: redirecionar sozinho tiraria o português do índice. Em vez disso, visitante
  cujo navegador não está em português vê uma sugestão discreta para mudar para inglês (uma vez,
  escolha lembrada).

## Moeda (parte 5, backend)

- Preço real da região (ITAD aceita `country`), não conversão de câmbio: a Steam tem preço regional.
- Coleta da região US em paralelo à BR: ofertas, histórico e alertas por região; metas de preço
  na moeda em que foram definidas.
- Lojas só brasileiras (Nuuvem, etc.) não aparecem em dólar.
- Não testável localmente sem tocar o banco de produção: desenho e migração revisados com o dono
  antes de subir.

**Status (17/10/2026): implementada localmente.** Backend, migrations (`sql/catalogo/003` antes do
deploy, `004` depois; `sql/20261017_regiao_monitoramento.sql` no Supabase) e frontend
(`i18n/moeda.ts`, seletor com BRL/USD). Detalhes e ordem do deploy em doc.md, "Precos por regiao".
Lojas so brasileiras saem do dolar naturalmente: a ITAD nao devolve oferta delas com `country=US`.

**Detalhes da Steam em ingles (17/10/2026): implementado localmente** (tabela `game_details_en`, job dos jogos do ranking + coleta sob demanda; ver doc.md, "Detalhes da Steam em ingles"). Falta so o catalogo de conquistas em ingles.
