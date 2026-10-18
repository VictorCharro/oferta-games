import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { ContaService } from './conta';
import { supabase } from './supabase';

describe('exclusão da conta', () => {
  beforeEach(() => {
    vi.spyOn(supabase.auth, 'getSession').mockResolvedValue({ data: { session: { user: { id: 'A' }, access_token: 'teste' } }, error: null } as any);
    vi.spyOn(supabase.auth, 'signOut').mockResolvedValue({ error: null });
  });
  afterEach(() => vi.restoreAllMocks());
  it('mantém a sessão para repetir quando a limpeza falha no servidor', async () => {
    const http = { delete: vi.fn(() => throwError(() => new Error('503'))) };
    await expect(new ContaService(http as any).excluirConta()).rejects.toThrow();
    expect(supabase.auth.signOut).not.toHaveBeenCalled();
  });
  it('encerra a sessão somente depois de o backend concluir', async () => {
    const http = { delete: vi.fn(() => of(null)) };
    await new ContaService(http as any).excluirConta();
    expect(http.delete).toHaveBeenCalledWith(expect.stringMatching(/\/conta$/), { headers: { Authorization: 'Bearer teste' } });
    expect(supabase.auth.signOut).toHaveBeenCalledTimes(1);
  });
});
