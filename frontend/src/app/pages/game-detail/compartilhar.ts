import { Tradutor } from '../../i18n/traducao';

/** De onde o link foi compartilhado: vira `utm_source` pra medir no Umami. */
export type OrigemCompartilhamento = 'nativo' | 'whatsapp' | 'telegram' | 'copiar';

/**
 * Link publico da pagina com os parametros de campanha (10/12/2026). O canonical continua sendo o
 * endereco sem query: o SeoService o monta a partir do path, nunca da URL do navegador. No cache do
 * SSR os UTM sao parametros desconhecidos (ver chave-cache-html.ts), entao todas as origens dividem
 * a mesma copia de HTML em vez de renderizar uma pagina por valor.
 */
export function urlDeCompartilhamento(url: string, origem: OrigemCompartilhamento): string {
  const separador = url.includes('?') ? '&' : '?';
  return `${url}${separador}utm_source=${origem}&utm_medium=compartilhar`;
}

/** Texto do compartilhamento: nome do jogo e, quando a pagina mostra preco, o menor preco. */
export function textoDeCompartilhamento(titulo: string, preco: string | null, t: Tradutor): string {
  return preco
    ? t('Confira {titulo} por {preco} no Oferta Games.', { titulo, preco })
    : t('Confira {titulo} no Oferta Games.', { titulo });
}

/** Link do WhatsApp com texto + URL (o WhatsApp junta tudo no campo de mensagem). */
export function linkWhatsApp(texto: string, url: string): string {
  return `https://wa.me/?text=${encodeURIComponent(`${texto} ${url}`)}`;
}

/** Link do Telegram: URL e texto separados, como a API de compartilhar espera. */
export function linkTelegram(texto: string, url: string): string {
  return `https://t.me/share/url?url=${encodeURIComponent(url)}&text=${encodeURIComponent(texto)}`;
}
