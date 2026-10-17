import { signal } from '@angular/core';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Moeda, Regiao, formatarPreco, regiaoPadrao } from './moeda';
import { mensagemMeta } from '../services/mensagem-monitoramento';
import { tituloSeoJogo } from '../pages/game-detail/seo-jogo';

/** Sem DI (padrao do projeto): Object.create pula os inject() dos campos. */
function criar(regiao: Regiao, locale = 'pt-BR', padrao: Regiao = 'BR') {
  const m = Object.create(Moeda.prototype) as Moeda;
  const router = { url: '/catalogo?ordem=preco', navigateByUrl: vi.fn().mockResolvedValue(true) };
  const reuso = { recriar: false };
  Object.assign(m, { regiao: signal(regiao), padrao, i18n: { locale }, router, reuso, noNavegador: true });
  return { m, router, reuso };
}

const espaco = (texto: string) => texto.replace(/ /g, ' ');

describe('Moeda', () => {
  afterEach(() => localStorage.clear());

  it('o site em ingles abre em dolar, o em portugues em real', () => {
    expect(regiaoPadrao('en')).toBe('US');
    expect(regiaoPadrao('pt')).toBe('BR');
  });

  it('so poe a regiao na URL da API fora do Brasil (URLs em real continuam iguais)', () => {
    expect(criar('BR').m.naUrl('/api/games?page=0')).toBe('/api/games?page=0');
    expect(criar('US').m.naUrl('/api/games?page=0')).toBe('/api/games?page=0&regiao=US');
    expect(criar('US').m.naUrl('/api/games/hades')).toBe('/api/games/hades?regiao=US');
  });

  it('formata na moeda escolhida e no formato do idioma', () => {
    expect(espaco(criar('US', 'en-US').m.formatar(9.99))).toBe('$9.99');
    expect(espaco(criar('US', 'pt-BR').m.formatar(9.99))).toBe('US$ 9,99');
    expect(espaco(criar('BR', 'pt-BR').m.formatar(9.99))).toBe('R$ 9,99');
    expect(criar('US').m.codigo).toBe('USD');
  });

  it('preco que carrega a propria moeda (alertas) ignora a escolhida', () => {
    expect(espaco(formatarPreco(10, 'BRL', 'en-US'))).toBe('R$10.00');
    expect(espaco(formatarPreco(10, undefined, 'pt-BR'))).toBe('R$ 10,00');
  });

  it('trocar salva a escolha e recria a pagina aberta pra buscar os precos de novo', async () => {
    const { m, router, reuso } = criar('BR');
    let recriarDuranteANavegacao = false;
    router.navigateByUrl.mockImplementation(async () => { recriarDuranteANavegacao = reuso.recriar; return true; });
    await m.trocar('US');
    expect(m.regiao()).toBe('US');
    expect(localStorage.getItem('oferta-games-moeda')).toBe('US');
    expect(router.navigateByUrl).toHaveBeenCalledWith('/catalogo?ordem=preco', expect.objectContaining({ onSameUrlNavigation: 'reload' }));
    expect(recriarDuranteANavegacao).toBe(true);
    expect(reuso.recriar).toBe(false);
  });

  it('escolher a moeda que ja esta ativa so salva, sem recarregar nada', async () => {
    const { m, router } = criar('BR');
    await m.trocar('BR');
    expect(localStorage.getItem('oferta-games-moeda')).toBe('BR');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });
});

describe('textos com preco na moeda escolhida', () => {
  const dolar = (valor: number) => formatarPreco(valor, 'USD', 'en-US');

  it('aviso de meta e titulo do Google em dolar', () => {
    expect(mensagemMeta('Hades', true, 19.99, undefined, dolar)).toBe('Meta de Hades atualizada para $19.99.');
    const oferta = { storeName: 'Steam', price: 9.99, regularPrice: 24.99, currency: 'USD', url: '', voucherCode: null };
    expect(tituloSeoJogo('Hades', [oferta], undefined, dolar)).toBe('Hades a partir de $9.99 (-60%)');
  });
});

describe('Moeda.esquecerPreferencia', () => {
  it('apaga a moeda salva', () => {
    localStorage.setItem('oferta-games-moeda', 'US');
    criar('US').m.esquecerPreferencia();
    expect(localStorage.getItem('oferta-games-moeda')).toBeNull();
  });
});
