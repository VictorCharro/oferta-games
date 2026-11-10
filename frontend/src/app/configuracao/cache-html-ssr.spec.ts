import { CacheHtmlSsr, RespostaCache, lerPoliticaCache } from './cache-html-ssr';

function resposta(corpo: string, cabecalhos: [string, string][] = [], status = 200): RespostaCache {
  return { status, cabecalhos, corpo: new TextEncoder().encode(corpo) };
}

const CACHE_60_300: [string, string][] = [['Cache-Control', 'public, max-age=0, s-maxage=60, stale-while-revalidate=300']];

describe('lerPoliticaCache', () => {
  it('lê s-maxage e stale-while-revalidate', () => {
    expect(lerPoliticaCache(resposta('x', CACHE_60_300))).toEqual({ sMaxAge: 60, staleWhileRevalidate: 300 });
  });

  it('sem stale-while-revalidate a janela extra é zero', () => {
    const r = resposta('x', [['cache-control', 'public, s-maxage=30']]);
    expect(lerPoliticaCache(r)).toEqual({ sMaxAge: 30, staleWhileRevalidate: 0 });
  });

  it('não guarda sem s-maxage, com private/no-store, com cookie ou fora do 200', () => {
    expect(lerPoliticaCache(resposta('x'))).toBeNull();
    expect(lerPoliticaCache(resposta('x', [['Cache-Control', 'public, max-age=0']]))).toBeNull();
    expect(lerPoliticaCache(resposta('x', [['Cache-Control', 'private, s-maxage=60']]))).toBeNull();
    expect(lerPoliticaCache(resposta('x', [['Cache-Control', 's-maxage=60, no-store']]))).toBeNull();
    expect(lerPoliticaCache(resposta('x', [...CACHE_60_300, ['Set-Cookie', 'a=b']]))).toBeNull();
    expect(lerPoliticaCache(resposta('x', CACHE_60_300, 503))).toBeNull();
  });
});

describe('CacheHtmlSsr', () => {
  let agora: number;
  let renderizacoes: number;
  let cache: CacheHtmlSsr;

  const renderizar = (corpo = 'pagina', cabecalhos = CACHE_60_300) => async () => {
    renderizacoes++;
    return resposta(`${corpo}-${renderizacoes}`, cabecalhos);
  };
  const texto = (r: RespostaCache) => new TextDecoder().decode(r.corpo);

  beforeEach(() => {
    agora = 1_000_000;
    renderizacoes = 0;
    cache = new CacheHtmlSsr(1024 * 1024, () => agora);
  });

  it('primeira visita renderiza e a segunda, dentro do s-maxage, vem da cópia', async () => {
    const primeira = await cache.obter('/jogo/a', renderizar());
    agora += 59_000;
    const segunda = await cache.obter('/jogo/a', renderizar());

    expect(primeira.estado).toBe('MISS');
    expect(segunda.estado).toBe('HIT');
    expect(texto(segunda.resposta)).toBe('pagina-1');
    expect(renderizacoes).toBe(1);
  });

  it('depois do s-maxage entrega a cópia velha na hora e renova em segundo plano', async () => {
    await cache.obter('/jogo/a', renderizar());
    agora += 61_000;

    const velha = await cache.obter('/jogo/a', renderizar());
    expect(velha.estado).toBe('STALE');
    expect(texto(velha.resposta)).toBe('pagina-1');

    await new Promise((resolver) => setTimeout(resolver, 0));
    const renovada = await cache.obter('/jogo/a', renderizar());
    expect(renovada.estado).toBe('HIT');
    expect(texto(renovada.resposta)).toBe('pagina-2');
  });

  it('passada a janela do stale-while-revalidate renderiza de novo e espera', async () => {
    await cache.obter('/jogo/a', renderizar());
    agora += (60 + 300 + 1) * 1000;

    const r = await cache.obter('/jogo/a', renderizar());
    expect(r.estado).toBe('MISS');
    expect(texto(r.resposta)).toBe('pagina-2');
  });

  it('pedidos simultâneos da mesma página dividem uma única renderização', async () => {
    const resultados = await Promise.all([
      cache.obter('/jogo/a', renderizar()),
      cache.obter('/jogo/a', renderizar()),
      cache.obter('/jogo/a', renderizar()),
    ]);

    expect(renderizacoes).toBe(1);
    expect(resultados.map((r) => texto(r.resposta))).toEqual(['pagina-1', 'pagina-1', 'pagina-1']);
  });

  it('páginas diferentes não se misturam', async () => {
    await cache.obter('/jogo/a', renderizar('a'));
    const b = await cache.obter('/jogo/b', renderizar('b'));
    expect(b.estado).toBe('MISS');
    expect(texto(b.resposta)).toBe('b-2');
  });

  it('resposta sem cache (ou com erro) não é guardada', async () => {
    await cache.obter('/perfil/x', renderizar('p', []));
    await cache.obter('/perfil/x', renderizar('p', []));
    expect(renderizacoes).toBe(2);
    expect(cache.quantidade).toBe(0);

    await cache.obter('/jogo/a', async () => resposta('erro', CACHE_60_300, 503));
    expect(cache.quantidade).toBe(0);
  });

  it('se a renovação falha, a cópia velha continua sendo entregue', async () => {
    const falhas: string[] = [];
    cache = new CacheHtmlSsr(1024 * 1024, () => agora, (chave) => falhas.push(chave));
    await cache.obter('/jogo/a', renderizar());
    agora += 61_000;

    const velha = await cache.obter('/jogo/a', async () => {
      throw new Error('api fora');
    });
    expect(velha.estado).toBe('STALE');
    await new Promise((resolver) => setTimeout(resolver, 0));
    expect(falhas).toEqual(['/jogo/a']);

    const outra = await cache.obter('/jogo/a', renderizar());
    expect(outra.estado).toBe('STALE');
    expect(texto(outra.resposta)).toBe('pagina-1');
  });

  it('renovação que vira erro derruba a cópia, em vez de manter a página quebrada como boa', async () => {
    await cache.obter('/jogo/a', renderizar());
    agora += 61_000;
    await cache.obter('/jogo/a', async () => resposta('erro', CACHE_60_300, 503));
    await new Promise((resolver) => setTimeout(resolver, 0));

    expect(cache.quantidade).toBe(0);
  });

  it('respeita o limite de bytes descartando as menos usadas', async () => {
    cache = new CacheHtmlSsr(25, () => agora);
    const dez = (nome: string) => async () => resposta(nome.padEnd(10, '.'), CACHE_60_300);

    await cache.obter('/a', dez('a'));
    await cache.obter('/b', dez('b'));
    await cache.obter('/a', dez('a')); // usa a "/a": a menos usada passa a ser a "/b"
    await cache.obter('/c', dez('c'));

    expect(cache.tamanhoBytes).toBeLessThanOrEqual(25);
    expect((await cache.obter('/a', dez('a'))).estado).toBe('HIT');
    expect((await cache.obter('/b', dez('b'))).estado).toBe('MISS');
  });

  it('página maior que o limite inteiro nunca entra', async () => {
    cache = new CacheHtmlSsr(5, () => agora);
    await cache.obter('/a', renderizar('grande-demais'));
    expect(cache.quantidade).toBe(0);
    expect(cache.tamanhoBytes).toBe(0);
  });
});
