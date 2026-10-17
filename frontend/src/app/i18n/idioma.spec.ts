import { describe, expect, it } from 'vitest';
import { baseDoIdioma, idiomaDoCaminho, localeDoIdioma } from './idioma';
import { semTraducao } from './traducao';
import { urlNoIdioma } from '../services/seo';
import { EN } from './en';

describe('idiomaDoCaminho', () => {
  it('ingles so com o prefixo /en inteiro', () => {
    expect(idiomaDoCaminho('/en')).toBe('en');
    expect(idiomaDoCaminho('/en/jogo/hades')).toBe('en');
    expect(idiomaDoCaminho('/')).toBe('pt');
    expect(idiomaDoCaminho('/catalogo')).toBe('pt');
    // Perfil cujo handle comeca com "en" nao e ingles.
    expect(idiomaDoCaminho('/enzo')).toBe('pt');
  });

  it('base dos links e locale de cada idioma', () => {
    expect(baseDoIdioma('en')).toBe('/en');
    expect(baseDoIdioma('pt')).toBe('/');
    expect(localeDoIdioma('en')).toBe('en-US');
    expect(localeDoIdioma('pt')).toBe('pt-BR');
  });
});

describe('urlNoIdioma', () => {
  it('portugues na raiz, ingles sob /en, Home em ingles sem barra no fim', () => {
    expect(urlNoIdioma('/jogo/hades', 'pt')).toBe('https://ofertagames.vercel.app/jogo/hades');
    expect(urlNoIdioma('/jogo/hades', 'en')).toBe('https://ofertagames.vercel.app/en/jogo/hades');
    expect(urlNoIdioma('/', 'en')).toBe('https://ofertagames.vercel.app/en');
  });
});

describe('traducao', () => {
  it('interpola {nome} e deixa marcador sem valor como esta', () => {
    expect(semTraducao('Meta: {valor}', { valor: 'R$ 10' })).toBe('Meta: R$ 10');
    expect(semTraducao('Oi {nome}')).toBe('Oi {nome}');
  });

  // Uma traducao que perde ou inventa um {marcador} mostraria "{titulo}" cru na tela.
  it('todo texto em ingles tem exatamente os mesmos marcadores do portugues', () => {
    const marcadores = (s: string) => (s.match(/\{\w+\}/g) ?? []).sort().join(',');
    const errados = Object.entries(EN).filter(([pt, en]) => marcadores(pt) !== marcadores(en));
    expect(errados).toEqual([]);
  });
});
