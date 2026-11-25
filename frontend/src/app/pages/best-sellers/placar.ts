import type { JogoPopular } from '../../services/game';
import { lerMedidor } from '../../components/medidor-preco/leitura-medidor';

/** Regras do placar de Mais Vendidos (25/11/2026), separadas da tela pra serem testadas. */
export type FiltroPlacar = 'todos' | 'promocao' | 'ate-limite' | 'gratis' | 'menor-preco';

export interface LinhaPlacar {
  jogo: JogoPopular;
  /** Posicao na popularidade (1 = primeiro). Nao muda quando um filtro esta ligado. */
  posicao: number;
  preco: number | null;
  precoRegular: number | null;
  desconto: number;
  gratis: boolean;
  /** [menor, maior] dos 90 dias, pro medidor; vazio sem historico. */
  faixa: number[];
  noMenorPreco: boolean;
}

const numero = (valor: number | string | null | undefined): number | null => {
  if (valor == null || valor === '') return null;
  const n = Number(valor);
  return Number.isFinite(n) ? n : null;
};

export function montarLinhas(jogos: JogoPopular[]): LinhaPlacar[] {
  return jogos.map((jogo, indice) => {
    const preco = numero(jogo.minPrice);
    const regular = numero(jogo.regularPrice);
    const gratis = preco === 0;
    const desconto = preco != null && preco > 0 && regular != null && regular > preco ? Math.round((1 - preco / regular) * 100) : 0;
    const minimo = numero(jogo.minimo90d);
    const maximo = numero(jogo.maximo90d);
    const faixa = !gratis && minimo != null && maximo != null ? [minimo, maximo] : [];
    // "Menor preco" so quando houve variacao: preco parado nos 90 dias e "estavel", nao uma chance.
    const noMenorPreco = faixa.length > 0 && lerMedidor(faixa, preco)?.estado === 'minimo';
    return { jogo, posicao: indice + 1, preco, precoRegular: desconto > 0 ? regular : null, desconto, gratis, faixa, noMenorPreco };
  });
}

export function filtrarLinhas(linhas: LinhaPlacar[], filtro: FiltroPlacar, limitePreco: number): LinhaPlacar[] {
  switch (filtro) {
    case 'promocao': return linhas.filter(l => l.desconto > 0);
    // Gratis tem o proprio filtro: "ate R$ 50" e pra quem quer comprar.
    case 'ate-limite': return linhas.filter(l => l.preco != null && l.preco > 0 && l.preco <= limitePreco);
    case 'gratis': return linhas.filter(l => l.gratis);
    case 'menor-preco': return linhas.filter(l => l.noMenorPreco);
    default: return linhas;
  }
}
