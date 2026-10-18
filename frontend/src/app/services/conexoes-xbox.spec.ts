import { of } from 'rxjs';
import { vi } from 'vitest';
import { ConexoesXboxService } from './conexoes-xbox';
import { supabase } from './supabase';

describe('retorno Xbox', () => {
  const chave = 'oferta-games-xbox-tentativa';
  beforeEach(() => {
    sessionStorage.clear();
    vi.spyOn(supabase.auth, 'getSession').mockResolvedValue({ data: { session: { user: { id: 'A' }, access_token: 'teste' } }, error: null } as any);
  });
  afterEach(() => vi.restoreAllMocks());
  it.each(['ausente', 'expirada', 'outra conta'])('recusa tentativa %s sem chamar API', async tipo => {
    if (tipo !== 'ausente') sessionStorage.setItem(chave, JSON.stringify({ tentativa: 'nonce', userId: tipo === 'outra conta' ? 'B' : 'A', expira: tipo === 'expirada' ? 0 : Date.now() + 60000 }));
    const http = { post: vi.fn() };
    const service = new ConexoesXboxService(http as any);
    await expect(service.concluir('codigo')).rejects.toThrow();
    expect(http.post).not.toHaveBeenCalled();
    expect(sessionStorage.getItem(chave)).toBeNull();
  });
  it('consome a tentativa e retorna previa sem confirmar automaticamente', async () => {
    sessionStorage.setItem(chave, JSON.stringify({ tentativa: 'nonce', userId: 'A', expira: Date.now() + 60000 }));
    const http = { post: vi.fn((_url: string, _body?: unknown, _options?: unknown) => of({ gamertag: 'Jogador', confirmacao: 'confirmacao' })) };
    const service = new ConexoesXboxService(http as any);
    expect((await service.concluir('codigo')).gamertag).toBe('Jogador');
    expect(http.post).toHaveBeenCalledTimes(1);
    expect(http.post.mock.calls[0][0]).toMatch(/\/concluir$/);
    await expect(service.concluir('codigo')).rejects.toThrow();
    expect(http.post).toHaveBeenCalledTimes(1);
  });
});
