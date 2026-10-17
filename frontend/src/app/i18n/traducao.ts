import { DOCUMENT, Injectable, Pipe, PipeTransform, inject, isDevMode } from '@angular/core';
import { IDIOMA, localeDoIdioma } from './idioma';

/** Valores pra interpolar no texto: "Meta: {valor}" com { valor: 'R$ 10' }. */
export type Parametros = Record<string, string | number | null | undefined>;

/**
 * Funcao de traducao pra codigo que nao e componente (funcoes puras, ex.: mensagemMeta): quem chama
 * passa a do servico (traducao.t). O padrao e o portugues, so com a interpolacao, entao os testes e
 * chamadas antigas continuam valendo.
 */
export type Tradutor = (texto: string, parametros?: Parametros) => string;

export const semTraducao: Tradutor = (texto, parametros) => interpolar(texto, parametros);

function interpolar(texto: string, parametros?: Parametros): string {
  if (!parametros) return texto;
  return texto.replace(/\{(\w+)\}/g, (inteiro, nome: string) =>
    parametros[nome] != null ? String(parametros[nome]) : inteiro);
}

/**
 * Traducao da interface (16/10/2026). A CHAVE e o proprio texto em portugues: o template continua
 * legivel ("{{ 'Jogos Monitorados' | t }}") e o portugues nao precisa de dicionario. So o ingles tem
 * um (i18n/en.ts), carregado sob demanda num pedaco separado do bundle: quem le em portugues nao
 * baixa nada a mais.
 *
 * <p>O dicionario entra antes da primeira renderizacao (provideAppInitializer no app-module), no
 * servidor e no navegador, e o idioma nunca muda com o app rodando (ver idioma.ts). Por isso o pipe
 * pode ser puro.
 *
 * <p>Texto sem traducao aparece em portugues, nunca vazio. O teste npm run i18n:verificar acusa
 * qualquer texto dos templates que esteja faltando no dicionario.
 */
@Injectable({ providedIn: 'root' })
export class Traducao {
  readonly idioma = inject(IDIOMA);
  private dicionario: Record<string, string> = {};
  private readonly avisados = new Set<string>();

  private readonly document = inject(DOCUMENT);

  /** Locale pra toLocaleString/Intl ("pt-BR" ou "en-US"): numeros e datas no formato do idioma. */
  get locale(): string {
    return localeDoIdioma(this.idioma);
  }

  async carregar(): Promise<void> {
    // <html lang>: o index.html diz pt-BR; aqui vale pro SSR e pro navegador (leitor de tela,
    // tradutor automatico do Chrome e o Google leem isto).
    this.document.documentElement.setAttribute('lang', this.idioma === 'en' ? 'en' : 'pt-BR');
    if (this.idioma === 'en') this.dicionario = (await import('./en')).EN;
  }

  /** Arrow function de proposito: da pra passar "traducao.t" como Tradutor sem perder o this. */
  readonly t: Tradutor = (texto, parametros) => {
    let resultado = texto;
    if (this.idioma !== 'pt') {
      const traduzido = this.dicionario[texto];
      if (traduzido != null) resultado = traduzido;
      else if (isDevMode() && !this.avisados.has(texto)) {
        this.avisados.add(texto);
        console.warn(`[i18n] sem traducao (${this.idioma}): "${texto}"`);
      }
    }
    return interpolar(resultado, parametros);
  };
}

@Pipe({ name: 't', standalone: true })
export class TraduzirPipe implements PipeTransform {
  private readonly traducao = inject(Traducao);

  transform(texto: string, parametros?: Parametros): string {
    return this.traducao.t(texto, parametros);
  }
}
