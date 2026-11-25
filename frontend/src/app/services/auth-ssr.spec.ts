import { afterEach, describe, expect, it, vi } from 'vitest';
import { PLATFORM_ID } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { EMPTY } from 'rxjs';
import { AuthService } from './auth';
import { PerfisService } from './perfis';
import { supabase } from './supabase';

function criarEm(plataforma: 'browser' | 'server') {
  const ouvir = vi.spyOn(supabase.auth, 'onAuthStateChange')
    .mockReturnValue({ data: { subscription: { unsubscribe: () => {} } } } as never);
  vi.spyOn(supabase.auth, 'getSession').mockResolvedValue({ data: { session: null }, error: null } as never);
  TestBed.configureTestingModule({
    providers: [
      { provide: PLATFORM_ID, useValue: plataforma },
      { provide: Router, useValue: { events: EMPTY } },
      { provide: PerfisService, useValue: {} },
    ],
  });
  TestBed.runInInjectionContext(() => TestBed.inject(AuthService));
  return ouvir;
}

describe('AuthService no servidor (SSR)', () => {
  afterEach(() => vi.restoreAllMocks());

  // O vazamento de 25/11/2026: o cliente do Supabase e um so pro processo inteiro, e cada pagina
  // renderizada registrava nele um ouvinte que nunca saia, segurando o app inteiro na memoria ate o
  // servidor cair (heap out of memory a cada 2-3h).
  it('nao registra ouvinte no cliente compartilhado do Supabase', () => {
    expect(criarEm('server')).not.toHaveBeenCalled();
  });

  it('no navegador continua ouvindo a sessao', () => {
    expect(criarEm('browser')).toHaveBeenCalledOnce();
  });
});
