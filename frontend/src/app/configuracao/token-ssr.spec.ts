import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { REQUEST } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TOKEN_SSR_API, tokenSsrInterceptor } from './token-ssr';
import { URL_API } from './url-api';

describe('tokenSsrInterceptor', () => {
  function configurar(token?: string, pagina?: Request) {
    TestBed.configureTestingModule({
      providers: [
        ...(pagina ? [{ provide: REQUEST, useValue: pagina }] : []),
        provideHttpClient(withInterceptors([tokenSsrInterceptor])),
        provideHttpClientTesting(),
        ...(token === undefined ? [] : [{ provide: TOKEN_SSR_API, useValue: token }]),
      ],
    });
    return { http: TestBed.inject(HttpClient), controle: TestBed.inject(HttpTestingController) };
  }

  it('manda o token só pra nossa API quando está no servidor', () => {
    const { http, controle } = configurar('segredo');
    http.get(`${URL_API}/games`).subscribe();
    http.get('https://api.isthereanydeal.com/x').subscribe();

    expect(controle.expectOne(`${URL_API}/games`).request.headers.get('X-SSR-Token')).toBe('segredo');
    expect(controle.expectOne('https://api.isthereanydeal.com/x').request.headers.has('X-SSR-Token')).toBe(false);
    controle.verify();
  });

  it('repassa o IP e o navegador de quem pediu a página', () => {
    const pagina = new Request('https://ofertagames.com/jogo/portal', {
      headers: { 'x-forwarded-for': '198.51.100.1, 203.0.113.9', 'user-agent': 'ClaudeBot/1.0' },
    });
    const { http, controle } = configurar('segredo', pagina);
    http.get(`${URL_API}/games`).subscribe();

    const enviada = controle.expectOne(`${URL_API}/games`).request;
    expect(enviada.headers.get('X-Cliente-Ip')).toBe('203.0.113.9');
    expect(enviada.headers.get('X-Cliente-Agente')).toBe('ClaudeBot/1.0');
    controle.verify();
  });

  it('não manda nada no navegador (token não provido) nem com token vazio', () => {
    const { http, controle } = configurar();
    http.get(`${URL_API}/games`).subscribe();
    expect(controle.expectOne(`${URL_API}/games`).request.headers.has('X-SSR-Token')).toBe(false);
    controle.verify();
  });
});
