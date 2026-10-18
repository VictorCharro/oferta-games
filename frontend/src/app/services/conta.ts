import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { URL_API } from '../configuracao/url-api';
import { supabase } from './supabase';

/** O backend limpa e verifica o Storage antes de excluir a conta. Falhas permitem repetir. */
@Injectable({ providedIn: 'root' })
export class ContaService {
  constructor(private http: HttpClient) {}

  async excluirConta(): Promise<void> {
    const { data } = await supabase.auth.getSession();
    const sessao = data.session;
    if (!sessao) throw new Error('Sessão não encontrada');

    await firstValueFrom(this.http.delete(`${URL_API}/conta`, {
      headers: { Authorization: `Bearer ${sessao.access_token}` },
    }));
    await supabase.auth.signOut().catch(() => undefined);
  }

}
