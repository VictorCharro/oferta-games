import { describe, expect, it } from 'vitest';
import { urlMalformada } from './url-malformada';

describe('urlMalformada', () => {
  it('detecta percent-encoding invalido no caminho e na query', () => {
    expect(urlMalformada('/jogo/%E0%A4%A')).toBe(true);
    expect(urlMalformada('/en/jogo/%E0%A4%A')).toBe(true);
    expect(urlMalformada('/jogo/%E0%A4%A?x=1')).toBe(true);
    expect(urlMalformada('/jogo/%')).toBe(true);
    expect(urlMalformada('/jogo/porcentagem%%20')).toBe(true);
    expect(urlMalformada('/catalogo?q=%E0%A4%A')).toBe(true);
  });

  it('aceita URLs normais, inclusive com caracteres codificados validos', () => {
    expect(urlMalformada('/jogo/baldurs-gate-3')).toBe(false);
    expect(urlMalformada('/en/jogo/baldurs-gate-3?utm_source=whatsapp&utm_medium=compartilhar')).toBe(false);
    expect(urlMalformada('/jogo/100%25')).toBe(false);
    expect(urlMalformada('/jogo/%C3%A1')).toBe(false);
  });
});
