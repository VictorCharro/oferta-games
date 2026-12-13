/**
 * Limite de renderizacao do SSR (08/12/2026): a VM tem 1 vCPU e um robo pedindo ~5 paginas por
 * segundo saturou tudo (SSR, API e banco), com timeout e 503 pro site inteiro. Bloquear um nome por
 * vez no robots.txt chega sempre depois do estrago; isto limita o que custa caro, a renderizacao.
 * Pagina que ja esta no cache nao passa por aqui.
 *
 * - Teto de renderizacoes ao mesmo tempo, pra qualquer um. Vale tambem pro robo disfarcado de
 *   navegador, que o user-agent nao denuncia.
 * - Parte dessas vagas e so de pessoas: robo declarado nunca ocupa todas.
 * - Robo declarado tem ritmo maximo, somado entre todos. Acima dele recebe 429 na hora (os
 *   buscadores entendem como "va mais devagar"). Google, Bing e as previas de link tem ritmo
 *   separado, pra um robo faminto nao gastar a vez deles.
 * - Pessoa sem vaga espera numa fila curta; so recebe 503 se a fila lotar ou a espera estourar.
 * - Robo em teste (13/12/2026, Claude-SearchBot): ritmo proprio e baixo, contado em TODA pagina pedida
 *   (inclusive a do cache), e so renderiza com o servidor parado. Nao gasta a vez dos outros robos.
 * - Por IP (11/12/2026): quem nao se diz robo tem um ritmo generoso por endereco, pra um unico IP
 *   (proxy residencial, script) nao ocupar sozinho as vagas. Folgado de proposito por causa de NAT e
 *   rede de operadora, onde muita gente sai pelo mesmo IP.
 *
 * Nao entra no bundle do navegador: so o server.ts importa.
 */

export type TipoVisitante = 'pessoa' | 'buscador' | 'robo' | 'teste';

/** Buscadores que trazem visita e robos de previa de link (compartilhar no WhatsApp, Discord...). */
const BUSCADOR = /googlebot|google-inspectiontool|bingbot|applebot|duckduckbot|facebookexternalhit|twitterbot|discordbot|telegrambot|linkedinbot|slackbot/i;
/** Liberado em teste ate 12/01/2027 (ver doc.md): sem visita do claude.ai ate la, volta pro bloqueio. */
const EM_TESTE = /claude-searchbot/i;
const ROBO = /bot\b|crawler|spider|externalagent|webindexer|enricher|slurp/i;

export function classificarVisitante(userAgent: string | undefined): TipoVisitante {
  // CUBOT e marca de celular, nao robo.
  const texto = (userAgent ?? '').replace(/cubot/gi, '');
  if (BUSCADOR.test(texto)) return 'buscador';
  if (EM_TESTE.test(texto)) return 'teste';
  return ROBO.test(texto) ? 'robo' : 'pessoa';
}

export interface Ritmo {
  porSegundo: number;
  /** Quantas podem sair de uma vez depois de um tempo parado. */
  rajada: number;
}

export interface OpcoesLimite {
  simultaneas: number;
  /** Das simultaneas, quantas os robos (buscadores inclusos) podem ocupar. */
  simultaneasRobos: number;
  /** Quantas pessoas podem esperar vaga. */
  fila: number;
  esperaMs: number;
  /** Renderizacao travada nao pode segurar a vaga pra sempre: o site inteiro pararia. */
  tetoOcupacaoMs: number;
  robo: Ritmo;
  buscador: Ritmo;
  /** Paginas pedidas pelo robo em teste, com ou sem cache. */
  teste: Ritmo;
  /** Ritmo por IP de quem nao se diz robo (renderizacoes fora do cache). */
  pessoaPorIp: Ritmo;
  /** Teto de IPs lembrados ao mesmo tempo (os mais antigos saem primeiro). */
  maxIps: number;
}

/**
 * Medido em 08/12/2026: no uso normal os robos somam ~0,2 pagina por segundo; a queda foi com ~5.
 */
export const OPCOES_PADRAO: OpcoesLimite = {
  simultaneas: 4,
  simultaneasRobos: 2,
  fila: 30,
  esperaMs: 8_000,
  tetoOcupacaoMs: 30_000,
  robo: { porSegundo: 0.5, rajada: 10 },
  buscador: { porSegundo: 1, rajada: 20 },
  // 12 por minuto; o robots.txt ja pede 1 a cada 10 s.
  teste: { porSegundo: 0.2, rajada: 3 },
  // Medido em 09-11/12/2026: pessoa de verdade faz poucas paginas por minuto e o cache absorve a
  // maioria; 3/s com rajada de 120 (~180 por minuto) nao incomoda nem uma rede com muita gente.
  pessoaPorIp: { porSegundo: 3, rajada: 120 },
  maxIps: 10_000,
};

export class RenderizacaoRecusada extends Error {
  constructor(
    readonly status: 429 | 503,
    /** Pro cabecalho Retry-After. */
    readonly segundos: number,
  ) {
    super(`Renderizacao recusada (${status})`);
    this.name = 'RenderizacaoRecusada';
  }
}

interface Balde {
  fichas: number;
  atualizadoEm: number;
}

