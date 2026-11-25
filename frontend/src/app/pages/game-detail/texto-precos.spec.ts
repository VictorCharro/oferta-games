import { describe, expect, it } from 'vitest';
import type { PontoHistoricoPreco } from '../../services/game';
import { perguntasDoJogo, textoPrecosPorLoja } from './texto-precos';

const formatar = (v: number) => `R$ ${v.toFixed(2).replace('.', ',')}`;
const ponto = (price: number, capturadoEm: string, lojaNome: string | null = 'Steam'): PontoHistoricoPreco =>
  ({ price, lojaNome, capturadoEm });

const ofertas = [
  { storeName: 'Epic Games Store', price: 73.99, regularPrice: 73.99 },
  { storeName: 'Steam', price: 18.49, regularPrice: 73.99 },
  { storeName: 'Microsoft Store', price: 97.22, regularPrice: 97.22 },
];

describe('textoPrecosPorLoja', () => {
  it('lista cada loja em reais, da mais barata pra mais cara, com desconto', () => {
    expect(textoPrecosPorLoja('Hades', ofertas, formatar)).toBe(
      'Preços de Hades agora: R$ 18,49 na Steam (-75%), R$ 73,99 na Epic Games Store e R$ 97,22 na Microsoft Store.',
    );
  });

  it('sem oferta, nao inventa frase', () => {
    expect(textoPrecosPorLoja('Hades', [], formatar)).toBe('');
  });

  it('jogo de graca numa loja so', () => {
    expect(textoPrecosPorLoja('Hades', [{ storeName: 'Steam', price: 0, regularPrice: 73.99 }], formatar))
      .toBe('Preços de Hades agora: grátis na Steam.');
  });
});

describe('perguntasDoJogo', () => {
  it('responde menor preco, desconto e piso de 90 dias com o que o historico garante', () => {
    const faq = perguntasDoJogo({
      titulo: 'Hades',
      ofertas,
      historico: [ponto(40, '2026-09-01T12:00:00Z'), ponto(18.49, '2026-10-09T12:00:00Z')],
    }, formatar, 'pt-BR');
    expect(faq.map(p => p.pergunta)).toEqual([
      'Qual é o menor preço de Hades hoje?',
      'Hades está em promoção?',
      'Qual foi o menor preço de Hades nos últimos 90 dias?',
    ]);
    expect(faq[0].resposta).toBe('Hades sai por R$ 18,49 na Steam, o menor entre 3 lojas.');
    expect(faq[1].resposta).toBe('Sim. Na Steam o desconto é de 75%: de R$ 73,99 por R$ 18,49.');
    expect(faq[2].resposta).toContain('menor preço dos últimos 90 dias');
  });

  it('sem historico, o FAQ nao fala de 90 dias', () => {
    const faq = perguntasDoJogo({ titulo: 'Hades', ofertas, historico: [] }, formatar, 'pt-BR');
    expect(faq).toHaveLength(2);
  });

  it('acima do piso, diz a data, a loja e quanto subiu', () => {
    const faq = perguntasDoJogo({
      titulo: 'Hades',
      ofertas: [{ storeName: 'Steam', price: 30, regularPrice: 30 }],
      historico: [ponto(20, '2026-10-09T12:00:00Z', 'Nuuvem'), ponto(30, '2026-11-02T12:00:00Z')],
    }, formatar, 'pt-BR');
    expect(faq[1].resposta).toContain('sem desconto');
    expect(faq[2].resposta).toBe('R$ 20,00, em 9 de outubro, na Nuuvem. Hoje está 50% acima.');
  });
});
