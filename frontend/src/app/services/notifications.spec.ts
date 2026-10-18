import { Subject, of } from 'rxjs';
import { vi } from 'vitest';
import { NotificationsService } from './notifications';

describe('isolamento das notificações por conta', () => {
  function preparar() {
    const user$ = new Subject<any>();
    const respostas: Subject<any[]>[] = [];
    const http = { get: vi.fn(() => { const r = new Subject<any[]>(); respostas.push(r); return r; }),
      patch: vi.fn(), post: vi.fn(), delete: vi.fn() };
    const service = new NotificationsService(http as any, { user$ } as any);
    vi.spyOn(service as any, 'headers').mockResolvedValue({ Authorization: 'teste' });
    return { user$, respostas, http, service };
  }

  it('não repõe mensagens nem alertas após logout', async () => {
    const { user$, respostas, service } = preparar();
    user$.next({ id: 'A' });
    await vi.waitFor(() => expect(respostas.length).toBe(2));
    user$.next(null);
    respostas.forEach(r => r.next([{ id: 1, mensagem: 'privada' }]));
    await new Promise(resolve => setTimeout(resolve, 0));
    expect(service.notifications).toEqual([]);
    expect(service.mensagens).toEqual([]);
  });

  it.each(['sucesso', 'erro'])('descarta %s de A depois de B carregar', async (resultado) => {
    const { user$, respostas, service } = preparar();
    user$.next({ id: 'A' });
    await vi.waitFor(() => expect(respostas.length).toBe(2));
    respostas[0].next([{ id: 1 }]);
    await new Promise(resolve => setTimeout(resolve, 0));
    user$.next({ id: 'B' });
    expect(service.notifications).toEqual([]);
    await vi.waitFor(() => expect(respostas.length).toBe(4));
    respostas[2].next([{ id: 2 }]);
    respostas[3].next([{ id: 2, mensagem: 'B' }]);
    await vi.waitFor(() => expect(service.mensagens[0]?.id).toBe(2));
    if (resultado === 'erro') respostas[1].error(new Error('503'));
    else respostas[1].next([{ id: 1, mensagem: 'A' }]);
    await new Promise(resolve => setTimeout(resolve, 0));
    expect(service.mensagens[0]?.id).toBe(2);
    expect(service.notifications[0]?.id).toBe(2);
  });

  it('não encadeia marcação de mensagens na nova conta após escrita antiga', async () => {
    const { user$, respostas, service, http } = preparar();
    user$.next({ id: 'A' });
    await vi.waitFor(() => expect(respostas.length).toBe(2));
    const escrita = new Subject<any>();
    http.patch.mockReturnValue(escrita);
    http.post.mockReturnValue(of({}));
    const pendente = service.markAllRead();
    await vi.waitFor(() => expect(http.patch).toHaveBeenCalled());
    user$.next({ id: 'B' });
    await vi.waitFor(() => expect(respostas.length).toBe(4));
    respostas[2].next([{ id: 2, lida: false }]);
    respostas[3].next([{ id: 2, resposta: 'B', respostaLida: false }]);
    await vi.waitFor(() => expect(service.notifications.length).toBe(1));
    escrita.next({});
    await pendente;
    expect(service.notifications[0].lida).toBe(false);
    expect(http.post).not.toHaveBeenCalled();
  });
});
