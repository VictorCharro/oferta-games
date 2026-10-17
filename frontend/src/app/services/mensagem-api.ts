import { HttpErrorResponse } from '@angular/common/http';
import { Tradutor, semTraducao } from '../i18n/traducao';

/**
 * Texto de erro que a API mandou pra mostrar ao usuario (`{"error": "..."}`, ver TratadorErrosApi
 * no backend), ou o texto padrao da tela. So usa a mensagem da API em 4xx: nesses casos ela diz o
 * que a pessoa precisa corrigir; em 5xx/rede o padrao da tela e mais util.
 *
 * <p>A API responde sempre em portugues; com `t`, a mensagem passa pelo dicionario (as do backend
 * que chegam a tela estao em i18n/en.ts, secao "Mensagens da API"). Sem traducao, sai em portugues.
 * O padrao da tela chega ja traduzido por quem chama.
 */
export function mensagemDaApi(erro: unknown, padrao: string, t: Tradutor = semTraducao): string {
  if (erro instanceof HttpErrorResponse && erro.status >= 400 && erro.status < 500) {
    const texto = (erro.error as { error?: unknown } | null)?.error;
    if (typeof texto === 'string' && texto.trim()) return t(texto);
  }
  return padrao;
}
