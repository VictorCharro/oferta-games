import type { Offer } from '../../services/game';

/**
 * Titulo e descricao da pagina do jogo no resultado do Google (05/10/2026).
 *
 * <p>Antes o titulo era so o nome ("Digseum | Oferta Games", e o Google ainda cortava o sufixo) e a
 * descricao era generica ("Compare o preco de X nas melhores lojas..."): nada no resultado dizia
 * por que clicar. Agora o titulo ja traz o preco e o desconto, que e o que quem pesquisa um jogo
 * quer saber, e a descricao diz em qual loja esta, quanto custava e o que o site faz a mais
 * (comparar lojas, historico, alerta). Precos em pt-BR, igual ao resto do site.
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

function reais(valor: number): string {
  return valor.toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });
}

export function tituloSeoJogo(titulo: string, ofertas: Offer[]): string {
  const resumo = resumoPreco(ofertas);
  if (!resumo) return `${titulo}: preços e promoções`;
  if (resumo.melhor.price === 0) return `${titulo} grátis`;
  const desconto = resumo.desconto >= DESCONTO_MINIMO_NO_TITULO ? ` (-${resumo.desconto}%)` : '';
  return `${titulo} a partir de ${reais(resumo.melhor.price)}${desconto}`;
}

export function descricaoSeoJogo(titulo: string, ofertas: Offer[]): string {
  const resumo = resumoPreco(ofertas);
  if (!resumo) {
    return `Compare o preço de ${titulo} nas principais lojas, veja o histórico e seja avisado quando entrar em promoção.`;
  }
  const { melhor, desconto, lojas } = resumo;
  const loja = melhor.storeName ? ` na ${melhor.storeName}` : '';
  if (melhor.price === 0) {
    return `${titulo} está de graça${loja}. Veja o histórico de preço e seja avisado das próximas promoções.`;
  }
  const antes = desconto > 0 ? ` (de ${reais(melhor.regularPrice)}, -${desconto}%)` : '';
  const comparar = lojas > 1 ? `Compare ${lojas} lojas, veja` : 'Veja';
  return `${titulo} por ${reais(melhor.price)}${loja}${antes}. ${comparar} o histórico de preço e seja avisado quando baixar.`;
}
