import { Tradutor, semTraducao } from '../i18n/traducao';

/**
 * Texto do aviso ao salvar o monitoramento de um jogo (26/09/2026). Um lugar so pra card, pagina do
 * jogo e card de monitorados dizerem a mesma coisa.
 *
 * O aviso diz o que muda pra pessoa (quando ela vai ser avisada), nao so "salvo". Sem meta, o alerta
 * vem quando o preco cai de forma relevante; com meta, quando chega nela (ver doc.md, "Jogos
 * Monitorados").
 *
 * @param jaMonitorava se o jogo ja estava nos monitorados antes deste salvar (entao e edicao de meta)
 * @param meta valor em reais, ou null quando a pessoa deixou sem meta
 * @param t traducao (ver i18n/traducao.ts); sem ela, portugues
 * @param formatar formato do valor da meta (moeda escolhida, ver i18n/moeda.ts); sem ele, real
 */
export function mensagemMeta(titulo: string, jaMonitorava: boolean, meta: number | null, t: Tradutor = semTraducao,
    formatar: (valor: number) => string = valor => valor.toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' })): string {
  const valor = meta != null ? formatar(meta) : null;
  if (!jaMonitorava) {
    return valor
      ? t('Monitorando {titulo}: você será avisado quando chegar a {valor}.', { titulo, valor })
      : t('Monitorando {titulo}: você será avisado quando o preço cair.', { titulo });
  }
  return valor
    ? t('Meta de {titulo} atualizada para {valor}.', { titulo, valor })
    : t('Meta de {titulo} removida. Você continua sendo avisado quando o preço cair.', { titulo });
}
