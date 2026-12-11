import { chaveCacheHtml } from './chave-cache-html';

describe('chaveCacheHtml', () => {
  it('sem query devolve o caminho', () => {
    expect(chaveCacheHtml('/catalogo')).toBe('/catalogo');
    expect(chaveCacheHtml('/en')).toBe('/en');
  });

  it('parametros conhecidos entram ordenados na chave (mudam o conteudo)', () => {
    expect(chaveCacheHtml('/catalogo?sort=discount&type=dlc')).toBe(chaveCacheHtml('/catalogo?type=dlc&sort=discount'));
    expect(chaveCacheHtml('/catalogo?type=dlc')).not.toBe(chaveCacheHtml('/catalogo?type=game'));
    expect(chaveCacheHtml('/busca?q=zelda')).not.toBe(chaveCacheHtml('/busca?q=mario'));
  });

  it('parametro desconhecido vira marcador: ?a=1 e ?a=2 dividem a mesma chave, diferente da URL limpa', () => {
    expect(chaveCacheHtml('/catalogo?a=1')).toBe(chaveCacheHtml('/catalogo?a=2'));
    expect(chaveCacheHtml('/catalogo?utm_source=x&b=2')).toBe(chaveCacheHtml('/catalogo?z=9'));
    expect(chaveCacheHtml('/catalogo?a=1')).not.toBe(chaveCacheHtml('/catalogo'));
    expect(chaveCacheHtml('/catalogo?type=dlc&a=1')).not.toBe(chaveCacheHtml('/catalogo?type=dlc'));
  });

  it('parametros de compartilhamento nao fragmentam o cache por origem', () => {
    const whatsapp = chaveCacheHtml('/jogo/hades?utm_source=whatsapp&utm_medium=compartilhar');
    const telegram = chaveCacheHtml('/jogo/hades?utm_source=telegram&utm_medium=compartilhar');
    expect(whatsapp).toBe(telegram);
    expect(whatsapp).not.toBe(chaveCacheHtml('/jogo/hades'));
  });

  it('query vazia ou "?" sozinho nao vira outra pagina', () => {
    expect(chaveCacheHtml('/catalogo?')).toBe('/catalogo');
  });

  it('limites: caminho, valor ou quantidade grandes nao entram no cache', () => {
    expect(chaveCacheHtml('/' + 'a'.repeat(301))).toBeNull();
    expect(chaveCacheHtml('/busca?q=' + 'a'.repeat(101))).toBeNull();
    const muitos = Array.from({ length: 11 }, (_, i) => `p${i}=1`).join('&');
    expect(chaveCacheHtml('/catalogo?' + muitos)).toBeNull();
  });
});
