import { Injectable } from '@angular/core';
import { BehaviorSubject, firstValueFrom } from 'rxjs';
import { HttpClient } from '@angular/common/http';
import { supabase } from './supabase';
import { AuthService } from './auth';
import { URL_API } from '../configuracao/url-api';

export interface PriceNotification {
  id: number;
  slug: string;
  titulo: string;
  precoAnterior: number;
  precoAtual: number;
  loja: string | null;
  /** 'meta_atingida' = o preço cruzou a meta definida pelo usuário; 'queda' = alerta comum. */
  tipo: 'queda' | 'meta_atingida';
  lida: boolean;
  criadaEm: string;
  /** Moeda dos precos do alerta: a da regiao em que o jogo e monitorado ("BRL", "USD"). */
  moeda?: string;
}

/** Mensagem do Fale conosco enviada pelo usuario logado, com a resposta do admin quando houver. */
export interface MinhaMensagem {
  id: number;
  tipo: 'elogio' | 'sugestao' | 'problema' | 'denuncia' | 'outro';
  mensagem: string;
  criadaEm: string;
  resposta: string | null;
  respondidaEm: string | null;
  respostaLida: boolean;
}

@Injectable({ providedIn: 'root' })
export class NotificationsService {
  private readonly api = `${URL_API}/notifications`;
  private readonly listSubject = new BehaviorSubject<PriceNotification[]>([]);
  readonly list$ = this.listSubject.asObservable();
  // Respostas do Fale conosco: aparecem no mesmo sino, enquanto nao ha envio de e-mail.
  private readonly mensagensSubject = new BehaviorSubject<MinhaMensagem[]>([]);
  readonly mensagens$ = this.mensagensSubject.asObservable();
  private usuarioId: string | null = null;
  private geracao = 0;
  private leituraNotificacoes = 0;
  private leituraMensagens = 0;

  constructor(private http: HttpClient, auth: AuthService) {
    auth.user$.subscribe(user => {
      const id = user?.id ?? null;
      if (id !== this.usuarioId) {
        this.usuarioId = id;
        this.geracao++;
        this.listSubject.next([]);
        this.mensagensSubject.next([]);
      }
      if (user) { void this.load(); void this.loadMensagens(); }
    });
  }

  get notifications(): PriceNotification[] { return this.listSubject.value; }
  get mensagens(): MinhaMensagem[] { return this.mensagensSubject.value; }
  get respostasNaoLidas(): MinhaMensagem[] { return this.mensagens.filter(m => m.resposta && !m.respostaLida); }
  get unreadCount(): number { return this.notifications.filter(notification => !notification.lida).length + this.respostasNaoLidas.length; }

  async load() {
    const geracao = this.geracao;
    const leitura = ++this.leituraNotificacoes;
    const atual = () => geracao === this.geracao && leitura === this.leituraNotificacoes;
    try {
      const headers = await this.headers();
      if (!atual() || !headers) return;
      const lista = await firstValueFrom(this.http.get<PriceNotification[]>(this.api, { headers }));
      if (atual()) this.listSubject.next(lista);
    } catch {
      if (atual()) this.listSubject.next([]);
    }
  }

  async loadMensagens() {
    const geracao = this.geracao;
    const leitura = ++this.leituraMensagens;
    const atual = () => geracao === this.geracao && leitura === this.leituraMensagens;
    try {
      const headers = await this.headers();
      if (!atual() || !headers) return;
      const lista = await firstValueFrom(this.http.get<MinhaMensagem[]>(`${URL_API}/contato/minhas`, { headers }));
      if (atual()) this.mensagensSubject.next(lista);
    } catch {
      if (atual()) this.mensagensSubject.next([]);
    }
  }

  async marcarRespostasLidas() {
    if (!this.respostasNaoLidas.length) return;
    const geracao = this.geracao;
    const headers = await this.headers();
    if (!headers || geracao !== this.geracao) return;
    await firstValueFrom(this.http.post(`${URL_API}/contato/minhas/respostas-lidas`, {}, { headers }));
    if (geracao !== this.geracao) return;
    this.mensagensSubject.next(this.mensagens.map(m => m.resposta ? { ...m, respostaLida: true } : m));
  }

  async markRead(id: number) {
    const geracao = this.geracao;
    const headers = await this.headers();
    if (!headers || geracao !== this.geracao) return;
    await firstValueFrom(this.http.patch(`${this.api}/${id}/read`, {}, { headers }));
    if (geracao !== this.geracao) return;
    this.listSubject.next(this.notifications.map(notification => notification.id === id ? { ...notification, lida: true } : notification));
  }

  async markAllRead() {
    const geracao = this.geracao;
    const headers = await this.headers();
    if (!headers || geracao !== this.geracao) return;
    await firstValueFrom(this.http.patch(`${this.api}/read-all`, {}, { headers }));
    if (geracao !== this.geracao) return;
    this.listSubject.next(this.notifications.map(notification => ({ ...notification, lida: true })));
    await this.marcarRespostasLidas().catch(() => undefined);
  }

  async remove(id: number) {
    const geracao = this.geracao;
    const headers = await this.headers();
    if (!headers || geracao !== this.geracao) return;
    await firstValueFrom(this.http.delete(`${this.api}/${id}`, { headers }));
    if (geracao !== this.geracao) return;
    this.listSubject.next(this.notifications.filter(notification => notification.id !== id));
  }

  private async headers(): Promise<{ Authorization: string } | null> {
    const { data } = await supabase.auth.getSession();
    return data.session?.user.id === this.usuarioId && data.session?.access_token
      ? { Authorization: `Bearer ${data.session.access_token}` } : null;
  }
}
