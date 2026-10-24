import type { GameDetails } from '../../services/game';
import { Tradutor, semTraducao } from '../../i18n/traducao';

/**
 * Texto da secao "Sobre {jogo}" na aba Precos (20/10/2026).
 *
 * <p>Antes, a descricao do jogo so aparecia na aba "Sobre": ela chegava do servidor, mas ficava de
 * fora do HTML ate alguem clicar. Pro Google, a pagina era so nome + tabela de precos (~600
 * caracteres, quase tudo botao) e quase igual a das outras dezenas de milhares de paginas, o que
 * pesa pra "rastreada, mas nao indexada". Aqui sai um trecho da descricao e uma frase com os dados
 * do jogo, ja no HTML do servidor.
 */

/** Texto corrido, sem tags, cortado numa palavra e com reticencias. Vazio quando nao ha texto. */
export function trechoDescricao(texto: string | null | undefined, max: number): string {
  const limpo = (texto ?? '').replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim();
  if (limpo.length <= max) return limpo;
  const ultimoEspaco = limpo.lastIndexOf(' ', max);
  const corte = ultimoEspaco > max * 0.6 ? ultimoEspaco : max;
  return limpo.slice(0, corte).replace(/[\s.,;:!?\-–—]+$/, '') + '…';
}

/** A descricao curta da Steam e o melhor texto; se vier curta demais, usa o comeco da completa. */
export function textoDoSobre(detalhes: GameDetails | null, max: number): string {
  if (!detalhes) return '';
  const curta = detalhes.descricao?.trim() ?? '';
  const base = curta.length >= 60 ? curta : (detalhes.sobreCompleto?.trim() || curta);
  return trechoDescricao(base, max);
}

/**
 * Uma frase com o que sabemos do jogo ("X e um jogo de Acao, Indie, desenvolvido por Y, lancado em
 * Z."). Pedacos montados ja traduzidos: cada um e uma chave propria, porque a ordem da frase muda
 * entre idiomas. Vazia quando nao ha nenhum dado alem do nome: a frase so repetiria o titulo.
 */
export function resumoDoJogo(titulo: string, detalhes: GameDetails | null, t: Tradutor = semTraducao): string {
  if (!detalhes) return '';
  const generos = (detalhes.generos ?? []).slice(0, 3).join(', ');
  const desenvolvedora = detalhes.desenvolvedores?.[0];
  const data = detalhes.dataLancamento;
  if (!generos && !desenvolvedora && !data) return '';
  const partes = [generos ? t('{titulo} é um jogo de {generos}', { titulo, generos }) : t('{titulo} é um jogo', { titulo })];
  if (desenvolvedora) partes.push(t('desenvolvido por {desenvolvedora}', { desenvolvedora }));
  if (data) partes.push(t('lançado em {data}', { data }));
  return partes.join(', ') + '.';
}
