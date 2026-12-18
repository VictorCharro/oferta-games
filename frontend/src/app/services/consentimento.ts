import { Injectable, PLATFORM_ID, inject, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';

/**
 * Aviso de cookies e consentimento (17/12/2026, LGPD).
 *
 * O site nao usa cookie: a sessao do login e as preferencias ficam no armazenamento local do
 * navegador, e sao essenciais (sem elas nao da pra entrar nem lembrar o filtro escolhido). A unica
 * coisa opcional sao as estatisticas de acesso do Umami, que so contam a visita depois do "Aceitar".
 *
 * A escolha fica em localStorage (CHAVE_CONSENTIMENTO) e e lida tambem por public/filtro-acessos.js,
 * que roda antes do Angular e barra o envio ao Umami enquanto a pessoa nao aceitar. Mudar a chave, o
 * formato ou o nome do evento aqui exige mudar la tambem.
 */
export type EscolhaConsentimento = 'todos' | 'essenciais';

export const CHAVE_CONSENTIMENTO = 'oferta-games-consentimento';
export const EVENTO_CONSENTIMENTO = 'oferta-games:consentimento';
/** Sobe quando o que o aviso pede muda (novo tipo de dado opcional): todo mundo responde de novo. */
export const VERSAO_CONSENTIMENTO = 1;

interface ConsentimentoSalvo {
  escolha: EscolhaConsentimento;
  versao: number;
  em: string;
}

export function lerConsentimento(armazenamento: Pick<Storage, 'getItem'>): EscolhaConsentimento | null {
  try {
    const salvo = JSON.parse(armazenamento.getItem(CHAVE_CONSENTIMENTO) ?? 'null') as ConsentimentoSalvo | null;
    if (!salvo || salvo.versao !== VERSAO_CONSENTIMENTO) return null;
    return salvo.escolha === 'todos' || salvo.escolha === 'essenciais' ? salvo.escolha : null;
  } catch {
    return null;
  }
}

@Injectable({ providedIn: 'root' })
export class ConsentimentoService {
  private readonly noNavegador = isPlatformBrowser(inject(PLATFORM_ID));
  /** null = ainda nao escolheu. No servidor fica sempre "essenciais" pra o aviso nao entrar no HTML. */
  readonly escolha = signal<EscolhaConsentimento | null>('essenciais');
  /** Aviso aberto: primeira visita ou "Preferências de cookies" no rodape. */
  readonly avisoAberto = signal(false);

  constructor() {
    if (!this.noNavegador) return;
    let atual: EscolhaConsentimento | null = null;
    try { atual = lerConsentimento(localStorage); } catch { /* storage bloqueado: pergunta de novo */ }
    this.escolha.set(atual);
  }

  /**
   * Abre o aviso na primeira visita. Chamado depois da hidratacao (AvisoCookies, afterNextRender):
   * abrir ja no construtor criaria no navegador um elemento que o HTML do servidor nao tem.
   */
  mostrarSePreciso() {
    if (this.noNavegador && this.escolha() === null) this.avisoAberto.set(true);
  }

  escolher(escolha: EscolhaConsentimento) {
    this.escolha.set(escolha);
    this.avisoAberto.set(false);
    if (!this.noNavegador) return;
    const salvo: ConsentimentoSalvo = { escolha, versao: VERSAO_CONSENTIMENTO, em: new Date().toISOString() };
    try { localStorage.setItem(CHAVE_CONSENTIMENTO, JSON.stringify(salvo)); } catch { /* vale so nesta visita */ }
    window.dispatchEvent(new CustomEvent(EVENTO_CONSENTIMENTO, { detail: escolha }));
  }

  /** Reabre o aviso pra mudar a escolha (link no rodape e na Politica de Privacidade). */
  reabrir() {
    this.avisoAberto.set(true);
  }
}
