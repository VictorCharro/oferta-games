import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { AuthService } from '../../services/auth';
import { CHAVE_CONSENTIMENTO, ConsentimentoService, VERSAO_CONSENTIMENTO } from '../../services/consentimento';
import { AceiteTermos } from './aceite-termos';

describe('AceiteTermos', () => {
  const usuario$ = new BehaviorSubject<unknown>({ user_metadata: {} });

  function montar(escolhaCookies: 'todos' | null) {
    localStorage.clear();
    if (escolhaCookies) {
      localStorage.setItem(CHAVE_CONSENTIMENTO, JSON.stringify({ escolha: escolhaCookies, versao: VERSAO_CONSENTIMENTO, em: '' }));
    }
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { user$: usuario$, sessaoResolvida$: of(true), aceitarTermos: async () => null, logout: () => {} } },
      ],
    });
    const fixture = TestBed.createComponent(AceiteTermos);
    fixture.detectChanges();
    return fixture;
  }

  afterEach(() => localStorage.clear());

  it('espera o aviso de cookies ser respondido: os dois nao ficam um por cima do outro', () => {
    const fixture = montar(null);
    expect(fixture.nativeElement.querySelector('.aceite-termos')).toBeNull();

    TestBed.inject(ConsentimentoService).escolher('essenciais');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.aceite-termos')).not.toBeNull();
  });

  it('ao abrir, foca a caixa (leitor de tela anuncia o titulo) e o Tab fica preso nela', () => {
    const fixture = montar('todos');
    const caixa: HTMLElement = fixture.nativeElement.querySelector('.aceite-termos');
    expect(document.activeElement).toBe(caixa);

    const itens = Array.from(caixa.querySelectorAll<HTMLElement>('a[href], button:not([disabled]), input:not([disabled])'));
    const ultimo = itens[itens.length - 1];
    const primeiro = itens[0];

    ultimo.focus();
    const tab = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
    caixa.dispatchEvent(tab);
    expect(tab.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(primeiro);

    const shiftTab = new KeyboardEvent('keydown', { key: 'Tab', shiftKey: true, bubbles: true, cancelable: true });
    caixa.dispatchEvent(shiftTab);
    expect(shiftTab.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(ultimo);
  });

  it('depois de aceitar, leva pra home', async () => {
    const fixture = montar('todos');
    const router = TestBed.inject(Router);
    const ir = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.componentInstance.marcado.set(true);
    await fixture.componentInstance.aceitar();
    expect(ir).toHaveBeenCalledWith(['/']);
  });

  it('se salvar falhar, fica na tela e nao navega', async () => {
    const fixture = montar('todos');
    const router = TestBed.inject(Router);
    const ir = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    TestBed.inject(AuthService).aceitarTermos = async () => 'erro';
    fixture.componentInstance.marcado.set(true);
    await fixture.componentInstance.aceitar();
    expect(ir).not.toHaveBeenCalled();
  });
});