export class LimiteRenderizacao {
  private ativas = 0;
  private ativasRobos = 0;
  private readonly esperando: (() => void)[] = [];
  private readonly baldes: Record<'robo' | 'buscador' | 'teste', Balde>;
  /** Map guarda a ordem de insercao: o primeiro e o mais antigo. */
  private readonly baldesPorIp = new Map<string, Balde>();

  constructor(
    private readonly opcoes: OpcoesLimite = OPCOES_PADRAO,
    private readonly agora: () => number = () => Date.now(),
  ) {
    this.baldes = {
      robo: { fichas: opcoes.robo.rajada, atualizadoEm: agora() },
      buscador: { fichas: opcoes.buscador.rajada, atualizadoEm: agora() },
      teste: { fichas: opcoes.teste.rajada, atualizadoEm: agora() },
    };
  }

  /**
   * Chamar em toda pagina pedida, antes do cache: segura o robo em teste mesmo quando nao ha nada pra
   * renderizar. Os demais passam direto.
   */
  admitir(userAgent: string | undefined): void {
    if (classificarVisitante(userAgent) === 'teste') this.gastarFicha('teste');
  }

  async executar<T>(userAgent: string | undefined, renderizar: () => Promise<T>, ip?: string): Promise<T> {
    const tipo = classificarVisitante(userAgent);
    const robo = tipo !== 'pessoa';
    if (tipo === 'pessoa') {
      if (ip) this.gastarFichaDoIp(ip);
      await this.ocuparComoPessoa();
    } else {
      this.ocuparComoRobo(tipo);
    }

    let ocupando = true;
    const liberar = () => {
      if (!ocupando) return;
      ocupando = false;
      clearTimeout(teto);
      if (robo) this.ativasRobos--;
      this.liberarVaga();
    };
    const teto = setTimeout(liberar, this.opcoes.tetoOcupacaoMs);

    try {
      return await renderizar();
    } finally {
      liberar();
    }
  }

  private gastarFichaDoIp(ip: string): void {
    const { porSegundo, rajada } = this.opcoes.pessoaPorIp;
    const agora = this.agora();
    let balde = this.baldesPorIp.get(ip);
    if (balde) {
      this.baldesPorIp.delete(ip);
      balde.fichas = Math.min(rajada, balde.fichas + ((agora - balde.atualizadoEm) / 1000) * porSegundo);
      balde.atualizadoEm = agora;
    } else {
      balde = { fichas: rajada, atualizadoEm: agora };
      while (this.baldesPorIp.size >= this.opcoes.maxIps) {
        this.baldesPorIp.delete(this.baldesPorIp.keys().next().value as string);
      }
    }
    // Reinserir move o IP pro fim: sai primeiro quem esta parado ha mais tempo.
    this.baldesPorIp.set(ip, balde);
    if (balde.fichas < 1) {
      throw new RenderizacaoRecusada(429, Math.max(5, Math.ceil((1 - balde.fichas) / porSegundo)));
    }
    balde.fichas--;
  }

  private ocuparComoRobo(tipo: 'robo' | 'buscador' | 'teste'): void {
    const { simultaneas, simultaneasRobos } = this.opcoes;
    // O robo em teste so entra com o servidor parado; o ritmo dele ja foi cobrado em admitir().
    const cheio = tipo === 'teste' ? this.ativas > 0 : this.ativas >= simultaneas || this.ativasRobos >= simultaneasRobos;
    if (cheio) {
      throw new RenderizacaoRecusada(429, 30);
    }
    if (tipo !== 'teste') this.gastarFicha(tipo);
    this.ativas++;
    this.ativasRobos++;
  }

  private gastarFicha(tipo: 'robo' | 'buscador' | 'teste'): void {
    const { porSegundo, rajada } = this.opcoes[tipo];
    const balde = this.baldes[tipo];
    const agora = this.agora();
    balde.fichas = Math.min(rajada, balde.fichas + ((agora - balde.atualizadoEm) / 1000) * porSegundo);
    balde.atualizadoEm = agora;
    if (balde.fichas < 1) {
      throw new RenderizacaoRecusada(429, Math.max(30, Math.ceil((1 - balde.fichas) / porSegundo)));
    }
    balde.fichas--;
  }

  private ocuparComoPessoa(): Promise<void> {
    if (this.ativas < this.opcoes.simultaneas) {
      this.ativas++;
      return Promise.resolve();
    }
    if (this.esperando.length >= this.opcoes.fila) {
      return Promise.reject(new RenderizacaoRecusada(503, 5));
    }
    return new Promise((resolve, reject) => {
      const entrar = () => {
        clearTimeout(desistencia);
        resolve();
      };
      const desistencia = setTimeout(() => {
        this.esperando.splice(this.esperando.indexOf(entrar), 1);
        reject(new RenderizacaoRecusada(503, 5));
      }, this.opcoes.esperaMs);
      this.esperando.push(entrar);
    });
  }

  /** A vaga vai direto pra quem esta na fila (a contagem nao muda); sem fila, fica livre. */
  private liberarVaga(): void {
    const proximo = this.esperando.shift();
    if (proximo) proximo();
    else this.ativas--;
  }
}
