import { describe, expect, it } from 'vitest';
import type { Offer } from '../../services/game';
import { descricaoSeoJogo, tituloSeoJogo } from './seo-jogo';

const oferta = (storeName: string, price: number, regularPrice: number): Offer =>
  ({ storeName, price, regularPrice, currency: 'BRL', url: 'https://x', voucherCode: null });

const espaco = (s: string) => s.replace(/ /g, ' ');

describe('tituloSeoJogo', () => {
  it('traz o menor preco e o desconto', () => {
    expect(espaco(tituloSeoJogo('Digseum', [oferta('Steam', 10.49, 34.99), oferta('Nuuvem', 12, 12)]))).toBe('Digseum a partir de R$ 10,49 (-70%)');
  });

  it('desconto pequeno nao entra no titulo', () => {
    expect(espaco(tituloSeoJogo('Ceville', [oferta('GOG', 13.79, 14)]))).toBe('Ceville a partir de R$ 13,79');
  });

  it('gratis e sem oferta', () => {
    expect(tituloSeoJogo('X', [oferta('Epic Games', 0, 59.9)])).toBe('X grátis');
    expect(tituloSeoJogo('X', [])).toBe('X: preços e promoções');
  });
});

describe('descricaoSeoJogo', () => {
  it('diz loja, preco antigo e quantas lojas comparar', () => {
    expect(espaco(descricaoSeoJogo('Digseum', [oferta('Steam', 10.49, 34.99), oferta('Nuuvem', 12, 12)])))
      .toBe('Digseum por R$ 10,49 na Steam (de R$ 34,99, -70%). Compare 2 lojas, veja o histórico de preço e seja avisado quando baixar.');
  });

  it('uma loja so e sem desconto', () => {
    expect(espaco(descricaoSeoJogo('Ceville', [oferta('GOG', 13.79, 13.79)])))
      .toBe('Ceville por R$ 13,79 na GOG. Veja o histórico de preço e seja avisado quando baixar.');
  });

  it('gratis', () => {
    expect(descricaoSeoJogo('X', [oferta('Epic Games', 0, 59.9)])).toBe('X está de graça na Epic Games. Veja o histórico de preço e seja avisado das próximas promoções.');
  });
});
