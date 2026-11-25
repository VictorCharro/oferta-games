import { DOCUMENT, Injectable, inject } from '@angular/core';
import { Meta, Title } from '@angular/platform-browser';
import { IDIOMA, Idioma, PREFIXO_INGLES } from '../i18n/idioma';
import { Traducao } from '../i18n/traducao';

export interface SeoConfig {
  title: string;
  description: string;
  image?: string | null;
  path?: string;
  /** Pagina que nao deve ir pro indice do Google (nao encontrado, erro, area logada). */
  noindex?: boolean;
  /**
   * O titulo ja traz o nome do site: nao acrescenta o sufixo " | Oferta Games". Usado na Home, cujo
   * titulo e so "Oferta Games" (sem isto sairia "Oferta Games | Oferta Games").
   */
  tituloCompleto?: boolean;
}

const SITE_NAME = 'Oferta Games';
// Unico lugar com o dominio publico do site: og:url, canonical e JSON-LD saem daqui. Na troca pro
// dominio proprio (issue #19) e so mudar esta constante.
export const SITE_URL = 'https://ofertagames.com';
// Arte 1200x630 (proporcao que WhatsApp, Discord e X esperam no card grande). Jogo e perfil passam a
// propria imagem; o resto usa esta.
const DEFAULT_IMAGE = `${SITE_URL}/og-image.png`;
const ID_JSON_LD = 'seo-json-ld';

/**
 * Endereco publico de um caminho em cada idioma (16/10/2026, ver i18n/idioma.ts). O portugues fica
 * na raiz e o ingles sob "/en"; a Home em ingles e "/en", sem barra no fim.
 */
export function urlNoIdioma(caminho: string, idioma: Idioma): string {
  if (idioma === 'pt') return SITE_URL + caminho;
  return SITE_URL + PREFIXO_INGLES + (caminho === '/' ? '' : caminho);
}

// Title/Meta funcionam identicos no browser e no server (Angular so troca o backend por baixo),
// entao rodam durante o SSR e o HTML ja sai com o titulo/descricao certos pro Google e pra previews
// de link (WhatsApp/Twitter/Discord), sem depender do JS do visitante rodar.
@Injectable({ providedIn: 'root' })
export class SeoService {
  private readonly document = inject(DOCUMENT);
  private readonly idioma = inject(IDIOMA);
  private readonly i18n = inject(Traducao);

  constructor(private title: Title, private meta: Meta) {}

  set(config: SeoConfig) {
    const fullTitle = config.tituloCompleto ? config.title : `${config.title} | ${SITE_NAME}`;
    // Sem path a pagina nao diz o proprio endereco (ver o canonical abaixo); a URL do og: cai na raiz.
    const url = config.path != null ? urlNoIdioma(config.path, this.idioma) : SITE_URL;
    const image = config.image || DEFAULT_IMAGE;

    this.title.setTitle(fullTitle);
    this.setTag('description', config.description);
    this.setTag('og:title', fullTitle);
    this.setTag('og:description', config.description);
    this.setTag('og:image', image);
    // Dimensoes so valem pra arte padrao: capa de jogo e banner de perfil tem outro tamanho, e
    // declarar 1200x630 neles faria o WhatsApp distorcer o card.
    if (image === DEFAULT_IMAGE) {
      this.setTag('og:image:width', '1200');
      this.setTag('og:image:height', '630');
    } else {
      this.meta.removeTag('property="og:image:width"');
      this.meta.removeTag('property="og:image:height"');
    }
    this.setTag('og:url', url);
    this.setTag('og:type', 'website');
    this.setTag('og:site_name', SITE_NAME);
    this.setTag('og:locale', this.idioma === 'en' ? 'en_US' : 'pt_BR');
    this.setTag('twitter:card', 'summary_large_image');
    this.setTag('twitter:title', fullTitle);
    this.setTag('twitter:description', config.description);
    this.setTag('twitter:image', image);

    if (config.noindex) this.setTag('robots', 'noindex');
    else this.meta.removeTag('name="robots"');

    // Canonical so quando a pagina diz qual e o proprio endereco. Sem path, nao chuta: um
    // canonical errado (ex. todas as paginas apontando pra Home) e pior que nenhum.
    this.definirCanonical(config.path != null && !config.noindex ? url : null);
    this.definirIdiomasAlternativos(config.path != null && !config.noindex ? config.path : null);
    this.dadosEstruturados(null);
  }

  // Volta pro titulo/descricao genericos: usado ao sair de uma pagina com meta customizada (ex:
  // detalhe de jogo) pra uma que nao define nada especifico, senao o titulo anterior "vazaria".
  reset() {
    this.set({
      title: this.i18n.t('Compare preços e encontre as melhores promoções'),
      description: this.i18n.t('Compare preços de jogos nas melhores lojas e encontre as maiores promoções.'),
    });
  }

