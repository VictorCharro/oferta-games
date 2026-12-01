/**
 * Capturas de tela da Steam: a CDN serve a mesma imagem em varios tamanhos trocando o sufixo do nome
 * (`ss_<hash>.1920x1080.jpg` -> `.600x338.jpg` ou `.116x65.jpg`). A de 1920 pesa de 500 a 800 KB; a de
 * 600 pesa ~94 KB e a de 116 ~6 KB. Antes a galeria baixava a de 1920 inteira ate pras miniaturas de
 * 90x50 px (7,6 MB numa pagina de jogo, issue #72). URL que nao e captura da Steam volta como veio.
 */
export type TamanhoCapturaSteam = '600x338' | '116x65';

const CAPTURA_COMPLETA = /(\/ss_[0-9a-f]+)\.1920x1080(\.jpg)/;

export function miniaturaSteam(url: string, tamanho: TamanhoCapturaSteam): string {
  return url.replace(CAPTURA_COMPLETA, `$1.${tamanho}$2`);
}

/** srcset da imagem principal: o celular pega a de 600, o desktop a original. Vazio se nao e captura da Steam. */
export function srcsetCapturaSteam(url: string): string | null {
  const media = miniaturaSteam(url, '600x338');
  return media === url ? null : `${media} 600w, ${url} 1920w`;
}
