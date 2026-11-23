import { describe, expect, it } from 'vitest';
import type { PontoHistoricoPreco } from '../../services/game';
import type { Tradutor } from '../../i18n/traducao';
import { DadosResumoPreco, resumoDePreco } from './resumo-preco';

const formatar = (v: number) => `R$ ${v.toFixed(2).replace('.', ',')}`;
const ponto = (price: number, capturadoEm: string, lojaNome: string | null = 'Steam'): PontoHistoricoPreco => ({ price, lojaNome, capturadoEm });

function dados(parcial: Partial<DadosResumoPreco> = {}): DadosResumoPreco {
  return {
    titulo: 'Dishonored', melhorPreco: 12.99, melhorLoja: 'Instant Gaming', totalLojas: 3, precoRegular: 29.99,
    historico: [ponto(20, '2026-09-01T12:00:00Z'), ponto(7.49, '2026-10-09T12:00:00Z', 'Steam'), ponto(12.99, '2026-11-02T12:00:00Z', 'Instant Gaming')],
    ...parcial,
  };
}

describe('resumoDePreco', () => {
  it('acima do menor preco: preco de hoje, desconto sobre o regular, menor preco com data e loja e a distancia', () => {
    const texto = resumoDePreco(dados(), formatar, 'pt-BR');
    expect(texto).toContain('Dishonored está em R$ 12,99 na Instant Gaming, a melhor entre 3 lojas.');
    expect(texto).toContain('O preço regular é R$ 29,99, então o desconto é de 57%.');
    expect(texto).toContain('o menor preço foi R$ 7,49 em 9 de outubro, na Steam.');
    expect(texto).toContain('Hoje está 73% acima do menor preço do período.');
  });

  it('nao repete o mesmo preco duas vezes: no menor preco do periodo, diz so isso', () => {
    const texto = resumoDePreco(dados({ melhorPreco: 7.49, melhorLoja: 'Steam' }), formatar, 'pt-BR');
    expect(texto).toContain('Dishonored está em R$ 7,49 na Steam, a melhor entre 3 lojas.');
    expect(texto).toContain('É o menor preço dos últimos 90 dias.');
    expect(texto).not.toContain('o menor preço foi');
    expect(texto).not.toContain('acima do menor');
  });

  it('numa loja so, nao diz "a melhor entre"', () => {
    const texto = resumoDePreco(dados({ totalLojas: 1 }), formatar, 'pt-BR');
    expect(texto).toContain('Dishonored está em R$ 12,99 na Instant Gaming.');
    expect(texto).not.toContain('a melhor entre');
  });

  it('sem desconto de verdade (regular igual, menor ou ausente), nao fala de desconto', () => {
    expect(resumoDePreco(dados({ precoRegular: 12.99 }), formatar, 'pt-BR')).not.toContain('preço regular');
    expect(resumoDePreco(dados({ precoRegular: 10 }), formatar, 'pt-BR')).not.toContain('preço regular');
    expect(resumoDePreco(dados({ precoRegular: null }), formatar, 'pt-BR')).not.toContain('preço regular');
  });

  it('desconto abaixo de 1% nao vira frase', () => {
    expect(resumoDePreco(dados({ melhorPreco: 99.7, precoRegular: 100 }), formatar, 'pt-BR')).not.toContain('desconto');
  });

  it('nao fala mais em quantas vezes o preco mudou', () => {
    expect(resumoDePreco(dados(), formatar, 'pt-BR')).not.toContain('mudou');
  });

  it('se o preco de agora ja e menor que o do historico, ele e o minimo', () => {
    const texto = resumoDePreco(dados({ melhorPreco: 5 }), formatar, 'pt-BR');
    expect(texto).toContain('É o menor preço dos últimos 90 dias.');
  });

  it('empate no menor preco usa a data mais recente em que ele chegou la', () => {
    const historico = [ponto(7.49, '2026-09-10T12:00:00Z'), ponto(15, '2026-09-20T12:00:00Z'), ponto(7.49, '2026-10-20T12:00:00Z')];
    const texto = resumoDePreco(dados({ historico, melhorPreco: 15 }), formatar, 'pt-BR');
    expect(texto).toContain('em 20 de outubro');
  });

  it('sem historico: so a frase de hoje e o desconto; sem preco nem historico, vazio', () => {
    expect(resumoDePreco(dados({ historico: [] }), formatar, 'pt-BR'))
      .toBe('Dishonored está em R$ 12,99 na Instant Gaming, a melhor entre 3 lojas. O preço regular é R$ 29,99, então o desconto é de 57%.');
    expect(resumoDePreco(dados({ historico: [], melhorPreco: null, melhorLoja: null }), formatar, 'pt-BR')).toBe('');
  });

  it('historico sem loja no menor preco omite a loja, sem virgula solta', () => {
    const historico = [ponto(20, '2026-09-01T12:00:00Z', null), ponto(7.49, '2026-10-09T12:00:00Z', null)];
    const texto = resumoDePreco(dados({ historico }), formatar, 'pt-BR');
    expect(texto).toContain('o menor preço foi R$ 7,49 em 9 de outubro.');
    expect(texto).not.toContain(', na');
  });

  it('data invalida cai no texto sem data', () => {
    const historico = [ponto(20, 'lixo'), ponto(7.49, 'lixo')];
    const texto = resumoDePreco(dados({ historico }), formatar, 'pt-BR');
    expect(texto).toContain('o menor preço foi R$ 7,49.');
  });

  it('traduz cada pedaco pelo tradutor recebido (a ordem da frase e do idioma)', () => {
    const t: Tradutor = (chave, p) =>
      (chave.startsWith('Hoje está {pct}%') ? 'Today is {pct}% above the lowest price.' : chave).replace(/\{(\w+)\}/g, (m, k) => (p && p[k] != null ? String(p[k]) : m));
    const texto = resumoDePreco(dados(), formatar, 'en', t);
    expect(texto).toContain('Today is 73% above the lowest price.');
  });
});
