/**
 * Regras dos jogos de graca por tempo limitado (aba Gratuitos e "Gratis da semana" da Home).
 * A lista vem de /api/deals/gratuitos: so jogo pago que esta a preco zero, sem free-to-play.
 */
import type { GratuitoTemporario, TopDeal } from './game';

/** Cartoes na fileira "Gratis da semana" da Home. */
export const CARTOES_DA_HOME = 15;

/** Brinde "da semana": virou gratis ha no maximo isto. A Epic troca toda quinta. */
export const DIAS_DA_SEMANA = 10;

export function ehDaEpic(loja: string | null | undefined): boolean {
  return /^epic/i.test(loja ?? '');
}

/** So o que ficou de graca nos ultimos {@link DIAS_DA_SEMANA} dias, com a Epic primeiro. */
export function gratisDaSemana(lista: readonly GratuitoTemporario[], agora = Date.now()): GratuitoTemporario[] {
  const limite = agora - DIAS_DA_SEMANA * 24 * 60 * 60 * 1000;
  return lista
    .filter(jogo => Date.parse(jogo.desde) >= limite)
    .sort((a, b) => Number(ehDaEpic(b.storeName)) - Number(ehDaEpic(a.storeName)));
}

/**
 * Fileira "Gratis da semana" da Home: os brindes (Epic primeiro) e, pra completar, os sempre
 * gratuitos populares, sem repetir jogo.
 */
export function completarFileira(brindes: readonly TopDeal[], populares: readonly TopDeal[]): TopDeal[] {
  const usados = new Set(brindes.map(jogo => jogo.slug));
  return [...brindes, ...populares.filter(jogo => !usados.has(jogo.slug))].slice(0, CARTOES_DA_HOME);
}

/**
 * Divide a aba Gratuitos, so com brinde de verdade desta semana: os da Epic numa secao e os das
 * outras lojas em outra.
 */
export function separarGratuitos(
  temporarios: readonly GratuitoTemporario[],
  agora = Date.now(),
): { epic: GratuitoTemporario[]; outros: GratuitoTemporario[] } {
  const semana = gratisDaSemana(temporarios, agora);
  return {
    epic: semana.filter(jogo => ehDaEpic(jogo.storeName)),
    outros: semana.filter(jogo => !ehDaEpic(jogo.storeName)),
  };
}
