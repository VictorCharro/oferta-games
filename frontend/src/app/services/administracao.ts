import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { supabase } from './supabase';
import { URL_API } from '../configuracao/url-api';

export interface StatusColeta {
  tipo: string;
  emExecucao: boolean;
  inicioAtual: string | null;
  duracaoAtualMs: number | null;
  ultimaConclusao: string | null;
  ultimaDuracaoMs: number | null;
  jogosAtualizados: number;
  ofertasAtualizadas: number;
  ultimoErro: string | null;
}

export interface ResumoFilaInstantGaming {
  ultimoIdEscaneado: number;
  catalogoDescoberto: number;
  jogosCasados: number;
  pendentesCasamento: number;
}

export interface StatusAdministrativoColeta {
  precos: StatusColeta;
  steam: StatusColeta;
  detalhes: StatusColeta;
  conquistasCatalogo: StatusColeta;
  instantGamingEscaneamento: StatusColeta;
  instantGamingCasamento: StatusColeta;
  instantGamingPrecos: StatusColeta;
  descoberta: StatusColeta;
  ranking: StatusColeta;
  fila: {
    nuncaSincronizados: number;
    sincronizacaoMaisAntiga: string | null;
    pendentesSteam: number;
  };
  pendentesDetalhes: number;
  pendentesConquistas: number;
  filaInstantGaming: ResumoFilaInstantGaming;
}

export interface ResultadoPreenchimentoJogo {
  metadadosSteamAtualizados: boolean;
  temSteamAppId: boolean;
  detalhesAtualizados: boolean;
  conquistasAtualizadas: boolean;
}

export type TipoColeta =
  | 'precos'
  | 'steam'
  | 'detalhes'
  | 'conquistas-catalogo'
  | 'instant-gaming-escaneamento'
  | 'instant-gaming-casamento'
  | 'instant-gaming-precos'
  | 'descoberta'
  | 'ranking';

export interface DenunciaAberta {
  id: number;
  handle: string | null;
  nomeExibicao: string | null;
  perfilBloqueado: boolean;
  motivo: string;
  criadaEm: string;
  totalDoPerfil: number;
}

export interface MensagemContato {
  id: number;
  tipo: 'elogio' | 'sugestao' | 'problema' | 'denuncia' | 'outro';
  mensagem: string;
  email: string | null;
  pagina: string | null;
  handle: string | null;
  criadaEm: string;
  /** Enviada com conta: da pra responder no site. Anonima nao tem pra quem entregar. */
  respondivel: boolean;
  resposta: string | null;
  respondidaEm: string | null;
  anexos: AnexoContato[];
}

export interface AnexoContato {
  id: number;
  contentType: string;
  tamanho: number;
  nomeOriginal: string | null;
}

export interface ErroRegistrado {
  id: number;
  origem: 'navegador' | 'servidor';
  mensagem: string;
  detalhe: string | null;
  pagina: string | null;
  userAgent: string | null;
  ocorrencias: number;
  primeiraEm: string;
  ultimaEm: string;
}

export interface PerfilBloqueado {
  handle: string;
  nomeExibicao: string | null;
  bloqueadoEm: string;
}

export interface ContadoresUsuarios {
  total: number; hoje: number; seteDias: number; trintaDias: number; ativos7Dias: number;
  emailNaoConfirmado: number; perfisPublicos: number; perfisPrivados: number; comSteam: number;
}
export interface CadastroDia { dia: string; total: number; }
export interface UsuarioAdmin {
  id: string; email: string | null; provedor: string | null; handle: string | null; nome: string | null;
  publico: boolean | null; criadoEm: string; ultimoLogin: string | null; emailConfirmado: boolean;
  steamConectada: boolean; favoritos: number;
}
export interface RespostaUsuarios {
  contadores: ContadoresUsuarios; cadastrosPorDia: CadastroDia[]; usuarios: UsuarioAdmin[]; pagina: number; temMais: boolean;
}

export interface AmostraSaude {
  em: string; carga: number; cargaPorCpu: number; memoriaUsadaMb: number; memoriaTotalMb: number;
  heapUsadoMb: number; threads: number; discoUsadoPct: number;
}
export interface MinutoTrafego { epochMinuto: number; requisicoes: number; limitadas: number; erros5xx: number; }
export interface ClienteTrafego { ip: string; agente: string; robo: boolean; requisicoes: number; limitadas: number; ultimaRota: string; }
export interface RotaTrafego { rota: string; requisicoes: number; erros5xx: number; mediaMs: number; maximoMs: number; }
export interface ConsultaLenta { consulta: string; chamadas: number; totalSegundos: number; mediaMs: number; maximoMs: number; }
export interface RespostaSaude {
  agora: string; iniciadoEm: string; versao: string; atual: AmostraSaude; cpus: number; historico: AmostraSaude[];
  trafego: {
    requisicoes: number; limitadas: number; erros5xx: number; robos: number; porMinuto: MinutoTrafego[];
    topClientes: ClienteTrafego[]; topRotas: RotaTrafego[]; rotasLentas: RotaTrafego[];
  };
  consultasLentas: ConsultaLenta[]; consultasLentasIndisponivel: string | null;
}

export type PeriodoAcessos = 'hoje' | '7d' | '30d';

export interface ItemTopAcessos { nome: string; total: number; }
export interface TotaisAcessos { visitantes: number; visualizacoes: number; visitas: number; rejeicoes: number; tempoTotalSegundos: number; }

