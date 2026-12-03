import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom, Observable } from 'rxjs';
import { URL_API } from '../configuracao/url-api';
import { supabase } from './supabase';
import { Moeda } from '../i18n/moeda';
import { IDIOMA } from '../i18n/idioma';

export interface GameSummary {
  slug: string;
  title: string;
  coverUrl: string | null;
  minPrice: number | string | null;
  regularPrice?: number | string | null;
  storeName?: string | null;
  url?: string | null;
  isDlc?: boolean | null;
}

export interface Offer {
  storeName: string;
  price: number;
  regularPrice: number;
  currency: string;
  url: string;
  voucherCode: string | null;
}

export interface GameDetail {
  id: string;
  slug: string;
  title: string;
  coverUrl: string | null;
  offers: Offer[];
  dlcs: GameSummary[];
  jogosBase: GameSummary[];
}

export interface GameHighlight {
  titulo: string;
  texto: string;
}

export interface GameDetails {
  descricao: string | null;
  generos: string[];
  desenvolvedores: string[];
  publicadoras: string[];
  dataLancamento: string | null;
  screenshots: string[];
  notaReviews: string | null;
  reviewsPositivas: number | null;
  reviewsNegativas: number | null;
  trailerUrl: string | null;
  trailerThumbnail: string | null;
  sobreCompleto: string | null;
  destaques: GameHighlight[];
  categorias: string[];
  requisitosMinimos: string | null;
  requisitosRecomendados: string | null;
}

export interface ConquistaComProgresso {
  nome: string;
  descricao: string | null;
  iconeUrl: string | null;
  percentualGlobal: number | null;
  desbloqueada: boolean;
  desbloqueadaEm: string | null;
}

export interface RespostaConquistas {
  total: number;
  desbloqueadas: number;
  percentualConcluido: number;
  proxima: ConquistaComProgresso | null;
  conquistas: ConquistaComProgresso[];
  /**
   * A lista veio vazia porque o backend acabou de disparar a coleta na Steam, não porque o jogo não
   * tem conquistas. Quem exibe deve reconsultar em alguns segundos — e só nesse caso: a maioria dos
   * jogos sem conquista realmente não tem nenhuma, e tentar de novo neles seria desperdício.
   */
  coletando: boolean;
}

export interface AvaliacaoSteam {
  id: string;
  autorSteamId: string | null;
  autorNome: string;
  autorAvatarUrl: string | null;
  texto: string | null;
  recomenda: boolean;
  votosUteis: number | null;
  votosEngracados: number | null;
  comentarios: number | null;
  minutosJogados: number | null;
  criadaEm: string | null;
  idioma: string | null;
}

export interface RespostaAvaliacoesSteam {
  steamAppId: string | null;
  avaliacoes: AvaliacaoSteam[];
  proximoCursor: string | null;
  temMais: boolean;
  idiomaConsulta: IdiomaAvaliacoes | 'all';
  ordenacao: 'recent' | 'all' | 'updated';
}

/** Idioma das avaliacoes da Steam pedido primeiro (o backend completa com os outros). */
export type IdiomaAvaliacoes = 'brazilian' | 'english';

/** Jogo do placar de Mais Vendidos (GET /games/populares), em ordem de popularidade. */
export interface JogoPopular extends GameSummary {
  /** Menor e maior preco nos ultimos 90 dias; null sem historico. */
  minimo90d: number | string | null;
  maximo90d: number | string | null;
  /** Posicoes ganhas (+) ou perdidas (-) desde a foto de referencia; null sem comparacao. */
  variacao: number | null;
  novoNoRanking: boolean;
}

export interface PontoHistoricoPreco {
  price: number;
  lojaNome: string | null;
  capturadoEm: string;
}

export interface TopDeal {
  slug: string;
  title: string;
  coverUrl: string | null;
  isDlc?: boolean | null;
  rank: number | null;
  storeName: string;
  price: number;
  regularPrice: number;
  url: string;
  discountPct: number;
}

/** Jogo pago de graca por tempo limitado (ver services/gratuitos). */
export interface GratuitoTemporario extends TopDeal {
  /** Quando a oferta passou a ser essa (ISO 8601). */
  desde: string;
}

@Injectable({ providedIn: 'root' })
export class GameService {
  private api = URL_API;
  private readonly idioma = inject(IDIOMA);
  /** Avaliacoes da Steam no idioma do site primeiro: portugues, ou ingles no /en. */
  readonly idiomaAvaliacoes: IdiomaAvaliacoes = this.idioma === 'en' ? 'english' : 'brazilian';

  constructor(private http: HttpClient, private moeda: Moeda) {}

