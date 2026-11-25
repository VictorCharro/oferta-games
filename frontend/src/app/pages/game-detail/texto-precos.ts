import type { PontoHistoricoPreco } from '../../services/game';
import { Tradutor, semTraducao } from '../../i18n/traducao';

/**
 * Texto unico da pagina do jogo (25/11/2026): o preco de agora em cada loja, em frase, e um FAQ
 * curto com o menor preco, o desconto e o piso de 90 dias. A tabela ja mostra os numeros, mas um
 * paragrafo e perguntas em texto sao o que o Google consegue citar. So entra o que as ofertas e o
 * historico realmente dizem.
 */
export interface OfertaParaTexto {
  storeName: string;
  price: number;
  regularPrice: number;
}

export interface PerguntaFrequente {
  pergunta: string;
  resposta: string;
}

function ofertasValidas(ofertas: OfertaParaTexto[]): OfertaParaTexto[] {
  return ofertas.filter(o => o.storeName && o.price != null && o.price >= 0);
}

function descontoDe(oferta: OfertaParaTexto): number {
  if (!(oferta.regularPrice > oferta.price)) return 0;
  return Math.round((1 - oferta.price / oferta.regularPrice) * 100);
}

function melhorOferta(ofertas: OfertaParaTexto[]): OfertaParaTexto | null {
  const validas = ofertasValidas(ofertas);
  if (!validas.length) return null;
  return validas.reduce((a, b) => (b.price < a.price ? b : a));
}

function juntar(partes: string[], t: Tradutor): string {
  if (partes.length <= 1) return partes[0] ?? '';
  return t('{lista} e {ultimo}', { lista: partes.slice(0, -1).join(', '), ultimo: partes[partes.length - 1] });
}

function trechoDaLoja(oferta: OfertaParaTexto, formatar: (valor: number) => string, t: Tradutor): string {
  if (oferta.price === 0) return t('grátis na {loja}', { loja: oferta.storeName });
  const desconto = descontoDe(oferta);
  const preco = formatar(oferta.price);
  return desconto >= 1
    ? t('{preco} na {loja} (-{pct}%)', { preco, loja: oferta.storeName, pct: desconto })
    : t('{preco} na {loja}', { preco, loja: oferta.storeName });
}

export function textoPrecosPorLoja(
  titulo: string,
  ofertas: OfertaParaTexto[],
  formatar: (valor: number) => string,
  t: Tradutor = semTraducao,
): string {
  const ordenadas = [...ofertasValidas(ofertas)].sort((a, b) => a.price - b.price || a.storeName.localeCompare(b.storeName));
  if (!ordenadas.length) return '';
  return t('Preços de {titulo} agora: {lista}.', {
    titulo,
    lista: juntar(ordenadas.map(o => trechoDaLoja(o, formatar, t)), t),
  });
}

export function perguntasDoJogo(
  dados: { titulo: string; ofertas: OfertaParaTexto[]; historico: PontoHistoricoPreco[] },
  formatar: (valor: number) => string,
  locale: string,
  t: Tradutor = semTraducao,
): PerguntaFrequente[] {
  const melhor = melhorOferta(dados.ofertas);
  if (!melhor) return [];
  const lojas = new Set(ofertasValidas(dados.ofertas).map(o => o.storeName.toLowerCase())).size;
  const perguntas: PerguntaFrequente[] = [];

  perguntas.push({
    pergunta: t('Qual é o menor preço de {titulo} hoje?', { titulo: dados.titulo }),
    resposta: melhor.price === 0
      ? t('{titulo} está de graça na {loja}.', { titulo: dados.titulo, loja: melhor.storeName })
      : lojas > 1
        ? t('{titulo} sai por {preco} na {loja}, o menor entre {n} lojas.', {
          titulo: dados.titulo, preco: formatar(melhor.price), loja: melhor.storeName, n: lojas,
        })
        : t('{titulo} sai por {preco} na {loja}.', {
          titulo: dados.titulo, preco: formatar(melhor.price), loja: melhor.storeName,
        }),
  });

  const desconto = descontoDe(melhor);
  perguntas.push({
    pergunta: t('{titulo} está em promoção?', { titulo: dados.titulo }),
    resposta: melhor.price === 0
      ? t('Sim. {titulo} está de graça na {loja}.', { titulo: dados.titulo, loja: melhor.storeName })
      : desconto >= 1
        ? t('Sim. Na {loja} o desconto é de {pct}%: de {regular} por {preco}.', {
          loja: melhor.storeName, pct: desconto, regular: formatar(melhor.regularPrice), preco: formatar(melhor.price),
        })
        : t('Não. Na {loja} o preço é {preco}, sem desconto sobre o valor de tabela.', {
          loja: melhor.storeName, preco: formatar(melhor.price),
        }),
  });

  const noventaDias = respostaNoventaDias(dados.historico, melhor.price, formatar, locale, t);
  if (noventaDias) {
    perguntas.push({
      pergunta: t('Qual foi o menor preço de {titulo} nos últimos 90 dias?', { titulo: dados.titulo }),
      resposta: noventaDias,
    });
  }
  return perguntas;
}

function respostaNoventaDias(
  historico: PontoHistoricoPreco[],
  melhorPreco: number,
  formatar: (valor: number) => string,
  locale: string,
  t: Tradutor,
): string {
  const pontos = historico.filter(p => Number.isFinite(Number(p.price)));
  if (!pontos.length) return '';
  const minimoDoHistorico = Math.min(...pontos.map(p => Number(p.price)));
  const minimo = Math.min(minimoDoHistorico, melhorPreco);
  const acima = minimo > 0 ? Math.round((melhorPreco / minimo - 1) * 100) : 0;
  const minimoFmt = formatar(minimo);
  if (acima < 1) return t('{minimo}, e esse também é o menor preço dos últimos 90 dias.', { minimo: minimoFmt });

  const pontoMinimo = [...pontos].reverse().find(p => Number(p.price) === minimoDoHistorico);
  const data = pontoMinimo ? new Date(pontoMinimo.capturadoEm) : null;
  const quando = data && !Number.isNaN(data.getTime())
    ? data.toLocaleDateString(locale, { day: 'numeric', month: 'long' })
    : '';
  if (quando && pontoMinimo?.lojaNome) {
    return t('{minimo}, em {data}, na {loja}. Hoje está {pct}% acima.', {
      minimo: minimoFmt, data: quando, loja: pontoMinimo.lojaNome, pct: acima,
    });
  }
  if (quando) return t('{minimo}, em {data}. Hoje está {pct}% acima.', { minimo: minimoFmt, data: quando, pct: acima });
  return t('{minimo}. Hoje está {pct}% acima.', { minimo: minimoFmt, pct: acima });
}