/** Resumo do Umami (aba Acessos). null = estatisticas ainda nao configuradas no servidor (204). */
export interface ResumoAcessos {
  periodo: PeriodoAcessos;
  inicio: string;
  fim: string;
  atual: TotaisAcessos;
  anterior: TotaisAcessos | null;
  paginas: ItemTopAcessos[];
  paises: ItemTopAcessos[];
  origens: ItemTopAcessos[];
  aparelhos: ItemTopAcessos[];
  navegadores: ItemTopAcessos[];
  sistemas: ItemTopAcessos[];
  eventos: ItemTopAcessos[];
  painelUrl: string;
  atualizadoEm: string;
}

@Injectable({ providedIn: 'root' })
export class AdministracaoService {
  private api = `${URL_API}/admin`;

  constructor(private http: HttpClient) {}

  async listarMensagensContato(lidas = false): Promise<MensagemContato[]> {
    return firstValueFrom(this.http.get<MensagemContato[]>(`${this.api}/contato?lidas=${lidas}`, { headers: await this.cabecalhosAutorizacao() }));
  }

  /** Arquivo do anexo como Blob: a rota exige o token, entao nao da pra usar a URL direto num <img>. */
  async baixarAnexoContato(id: number): Promise<Blob> {
    return firstValueFrom(this.http.get(`${this.api}/contato/anexos/${id}`, { headers: await this.cabecalhosAutorizacao(), responseType: 'blob' }));
  }

  async responderMensagemContato(id: number, resposta: string): Promise<void> {
    await firstValueFrom(this.http.post(`${this.api}/contato/${id}/responder`, { resposta }, { headers: await this.cabecalhosAutorizacao() }));
  }

  async consultarUsuarios(busca: string, pagina: number): Promise<RespostaUsuarios> {
    const params = new URLSearchParams({ busca, pagina: String(pagina) });
    return firstValueFrom(this.http.get<RespostaUsuarios>(`${this.api}/usuarios?${params}`, { headers: await this.cabecalhosAutorizacao() }));
  }

  async consultarSaude(): Promise<RespostaSaude> {
    return firstValueFrom(this.http.get<RespostaSaude>(`${this.api}/saude`, { headers: await this.cabecalhosAutorizacao() }));
  }

  async consultarAcessos(periodo: PeriodoAcessos, apenasBrasil = false): Promise<ResumoAcessos | null> {
    return firstValueFrom(this.http.get<ResumoAcessos | null>(`${this.api}/acessos?periodo=${periodo}${apenasBrasil ? '&pais=BR' : ''}`, { headers: await this.cabecalhosAutorizacao() }));
  }

  async listarErros(resolvidos = false): Promise<ErroRegistrado[]> {
    return firstValueFrom(this.http.get<ErroRegistrado[]>(`${this.api}/erros?resolvidos=${resolvidos}`, { headers: await this.cabecalhosAutorizacao() }));
  }

  async resolverErro(id: number): Promise<void> {
    await firstValueFrom(this.http.post(`${this.api}/erros/${id}/resolver`, {}, { headers: await this.cabecalhosAutorizacao() }));
  }

  async listarPerfisBloqueados(): Promise<PerfilBloqueado[]> {
    return firstValueFrom(this.http.get<PerfilBloqueado[]>(`${this.api}/perfis/bloqueados`, { headers: await this.cabecalhosAutorizacao() }));
  }

  async resolverMensagemContato(id: number): Promise<void> {
    await firstValueFrom(this.http.post(`${this.api}/contato/${id}/resolver`, {}, { headers: await this.cabecalhosAutorizacao() }));
  }

  async listarDenuncias(): Promise<DenunciaAberta[]> {
    return firstValueFrom(this.http.get<DenunciaAberta[]>(`${this.api}/denuncias`, { headers: await this.cabecalhosAutorizacao() }));
  }

  async resolverDenuncia(id: number): Promise<void> {
    await firstValueFrom(this.http.post(`${this.api}/denuncias/${id}/resolver`, {}, { headers: await this.cabecalhosAutorizacao() }));
  }

  async definirBloqueio(handle: string, bloqueado: boolean): Promise<void> {
    await firstValueFrom(this.http.put(`${this.api}/perfis/${encodeURIComponent(handle)}/bloqueio`, { bloqueado }, { headers: await this.cabecalhosAutorizacao() }));
  }

  async consultarColeta(): Promise<StatusAdministrativoColeta> {
    return firstValueFrom(this.http.get<StatusAdministrativoColeta>(`${this.api}/coleta`, {
      headers: await this.cabecalhosAutorizacao(),
    }));
  }

  async dispararColeta(tipo: TipoColeta): Promise<void> {
    await firstValueFrom(this.http.post(`${this.api}/coleta/${tipo}`, {}, {
      headers: await this.cabecalhosAutorizacao(),
    }));
  }

  async preencherJogo(slug: string): Promise<ResultadoPreenchimentoJogo> {
    return firstValueFrom(this.http.post<ResultadoPreenchimentoJogo>(`${this.api}/jogos/${slug}/preencher-tudo`, {}, {
      headers: await this.cabecalhosAutorizacao(),
    }));
  }

  private async cabecalhosAutorizacao(): Promise<{ Authorization: string }> {
    const { data } = await supabase.auth.getSession();
    const token = data.session?.access_token;
    if (!token) throw new Error('Sessão administrativa não encontrada');
    return { Authorization: `Bearer ${token}` };
  }
}