  /**
   * Nome do site pro Google (schema.org `WebSite`). E o que ele usa no lugar do dominio no
   * resultado de busca: sem isto, o site aparecia como "Vercel" (o dominio e *.vercel.app). Chamar
   * so na Home — o Google le esse dado da pagina inicial. E uma dica, nao uma ordem: ele pode
   * seguir mostrando o dominio, principalmente enquanto o site e novo.
   */
  dadosDoSite() {
    this.dadosEstruturados({
      '@context': 'https://schema.org',
      '@type': 'WebSite',
      name: SITE_NAME,
      alternateName: ['OfertaGames'],
      url: SITE_URL + '/',
      inLanguage: ['pt-BR', 'en'],
      // Caixa de busca nos resultados do Google (sitelinks searchbox). O alvo e a busca do site.
      potentialAction: {
        '@type': 'SearchAction',
        target: `${SITE_URL}/busca?q={search_term_string}`,
        'query-input': 'required name=search_term_string',
      },
    });
  }

  /** "Nao encontrado" com titulo proprio e fora do indice. O status 404 fica com StatusResposta. */
  naoEncontrado() {
    this.set({
      title: this.i18n.t('Página não encontrada'),
      description: this.i18n.t('A página que você procura não existe ou foi removida.'),
      noindex: true,
    });
  }

  /**
   * JSON-LD (schema.org) da pagina. Chamar DEPOIS de {@link set}, que limpa o anterior.
   * `null` remove. Vai como texto de um <script type="application/ld+json">, nunca HTML.
   */
  dadosEstruturados(dados: object | null) {
    this.document.getElementById(ID_JSON_LD)?.remove();
    if (!dados) return;
    const script = this.document.createElement('script');
    script.id = ID_JSON_LD;
    script.type = 'application/ld+json';
    // "<" escapado: um titulo de jogo com "</script>" nao pode fechar a tag.
    script.textContent = JSON.stringify(dados).replace(/</g, '\\u003c');
    this.document.head.appendChild(script);
  }

  private definirCanonical(url: string | null) {
    let link = this.document.head.querySelector<HTMLLinkElement>('link[rel="canonical"]');
    if (!url) {
      link?.remove();
      return;
    }
    if (!link) {
      link = this.document.createElement('link');
      link.setAttribute('rel', 'canonical');
      // Logo depois do <title>, nao no fim do <head>: o CSS de componente entra no meio.
      this.inserirNoGrupoDeSeo(link);
    }
    link.setAttribute('href', url);
  }

  /**
   * <link rel="alternate" hreflang> da pagina nos dois idiomas, mais x-default (o portugues, idioma
   * principal do site). E o que diz ao Google que "/jogo/x" e "/en/jogo/x" sao a mesma pagina, cada
   * uma pro seu publico, em vez de conteudo duplicado. Sem path (ou noindex), remove.
   */
  private definirIdiomasAlternativos(caminho: string | null) {
    this.document.head.querySelectorAll('link[rel="alternate"][hreflang]').forEach(l => l.remove());
    if (caminho == null) return;
    const alternativos: Array<[string, string]> = [
      ['pt-BR', urlNoIdioma(caminho, 'pt')],
      ['en', urlNoIdioma(caminho, 'en')],
      ['x-default', urlNoIdioma(caminho, 'pt')],
    ];
    for (const [lingua, href] of alternativos) {
      const link = this.document.createElement('link');
      link.setAttribute('rel', 'alternate');
      link.setAttribute('hreflang', lingua);
      link.setAttribute('href', href);
      this.inserirNoGrupoDeSeo(link);
    }
  }

  /**
   * Canonical e hreflang ficam juntos, imediatamente depois do <title>. appendChild jogava os dois
   * pro fim do <head>, depois dos ~90 kB de CSS inline.
   */
  private inserirNoGrupoDeSeo(el: HTMLElement) {
    const head = this.document.head;
    const grupo = [...head.querySelectorAll('link[rel="canonical"], link[rel="alternate"][hreflang]')];
    const ultima = grupo[grupo.length - 1];
    if (ultima?.parentNode) {
      ultima.parentNode.insertBefore(el, ultima.nextSibling);
      return;
    }
    const titulo = head.querySelector('title');
    if (titulo?.parentNode) {
      titulo.parentNode.insertBefore(el, titulo.nextSibling);
      return;
    }
    head.insertBefore(el, head.firstChild);
  }

  private setTag(property: string, content: string) {
    const isOg = property.startsWith('og:');
    const selector = isOg ? `property="${property}"` : `name="${property}"`;
    if (this.meta.getTag(selector)) {
      this.meta.updateTag({ [isOg ? 'property' : 'name']: property, content });
    } else {
      this.meta.addTag({ [isOg ? 'property' : 'name']: property, content });
    }
  }
}