  getGames(page = 0, size = 20, filters: { sort?: string; minPrice?: number | null; maxPrice?: number | null; minDiscount?: number | null; type?: string; platform?: string; q?: string; stores?: string[] } = {}): Observable<GameSummary[]> {
    const params = new URLSearchParams({ page: String(page), size: String(size) });
    if (filters.sort) params.set('sort', filters.sort);
    if (filters.minPrice != null) params.set('minPrice', String(filters.minPrice));
    if (filters.maxPrice != null) params.set('maxPrice', String(filters.maxPrice));
    if (filters.minDiscount != null && filters.minDiscount > 0) params.set('minDiscount', String(filters.minDiscount));
    if (filters.type && filters.type !== 'all') params.set('type', filters.type);
    if (filters.platform && filters.platform !== 'all') params.set('platform', filters.platform);
    if (filters.q && filters.q.trim()) params.set('q', filters.q.trim());
    if (filters.stores && filters.stores.length > 0) params.set('stores', filters.stores.join(','));
    return this.http.get<GameSummary[]>(this.moeda.naUrl(`${this.api}/games?${params}`));
  }

  getPopulares(): Observable<JogoPopular[]> {
    return this.http.get<JogoPopular[]>(this.moeda.naUrl(`${this.api}/games/populares`));
  }

  getGame(slug: string): Observable<GameDetail> {
    return this.http.get<GameDetail>(this.moeda.naUrl(`${this.api}/games/${slug}`));
  }

  searchGames(q: string): Observable<GameSummary[]> {
    return this.http.get<GameSummary[]>(this.moeda.naUrl(`${this.api}/games/search?q=${encodeURIComponent(q)}`));
  }

  refreshGame(slug: string): Observable<{ ok: boolean; updated: number; regioesPendentes?: string[] }> {
    return this.http.post<{ ok: boolean; updated: number; regioesPendentes?: string[] }>(`${this.api}/games/${slug}/refresh`, {});
  }

  getPriceHistory(slug: string, dias = 90): Observable<PontoHistoricoPreco[]> {
    return this.http.get<PontoHistoricoPreco[]>(this.moeda.naUrl(`${this.api}/games/${slug}/historico-precos?dias=${dias}`));
  }

  getTopDeals(size = 20, sort: 'discount' | 'rank' = 'discount', type: 'all' | 'game' | 'dlc' = 'all'): Observable<TopDeal[]> {
    return this.http.get<TopDeal[]>(this.moeda.naUrl(`${this.api}/deals/top?size=${size}&sort=${sort}&type=${type}`));
  }

  /** Brindes por tempo limitado, Epic primeiro. */
  getGratuitos(): Observable<GratuitoTemporario[]> {
    return this.http.get<GratuitoTemporario[]>(this.moeda.naUrl(`${this.api}/deals/gratuitos`));
  }

  /** Free-to-play populares (completam a fileira "Gratis da semana"). */
  getSempreGratis(): Observable<TopDeal[]> {
    return this.http.get<TopDeal[]>(this.moeda.naUrl(`${this.api}/deals/gratuitos/populares`));
  }

  /** Lancamentos e pre-vendas populares com o menor preco atual, com ou sem desconto. */
  getLancamentos(): Observable<TopDeal[]> {
    return this.http.get<TopDeal[]>(this.moeda.naUrl(`${this.api}/deals/lancamentos`));
  }

  /** No site em ingles, os textos da Steam em ingles (o backend cai no portugues enquanto nao tem). */
  getGameDetails(slug: string): Observable<GameDetails> {
    const idioma = this.idioma === 'en' ? '?idioma=en' : '';
    return this.http.get<GameDetails>(`${this.api}/games/${slug}/detalhes${idioma}`);
  }

  /** Jogos do mesmo genero e popularidade parecida: links internos da pagina do jogo (SEO) e atalho pra quem le. */
  getParecidos(slug: string): Observable<GameSummary[]> {
    return this.http.get<GameSummary[]>(this.moeda.naUrl(`${this.api}/games/${slug}/parecidos`));
  }

  getSteamReviews(
    slug: string,
    options: {
      cursor?: string | null;
      ordenacao?: 'recent' | 'all' | 'updated';
      idioma?: IdiomaAvaliacoes | 'all';
    } = {}
  ): Observable<RespostaAvaliacoesSteam> {
    const params = new URLSearchParams({
      ordenacao: options.ordenacao ?? 'recent',
      idioma: options.idioma ?? this.idiomaAvaliacoes,
    });
    if (options.cursor) params.set('cursor', options.cursor);
    return this.http.get<RespostaAvaliacoesSteam>(
      `${this.api}/games/${slug}/avaliacoes/steam?${params}`
    );
  }

  async getGameAchievements(slug: string): Promise<RespostaConquistas> {
    const headers = await this.authHeadersOpcional();
    return firstValueFrom(this.http.get<RespostaConquistas>(`${this.api}/games/${slug}/conquistas${this.idioma === 'en' ? '?idioma=en' : ''}`, { headers }));
  }

  private async authHeadersOpcional(): Promise<{ Authorization: string } | undefined> {
    const { data } = await supabase.auth.getSession();
    return data.session?.access_token ? { Authorization: `Bearer ${data.session.access_token}` } : undefined;
  }
}
