import type { Offer } from '../../services/game';
import { Tradutor, semTraducao } from '../../i18n/traducao';

/**
 * Titulo e descricao da pagina do jogo no resultado do Google (05/10/2026).
 *
 * <p>Antes o titulo era so o nome ("Digseum | Oferta Games", e o Google ainda cortava o sufixo) e a
 * descricao era generica ("Compare o preco de X nas melhores lojas..."): nada no resultado dizia
 * por que clicar. Agora o titulo ja traz o preco e o desconto, que e o que quem pesquisa um jogo
 * quer saber, e a descricao diz em qual loja esta, quanto custava e o que o site faz a mais
 * (comparar lojas, historico, alerta). Precos na moeda escolhida (ver i18n/moeda.ts).
 *
 * <p>O SeoService poe o " | Oferta Games" no fim; o titulo daqui fica curto o bastante pra o preco
 * caber nos ~60 caracteres que o Google mostra.
 */

/** Desconto minimo pra aparecer no titulo: 1% ou 2% de "promocao" mais confunde que ajuda. */
const DESCONTO_MINIMO_NO_TITULO = 5;

export interface ResumoPreco {
  melhor: Offer;
  /** Desconto da melhor oferta sobre o preco regular dela, em %; 0 sem desconto. */
  desconto: number;
  /** Quantas lojas tem oferta. */
  lojas: number;
}

export function resumoPreco(ofertas: Offer[]): ResumoPreco | null {
  const validas = ofertas.filter(o => o.price != null && o.price >= 0);
  if (!validas.length) return null;
  const melhor = validas.reduce((a, b) => (b.price < a.price ? b : a));
  const desconto = melhor.regularPrice && melhor.regularPrice > melhor.price
    ? Math.round((1 - melhor.price / melhor.regularPrice) * 100)
    : 0;
  return { melhor, desconto, lojas: new Set(validas.map(o => o.storeName)).size };
}

/** Formato padrao (testes e chamadas antigas): real. A pagina passa o da moeda escolhida. */
function reais(valor: number): string {
  return valor.toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
}

export function tituloSeoJogo(titulo: string, ofertas: Offer[], t: Tradutor = semTraducao, formatar: (valor: number) => string = reais): string {
  const resumo = resumoPreco(ofertas);
  if (!resumo) return t('{titulo}: preços e promoções', { titulo });
  if (resumo.melhor.price === 0) return t('{titulo} grátis', { titulo });
  const preco = formatar(resumo.melhor.price);
  return resumo.desconto >= DESCONTO_MINIMO_NO_TITULO
    ? t('{titulo} a partir de {preco} (-{desconto}%)', { titulo, preco, desconto: resumo.desconto })
    : t('{titulo} a partir de {preco}', { titulo, preco });
}

export function descricaoSeoJogo(titulo: string, ofertas: Offer[], t: Tradutor = semTraducao, formatar: (valor: number) => string = reais): string {
  const resumo = resumoPreco(ofertas);
  if (!resumo) {
    return t('Compare o preço de {titulo} nas principais lojas, veja o histórico e seja avisado quando entrar em promoção.', { titulo });
  }
  const { melhor, desconto, lojas } = resumo;
  // Pedacos montados ja traduzidos: cada um e uma chave propria (a ordem da frase muda entre idiomas).
  const loja = melhor.storeName ? ' ' + t('na {loja}', { loja: melhor.storeName }) : '';
  if (melhor.price === 0) {
    return t('{titulo} está de graça{loja}. Veja o histórico de preço e seja avisado das próximas promoções.', { titulo, loja });
  }
  const antes = desconto > 0 ? ' ' + t('(de {preco}, -{desconto}%)', { preco: formatar(melhor.regularPrice), desconto }) : '';
  const fim = lojas > 1
    ? t('Compare {n} lojas, veja o histórico de preço e seja avisado quando baixar.', { n: lojas })
    : t('Veja o histórico de preço e seja avisado quando baixar.');
  return t('{titulo} por {preco}{loja}{antes}.', { titulo, preco: formatar(melhor.price), loja, antes }) + ' ' + fim;
}
