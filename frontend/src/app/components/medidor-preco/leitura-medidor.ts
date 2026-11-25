/**
 * Onde o preco de hoje esta entre o menor e o maior preco dos ultimos 90 dias (medidor de preco,
 * 24/11/2026). E a leitura que responde "vale comprar agora?", com o dado que so o site tem.
 */
export type EstadoMedidor = 'minimo' | 'perto' | 'acima' | 'estavel';

export interface LeituraMedidor {
  /** 0 (menor preco do periodo) a 100 (maior). */
  posicao: number;
  minimo: number;
  maximo: number;
  /** Quanto o preco de hoje esta acima do menor, em % inteiro. */
  percentualAcima: number;
  estado: EstadoMedidor;
}

/** Ate este percentual acima do minimo o preco ainda conta como "perto" (verde). */
const LIMITE_PERTO = 10;

/**
 * @param historico precos do periodo (price_history: uma linha quando o menor preco muda)
 * @param atual melhor preco entre as ofertas de agora; sem ele vale o ultimo do historico
 */
export function lerMedidor(historico: number[], atual: number | null | undefined): LeituraMedidor | null {
  const precos = historico.map(Number).filter(p => Number.isFinite(p) && p > 0);
  if (!precos.length) return null;
  const hoje = atual != null && Number.isFinite(Number(atual)) && Number(atual) > 0 ? Number(atual) : precos[precos.length - 1];
  // O historico pode estar um ciclo atrasado: o preco de hoje sempre entra na faixa.
  const minimo = Math.min(...precos, hoje);
  const maximo = Math.max(...precos, hoje);
  const percentualAcima = Math.round((hoje / minimo - 1) * 100);

  // Variacao menor que 1% no periodo inteiro: nao ha faixa pra mostrar posicao.
  if ((maximo - minimo) / minimo < 0.01) return { posicao: 0, minimo, maximo, percentualAcima: 0, estado: 'estavel' };

  const posicao = Math.min(100, Math.max(0, ((hoje - minimo) / (maximo - minimo)) * 100));
  const estado: EstadoMedidor = percentualAcima < 1 ? 'minimo' : percentualAcima <= LIMITE_PERTO ? 'perto' : 'acima';
  return { posicao, minimo, maximo, percentualAcima, estado };
}
