import type { PontoHistoricoPreco } from '../../services/game';
import { Tradutor, semTraducao } from '../../i18n/traducao';

/**
 * Texto de preco da pagina do jogo, embaixo do grafico (23/11/2026).
 *
 * <p>Por que existe: a descricao do jogo vem da Steam e existe em dezenas de sites; o que e so nosso
 * e o preco em reais comparado entre lojas, com historico. Ate aqui o unico texto disso era uma linha
 * ("menor preco dos ultimos 90 dias"). Num teste com amostras do Search Console (23/11/2026), nenhuma
 * caracteristica de conteudo (detalhes da Steam, reviews, lojas) separava as paginas indexadas das
 * "rastreadas, mas nao indexadas": a aposta e dar a cada pagina um texto que nenhuma outra tem.
 * Hipotese, nao resultado: medir de novo em cerca de 4 semanas.
 *
 * <p>So entra o que o historico garante. {@code price_history} guarda uma linha quando o menor preco
 * MUDA, nao um ponto por dia: uma "media" ficaria enviesada (um preco que durou 3 meses pesaria o mesmo
 * que um que durou 1 dia), entao nao ha media aqui: so o menor preco (quando e em que loja) e a distancia
 * dele. Tambem nao conta "quantas vezes o preco mudou": o melhor preco oscila entre lojas por centavos e o
 * numero (54 vezes) so soava a ruido. Pedacos montados ja traduzidos, cada um com chave propria, porque a ordem da
 * frase muda entre idiomas (mesmo padrao de {@code resumoDoJogo}).
 */
export interface DadosResumoPreco {
  titulo: string;
  /** Melhor preco entre as ofertas de agora. */
  melhorPreco: number | null;
  melhorLoja: string | null;
  totalLojas: number;
  /** Preco regular da melhor oferta; so conta quando e maior que o de hoje (senao nao ha desconto). */
  precoRegular: number | null;
  /** Historico dos ultimos 90 dias, do mais antigo pro mais novo. */
  historico: PontoHistoricoPreco[];
}

export function resumoDePreco(
  dados: DadosResumoPreco,
  formatar: (valor: number) => string,
  locale: string,
  t: Tradutor = semTraducao,
): string {
  const frases: string[] = [];
  const { titulo, melhorPreco, melhorLoja, totalLojas, precoRegular, historico } = dados;

  if (melhorPreco != null && melhorLoja) {
    frases.push(totalLojas > 1
      ? t('{titulo} está em {preco} na {loja}, a melhor entre {n} lojas.', { titulo, preco: formatar(melhorPreco), loja: melhorLoja, n: totalLojas })
      : t('{titulo} está em {preco} na {loja}.', { titulo, preco: formatar(melhorPreco), loja: melhorLoja }));
  }

  // Desconto sobre o preco regular da propria oferta. So com desconto de verdade (1% ou mais).
  if (melhorPreco != null && precoRegular != null && precoRegular > melhorPreco) {
    const desconto = Math.round((1 - melhorPreco / precoRegular) * 100);
    if (desconto >= 1) {
      frases.push(t('O preço regular é {regular}, então o desconto é de {pct}%.', { regular: formatar(precoRegular), pct: desconto }));
    }
  }

  const pontos = historico.filter(p => Number.isFinite(Number(p.price)));
  if (!pontos.length) return frases.join(' ');

  const minimoDoHistorico = Math.min(...pontos.map(p => Number(p.price)));
  // O historico pode estar um ciclo atrasado em relacao as ofertas: se o preco de agora ja e menor, ele e o minimo.
  const minimo = melhorPreco != null ? Math.min(minimoDoHistorico, melhorPreco) : minimoDoHistorico;
  const atual = melhorPreco ?? Number(pontos[pontos.length - 1].price);
  const acima = minimo > 0 ? Math.round((atual / minimo - 1) * 100) : 0;

  // No menor preco do periodo: uma frase curta. Repetir "o menor preco foi R$ X em hoje, na mesma loja"
  // logo depois de "esta em R$ X na mesma loja" so diria a mesma coisa duas vezes.
  if (acima < 1) {
    frases.push(t('É o menor preço dos últimos 90 dias.'));
    return frases.join(' ');
  }

  // O ponto mais recente com esse preco: e quando ele chegou la na ultima vez.
  const pontoMinimo = [...pontos].reverse().find(p => Number(p.price) === minimoDoHistorico);
  const data = pontoMinimo ? new Date(pontoMinimo.capturadoEm) : null;
  const quando = data && !Number.isNaN(data.getTime()) ? data.toLocaleDateString(locale, { day: 'numeric', month: 'long' }) : '';
  const parametros = { minimo: formatar(minimo), data: quando, loja: pontoMinimo?.lojaNome ?? '' };
  if (quando) {
    frases.push(pontoMinimo?.lojaNome
      ? t('Nos últimos 90 dias, o menor preço foi {minimo} em {data}, na {loja}.', parametros)
      : t('Nos últimos 90 dias, o menor preço foi {minimo} em {data}.', parametros));
  } else {
    frases.push(t('Nos últimos 90 dias, o menor preço foi {minimo}.', parametros));
  }
  frases.push(t('Hoje está {pct}% acima do menor preço do período.', { pct: acima }));

  return frases.join(' ');
}
