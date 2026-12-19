import { ElementRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FadeImagem } from './fade-imagem';

function criar(complete: boolean) {
  const img = document.createElement('img');
  Object.defineProperty(img, 'complete', { value: complete, configurable: true });
  TestBed.configureTestingModule({ providers: [{ provide: ElementRef, useValue: new ElementRef(img) }] });
  const d = TestBed.runInInjectionContext(() => new FadeImagem());
  return { d, img };
}

describe('FadeImagem', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('imagem que ja carregou nao e escondida', () => {
    const { d, img } = criar(true);
    d.ngAfterViewInit();
    expect(img.classList.contains('capa-fade')).toBe(false);
  });

  it('imagem que ainda baixa fica com o brilho de espera ate o fim do fade', () => {
    const { d, img } = criar(false);
    d.ngAfterViewInit();
    expect(img.classList.contains('capa-fade')).toBe(true);
    expect(img.classList.contains('carregada')).toBe(false);

    img.dispatchEvent(new Event('load'));
    // Revelada, mas o fade ainda corre: o brilho nao pode sair de tras dela (era o "piscar").
    expect(img.classList.contains('carregada')).toBe(true);
    expect(img.classList.contains('pronta')).toBe(false);

    img.dispatchEvent(new Event('transitionend'));
    expect(img.classList.contains('pronta')).toBe(true);
  });

  it('sem evento de transicao (menos movimento), a rede de seguranca marca como pronta', () => {
    const { d, img } = criar(false);
    d.ngAfterViewInit();
    img.dispatchEvent(new Event('error'));
    expect(img.classList.contains('pronta')).toBe(false);
    vi.advanceTimersByTime(900);
    expect(img.classList.contains('pronta')).toBe(true);
  });
});
