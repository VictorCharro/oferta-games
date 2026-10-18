import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { supabase } from './supabase';
import { URL_API } from '../configuracao/url-api';

export interface StatusXbox {
  conectada: boolean;
  gamertag: string | null;
  avatarUrl: string | null;
  gamerscore: number | null;
  ultimoErro: string | null;
}

export interface PreviaXbox { confirmacao: string; gamertag: string; xuid: string; }
const CHAVE_TENTATIVA = 'oferta-games-xbox-tentativa';

@Injectable({ providedIn: 'root' })
export class ConexoesXboxService {
  private readonly api = `${URL_API}/conexoes/xbox`;
  constructor(private http: HttpClient) {}

  async status(): Promise<StatusXbox> { return firstValueFrom(this.http.get<StatusXbox>(this.api, { headers: await this.headers() })); }

  async conectar() {
    const { data } = await supabase.auth.getSession();
    if (!data.session) throw new Error('Sessão não encontrada');
    const userId = data.session.user.id;
    this.cancelar();
    const inicio = await firstValueFrom(this.http.post<{ tentativa: string; url: string }>(`${this.api}/iniciar`, {},
      { headers: { Authorization: `Bearer ${data.session.access_token}` } }));
    const atual = await supabase.auth.getSession();
    if (atual.data.session?.user.id !== userId) throw new Error('Sessão alterada');
    sessionStorage.setItem(CHAVE_TENTATIVA, JSON.stringify({ tentativa: inicio.tentativa, userId, expira: Date.now() + 600000 }));
    window.location.assign(inicio.url);
  }

  cancelar() { sessionStorage.removeItem(CHAVE_TENTATIVA); }

  async concluir(code: string): Promise<PreviaXbox> {
    const raw = sessionStorage.getItem(CHAVE_TENTATIVA);
    this.cancelar(); // consumo unico, inclusive quando o retorno falha
    const pendente = raw ? JSON.parse(raw) : null;
    const { data } = await supabase.auth.getSession();
    if (!data.session || pendente?.userId !== data.session.user.id || !(pendente.expira > Date.now())) {
      throw new Error('Inicie novamente a conexão Xbox');
    }
    return firstValueFrom(this.http.post<PreviaXbox>(`${this.api}/concluir`, { code, tentativa: pendente.tentativa },
      { headers: { Authorization: `Bearer ${data.session.access_token}` } }));
  }

  async confirmar(confirmacao: string): Promise<void> {
    await firstValueFrom(this.http.post(`${this.api}/confirmar`, { confirmacao }, { headers: await this.headers() }));
  }
  async sincronizar() { await firstValueFrom(this.http.post(`${this.api}/sincronizar`, {}, { headers: await this.headers() })); }
  async desconectar() { await firstValueFrom(this.http.delete(this.api, { headers: await this.headers() })); }
  private async headers(): Promise<{ Authorization: string }> { const { data } = await supabase.auth.getSession(); if (!data.session?.access_token) throw new Error('Sessão não encontrada'); return { Authorization: `Bearer ${data.session.access_token}` }; }
}
