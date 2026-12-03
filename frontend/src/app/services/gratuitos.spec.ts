import type { GratuitoTemporario } from './game';
import { CARTOES_DA_HOME, completarFileira, gratisDaSemana, separarGratuitos } from './gratuitos';

const AGORA = Date.parse('2026-12-03T20:00:00Z');
const diasAtras = (n: number) => new Date(AGORA - n * 86_400_000).toISOString();
const jogo = (slug: string, storeName: string, dias: number): GratuitoTemporario => ({
  slug, title: slug, coverUrl: null, rank: null, storeName, price: 0, regularPrice: 50, url: 'https://x', discountPct: 100,
  desde: diasAtras(dias),
});

describe('gratisDaSemana', () => {
  it('traz so o que ficou gratis nos ultimos dias, com a Epic primeiro', () => {
    const lista = [jogo('steam-novo', 'Steam', 1), jogo('epic-novo', 'Epic Game Store', 3), jogo('steam-velho', 'Steam', 150)];
    expect(gratisDaSemana(lista, AGORA).map(j => j.slug)).toEqual(['epic-novo', 'steam-novo']);
  });
});

describe('separarGratuitos', () => {
  it('so mostra brinde desta semana, com a Epic separada', () => {
    const { epic, outros } = separarGratuitos(
      [jogo('steam-novo', 'Steam', 2), jogo('epic-novo', 'Epic Game Store', 0), jogo('steam-velho', 'Steam', 150)], AGORA);
    expect(epic.map(j => j.slug)).toEqual(['epic-novo']);
    expect(outros.map(j => j.slug)).toEqual(['steam-novo']);
  });
});

describe('completarFileira', () => {
  it('poe os brindes na frente, completa com os populares sem repetir e corta no limite', () => {
    const brinde = jogo('epic-novo', 'Epic Game Store', 0);
    const populares = [brinde, ...Array.from({ length: 20 }, (_, i) => jogo(`f2p-${i}`, 'Steam', 500))];
    const fileira = completarFileira([brinde], populares);
    expect(fileira.length).toBe(CARTOES_DA_HOME);
    expect(fileira.slice(0, 2).map(j => j.slug)).toEqual(['epic-novo', 'f2p-0']);
  });
});
