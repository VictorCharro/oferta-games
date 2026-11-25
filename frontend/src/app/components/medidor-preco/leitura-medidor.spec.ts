import { describe, expect, it } from 'vitest';
import { lerMedidor } from './leitura-medidor';

describe('lerMedidor', () => {
  it('no menor preco fica na ponta esquerda', () => {
    expect(lerMedidor([30, 10, 20], 10)).toEqual({ posicao: 0, minimo: 10, maximo: 30, percentualAcima: 0, estado: 'minimo' });
  });

  it('no maior preco fica na ponta direita, marcado como acima', () => {
    const l = lerMedidor([30, 10, 20], 30)!;
    expect(l.posicao).toBe(100);
    expect(l.percentualAcima).toBe(200);
    expect(l.estado).toBe('acima');
  });

  it('ate 10% acima do minimo ainda e "perto"; passou disso e "acima"', () => {
    expect(lerMedidor([100, 200], 110)!.estado).toBe('perto');
    expect(lerMedidor([100, 200], 111)!.estado).toBe('acima');
  });

  it('preco de hoje fora da faixa do historico (atrasado) alarga a faixa', () => {
    expect(lerMedidor([20, 30], 10)!).toMatchObject({ minimo: 10, posicao: 0, estado: 'minimo' });
    expect(lerMedidor([20, 30], 40)!).toMatchObject({ maximo: 40, posicao: 100 });
  });

  it('sem preco de hoje usa o ultimo do historico', () => {
    expect(lerMedidor([10, 30, 20], null)!.posicao).toBe(50);
  });

  it('preco que nao variou no periodo e "estavel"', () => {
    expect(lerMedidor([50, 50.2], 50)!.estado).toBe('estavel');
  });

  it('sem nenhum preco valido nao ha medidor', () => {
    expect(lerMedidor([], 10)).toBeNull();
    expect(lerMedidor([0, Number.NaN], null)).toBeNull();
  });
});
