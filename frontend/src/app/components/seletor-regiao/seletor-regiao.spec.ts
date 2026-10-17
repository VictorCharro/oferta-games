import { afterEach, describe, expect, it, vi } from 'vitest';
import { SeletorRegiao } from './seletor-regiao';

/** Sem DI (padrao do projeto): Object.create pula os inject() dos campos. */
function criar(idioma: 'pt' | 'en', url: string) {
  const s = Object.create(SeletorRegiao.prototype) as SeletorRegiao;
  Object.assign(s, { idioma, router: { url }, noNavegador: true });
  return s;
}

const sugerido = (s: SeletorRegiao) => (s as unknown as { idiomaSugerido(): string | null }).idiomaSugerido();

describe('SeletorRegiao.urlNoIdioma', () => {
  it('leva a mesma pagina, com busca e filtros, pro outro idioma', () => {
    expect(criar('pt', '/catalogo?ordem=preco').urlNoIdioma('en')).toBe('/en/catalogo?ordem=preco');
    expect(criar('en', '/jogo/hades#precos').urlNoIdioma('pt')).toBe('/jogo/hades#precos');
  });

  it('a Home em ingles e /en, sem barra sobrando', () => {
    expect(criar('pt', '/').urlNoIdioma('en')).toBe('/en');
  });
});

describe('SeletorRegiao: sugestao de idioma', () => {
  afterEach(() => { localStorage.clear(); vi.unstubAllGlobals(); });

  const navegadorEm = (lingua: string) =>
    vi.stubGlobal('navigator', { ...navigator, languages: [lingua], language: lingua });

  it('navegador em ingles numa pagina em portugues sugere ingles', () => {
    navegadorEm('en-US');
    expect(sugerido(criar('pt', '/'))).toBe('en');
  });

  it('navegador em portugues numa pagina em ingles sugere portugues', () => {
    navegadorEm('pt-BR');
    expect(sugerido(criar('en', '/'))).toBe('pt');
  });

  it('idioma do navegador igual ao da pagina: nao sugere nada', () => {
    navegadorEm('pt-PT');
    expect(sugerido(criar('pt', '/'))).toBeNull();
  });

  it('quem ja escolheu um idioma nunca mais ve a sugestao', () => {
    navegadorEm('en-US');
    localStorage.setItem('oferta-games-idioma', 'pt');
    expect(sugerido(criar('pt', '/'))).toBeNull();
  });
});

describe('SeletorRegiao.escolherIdioma', () => {
  afterEach(() => { localStorage.clear(); vi.unstubAllGlobals(); });

  it('trocar de idioma esquece a moeda escolhida (o idioma novo vem com a moeda dele)', () => {
    const assign = vi.fn();
    vi.stubGlobal('location', { assign });
    const esquecerPreferencia = vi.fn();
    const s = criar('en', '/jogo/7-days-to-die');
    Object.assign(s, { moeda: { esquecerPreferencia } });

    s.escolherIdioma('pt');

    expect(esquecerPreferencia).toHaveBeenCalled();
    expect(assign).toHaveBeenCalledWith('/jogo/7-days-to-die');
  });

  it('escolher o idioma que ja esta aberto nao mexe na moeda', () => {
    const esquecerPreferencia = vi.fn();
    const s = criar('pt', '/');
    Object.assign(s, { moeda: { esquecerPreferencia } });

    s.escolherIdioma('pt');

    expect(esquecerPreferencia).not.toHaveBeenCalled();
  });
});
