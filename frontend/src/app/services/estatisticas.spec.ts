import { afterEach, describe, expect, it, vi } from 'vitest';
import { registrarCompartilhamento, registrarLojaClicada } from './estatisticas';

describe('estatisticas', () => {
  afterEach(() => {
    delete window.umami;
  });

  it('registra o compartilhamento com o canal usado', () => {
    const track = vi.fn();
    window.umami = { track };
    registrarCompartilhamento('whatsapp');
    expect(track).toHaveBeenCalledWith('compartilhou-jogo', { canal: 'whatsapp' });
  });

  it('nao quebra o clique quando o Umami nao esta carregado', () => {
    expect(() => registrarCompartilhamento('copiar')).not.toThrow();
  });

  it('mantem o evento de clique na loja como antes', () => {
    const track = vi.fn();
    window.umami = { track };
    registrarLojaClicada('Steam');
    expect(track).toHaveBeenCalledWith('foi-para-loja', { loja: 'Steam' });
  });
});
