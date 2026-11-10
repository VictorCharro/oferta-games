/**
 * Cache do HTML renderizado pelo SSR (migracao da Vercel pra VM, 10/11/2026).
 *
 * Na Vercel quem guardava a resposta era a CDN, seguindo o `Cache-Control: s-maxage=...,
 * stale-while-revalidate=...` que `app.routes.server.ts` ja declara por rota (issue #22). Na VM nao
 * tem CDN: sem isto cada visita (e cada passada do Google nas 149 mil paginas) renderizaria de
 * novo no unico vCPU, competindo com a API. Aqui o proprio servidor Node guarda e segue os mesmos
 * numeros, entao as rotas nao precisam mudar.
 *
 * - Fresco (ate s-maxage): devolve a copia guardada, sem renderizar.
 * - Velho mas dentro do stale-while-revalidate: devolve a copia velha NA HORA e renderiza a nova em
 *   segundo plano. E o que mantem o site de pe enquanto a API reinicia num deploy.
 * - Fora das duas janelas: renderiza. Varios pedidos da mesma pagina ao mesmo tempo dividem UMA
 *   renderizacao (sem isso um bot pedindo a mesma URL em paralelo renderizaria N vezes).
 * - So guarda resposta 200 com `s-maxage` > 0, sem `private`/`no-store`/`set-cookie`. Erro de API sai
 *   como 503 (StatusResposta) e nunca e guardado.
 * - Limite em bytes, descartando as mais antigas primeiro, pra nao estourar a memoria do container.
 *
 * Seguro porque o HTML do SSR nunca leva dado de usuario logado (a sessao mora no navegador).
 * Nao entra no bundle do navegador: so o server.ts importa.
 */

export interface RespostaCache {
  status: number;
  cabecalhos: [string, string][];
  corpo: Uint8Array;
}

/** HIT: copia fresca. STALE: copia velha entregue enquanto renova. MISS: renderizou agora. */
export type EstadoCache = 'HIT' | 'STALE' | 'MISS';

export interface PoliticaCache {
  /** Segundos em que a copia e servida sem renderizar. */
  sMaxAge: number;
  /** Segundos extras em que a copia velha ainda pode ser servida enquanto a nova e renderizada. */
  staleWhileRevalidate: number;
}

interface Entrada {
  resposta: RespostaCache;
  expiraEm: number;
  velhaAte: number;
}

/** Le o `Cache-Control` da resposta; `null` quando ela nao pode ser guardada. */
export function lerPoliticaCache(resposta: RespostaCache): PoliticaCache | null {
  if (resposta.status !== 200) return null;
  if (resposta.cabecalhos.some(([nome]) => nome.toLowerCase() === 'set-cookie')) return null;
  const cabecalho = resposta.cabecalhos.find(([nome]) => nome.toLowerCase() === 'cache-control')?.[1];
  if (!cabecalho) return null;
  const diretivas = cabecalho.toLowerCase();
  if (/\b(private|no-store|no-cache)\b/.test(diretivas)) return null;
  const sMaxAge = Number(/\bs-maxage=(\d+)/.exec(diretivas)?.[1] ?? 0);
  if (!(sMaxAge > 0)) return null;
  const staleWhileRevalidate = Number(/\bstale-while-revalidate=(\d+)/.exec(diretivas)?.[1] ?? 0);
  return { sMaxAge, staleWhileRevalidate };
}

export class CacheHtmlSsr {
  /** Map preserva a ordem de insercao: a primeira chave e sempre a menos usada recentemente. */
  private readonly entradas = new Map<string, Entrada>();
  private readonly renderizando = new Map<string, Promise<RespostaCache>>();
  private bytes = 0;

  constructor(
    private readonly limiteBytes: number,
    private readonly agora: () => number = () => Date.now(),
    private readonly aoFalharRenovacao: (chave: string, erro: unknown) => void = () => {},
  ) {}

  get tamanhoBytes(): number {
    return this.bytes;
  }

  get quantidade(): number {
    return this.entradas.size;
  }

  async obter(
    chave: string,
    renderizar: () => Promise<RespostaCache>,
  ): Promise<{ resposta: RespostaCache; estado: EstadoCache }> {
    const agora = this.agora();
    const entrada = this.entradas.get(chave);

    if (entrada && agora < entrada.expiraEm) {
      this.tocar(chave, entrada);
      return { resposta: entrada.resposta, estado: 'HIT' };
    }

    if (entrada && agora < entrada.velhaAte) {
      this.tocar(chave, entrada);
      // Renova sem esperar. Se falhar, a copia velha continua valendo ate o fim da janela.
      this.renderizarUmaVez(chave, renderizar).catch((erro) => this.aoFalharRenovacao(chave, erro));
      return { resposta: entrada.resposta, estado: 'STALE' };
    }

    const resposta = await this.renderizarUmaVez(chave, renderizar);
    return { resposta, estado: 'MISS' };
  }

  /** Uma renderizacao por chave: quem chega no meio espera a que ja esta em andamento. */
  private renderizarUmaVez(chave: string, renderizar: () => Promise<RespostaCache>): Promise<RespostaCache> {
    const emAndamento = this.renderizando.get(chave);
    if (emAndamento) return emAndamento;

    const promessa = renderizar()
      .then((resposta) => {
        this.guardar(chave, resposta);
        return resposta;
      })
      .finally(() => this.renderizando.delete(chave));
    this.renderizando.set(chave, promessa);
    return promessa;
  }

  private guardar(chave: string, resposta: RespostaCache): void {
    const politica = lerPoliticaCache(resposta);
    const tamanho = resposta.corpo.byteLength;
    if (!politica || tamanho > this.limiteBytes) {
      // Renovacao que deixou de ser cacheavel (ex.: virou 503): a copia anterior sai, senao uma
      // pagina com erro continuaria "boa" ate o fim da janela.
      this.remover(chave);
      return;
    }
    this.remover(chave);
    const agora = this.agora();
    const expiraEm = agora + politica.sMaxAge * 1000;
    this.entradas.set(chave, { resposta, expiraEm, velhaAte: expiraEm + politica.staleWhileRevalidate * 1000 });
    this.bytes += tamanho;
    while (this.bytes > this.limiteBytes) {
      const maisAntiga = this.entradas.keys().next().value;
      if (maisAntiga === undefined) break;
      this.remover(maisAntiga);
    }
  }

  private tocar(chave: string, entrada: Entrada): void {
    this.entradas.delete(chave);
    this.entradas.set(chave, entrada);
  }

  private remover(chave: string): void {
    const entrada = this.entradas.get(chave);
    if (!entrada) return;
    this.bytes -= entrada.resposta.corpo.byteLength;
    this.entradas.delete(chave);
  }
}
