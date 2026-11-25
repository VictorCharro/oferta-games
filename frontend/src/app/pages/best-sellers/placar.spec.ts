import { describe, expect, it } from 'vitest';
import type { JogoPopular } from '../../services/game';
import { filtrarLinhas, montarLinhas } from './placar';

function jogo(slug: string, parcial: Partial<JogoPopular> = {}): JogoPopular {
  return {
    slug, title: slug, coverUrl: null, minPrice: 100, regularPrice: 200, storeName: 'Steam',
    minimo90d: 80, maximo90d: 200, variacao: null, novoNoRanking: false, ...parcial,
  };
}

describe('montarLinhas', () => {
  it('numera pela ordem de popularidade e calcula o desconto', () => {
    const [a, b] = montarLinhas([jogo('a'), jogo('b', { minPrice: 200 })]);
    expect([a.posicao, a.desconto, a.precoRegular]).toEqual([1, 50, 200]);
    expect([b.posicao, b.desconto, b.precoRegular]).toEqual([2, 0, null]);
  });

  it('preco zero e gratis: sem desconto e sem medidor', () => {
    const [l] = montarLinhas([jogo('cs', { minPrice: 0, regularPrice: 0 })]);
    expect(l.gratis).toBe(true);
    expect(l.desconto).toBe(0);
    expect(l.faixa).toEqual([]);
  });

  it('aceita precos em texto, como a API pode mandar', () => {
    const [l] = montarLinhas([jogo('a', { minPrice: '50.00', regularPrice: '100.00' })]);
    expect([l.preco, l.desconto]).toEqual([50, 50]);
  });

  it('menor preco exige variacao no periodo; preco parado nao conta', () => {
    const [noMinimo, parado, acima] = montarLinhas([
      jogo('a', { minPrice: 80 }),
      jogo('b', { minPrice: 100, minimo90d: 100, maximo90d: 100 }),
      jogo('c', { minPrice: 150 }),
    ]);
    expect([noMinimo.noMenorPreco, parado.noMenorPreco, acima.noMenorPreco]).toEqual([true, false, false]);
  });
});

describe('filtrarLinhas', () => {
  const linhas = montarLinhas([
    jogo('promo-barato', { minPrice: 40, regularPrice: 100, minimo90d: 40 }),
    jogo('cheio-caro', { minPrice: 300, regularPrice: 300 }),
    jogo('gratis', { minPrice: 0, regularPrice: 0 }),
  ]);
  const nomes = (filtro: Parameters<typeof filtrarLinhas>[1]) => filtrarLinhas(linhas, filtro, 50).map(l => l.jogo.slug);

  it('cada filtro seleciona o que promete e mantem a posicao original', () => {
    expect(nomes('todos')).toHaveLength(3);
    expect(nomes('promocao')).toEqual(['promo-barato']);
    expect(nomes('ate-limite')).toEqual(['promo-barato']);
    expect(nomes('gratis')).toEqual(['gratis']);
    expect(nomes('menor-preco')).toEqual(['promo-barato']);
    expect(filtrarLinhas(linhas, 'gratis', 50)[0].posicao).toBe(3);
  });
});
