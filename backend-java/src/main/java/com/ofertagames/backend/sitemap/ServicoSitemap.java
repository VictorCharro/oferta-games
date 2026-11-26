package com.ofertagames.backend.sitemap;

import com.ofertagames.backend.jogos.RepositorioJogos;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Gera o sitemap.xml. Dividido em paginas (indice + sub-sitemaps) porque o catalogo passa de 100k
 * jogos, acima do limite de 50.000 URLs por arquivo do protocolo de sitemaps.
 *
 * <p><b>O sitemap e uma recomendacao de rastreamento, nao um espelho do catalogo.</b> Quem entra e
 * em que ordem esta em {@code RepositorioJogos.listarJogosParaSitemap} (so jogo com oferta, sem
 * DLC, ordenado por rank). Pagina que fica de fora continua acessivel e indexavel; ela so nao
 * ocupa uma vaga do orcamento de rastreamento, que e curto enquanto o site e novo.
 *
 * <p><b>Sao dois dominios diferentes, e trocar um pelo outro quebra o sitemap inteiro:</b>
 *
 * <ul>
 *   <li>as URLs <i>dentro</i> de cada sub-sitemap sao paginas do site, entao usam
 *       {@code frontendUrl};
 *   <li>os {@code <loc>} do <i>indice</i> apontam pros proprios sub-sitemaps, que quem serve e
 *       este backend — entao usam {@code backendUrl}.
 * </ul>
 *
 * <p>O indice usava {@code frontendUrl} nos dois casos ate 01/09/2026. O crawler buscava o indice
 * aqui, era mandado pro dominio do frontend e recebia <b>HTML em vez de XML</b> (o frontend
 * responde 200 com a pagina do app pra qualquer caminho desconhecido), entao nenhuma pagina do
 * catalogo chegava a ser descoberta pelo sitemap.
 *
 * <p>{@code sitemap-prioridade.xml} e o primeiro filho do indice: hubs e ate 500 jogos em
 * portugues, ordenados por rank. Existe porque o indice com ~151 mil URLs faz o Google gastar o
 * orcamento nas paginas de jogo e deixar os hubs em "rastreada, mas nao indexada".
 */
@Service
public class ServicoSitemap {
  public static final int TAMANHO_PAGINA = 10_000;
  /**
   * Teto do sitemap de prioridade: hubs + este numero de jogos. Cabe folgado no limite de 50 mil
   * URLs, e e o tamanho que o Google consegue rastrear de uma vez enquanto o orcamento ainda e
   * curto. Os demais jogos continuam nas paginas {@code sitemap-jogos-N.xml}.
   */
  public static final int TAMANHO_PRIORIDADE = 500;

  /** Hubs cujo conteudo muda com o catalogo (preco novo a cada 10 min). */
  static final List<String> CAMINHOS_HUBS_DIARIOS = List.of("", "/catalogo", "/mais-vendidos", "/gratuitos");
  /** Paginas estaticas publicas ja listadas em {@code sitemap-estatico.xml}. */
  static final List<String> CAMINHOS_HUBS_MENSAIS = List.of("/contato", "/termos", "/privacidade");

  private final RepositorioJogos jogos;
  private final String frontendUrl;
  private final String backendUrl;

  /**
   * Reusa {@code app.public-backend-url} (o mesmo do retorno OpenID da Steam) em vez de criar uma
   * variavel nova, pra existir um unico lugar dizendo qual e o dominio publico deste backend. Ela
   * ja e obrigatoria em producao; o fallback pro localhost so serve pra rodar local sem configurar
   * nada.
   */
  ServicoSitemap(RepositorioJogos jogos,
      @Value("${app.frontend-url}") String frontendUrl,
      @Value("${app.public-backend-url:}") String backendUrl) {
    this.jogos = jogos;
    this.frontendUrl = semBarraFinal(frontendUrl);
    this.backendUrl = semBarraFinal(backendUrl.isBlank() ? "http://localhost:8080" : backendUrl);
  }

  private static String semBarraFinal(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  public String gerarIndice() {
    int totalPaginas = totalPaginasDeJogos();
    StringBuilder xml = new StringBuilder();
    xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    xml.append("<sitemapindex xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
    // backendUrl, nao frontendUrl: estes <loc> sao os proprios sub-sitemaps, servidos aqui.
    // Prioridade primeiro: o Google comeca pelo primeiro filho do indice, e hoje gasta o
    // orcamento nas dezenas de sitemap-jogos-N (~151 mil URLs) sem indexar os hubs.
    xml.append("  <sitemap><loc>").append(backendUrl).append("/sitemap-prioridade.xml</loc></sitemap>\n");
    xml.append("  <sitemap><loc>").append(backendUrl).append("/sitemap-estatico.xml</loc></sitemap>\n");
    for (int pagina = 0; pagina < totalPaginas; pagina++) {
      xml.append("  <sitemap><loc>").append(backendUrl).append("/sitemap-jogos-").append(pagina + 1).append(".xml</loc></sitemap>\n");
    }
    xml.append("</sitemapindex>\n");
    return xml.toString();
  }

  public String gerarEstatico() {
    StringBuilder xml = new StringBuilder();
    abrirUrlset(xml);
    adicionarPaginasEstaticas(xml, true);
    fecharUrlset(xml);
    return xml.toString();
  }

  /**
   * Filho pequeno do indice, so em portugues: os hubs e no maximo {@link #TAMANHO_PRIORIDADE}
   * jogos, na mesma ordem de {@link RepositorioJogos#listarJogosParaSitemap} (rank de mais
   * vendidos, oferta visivel, sem DLC). Sem {@code /en}: o sitemap bilingue ja cobre ingles, e
   * duplicar aqui gastaria a metade das vagas do orcamento de rastreamento.
   */
  public String gerarPrioridade() {
    StringBuilder xml = new StringBuilder();
    abrirUrlset(xml);
    adicionarPaginasEstaticas(xml, false);
    for (RepositorioJogos.JogoParaSitemap jogo : jogos.listarJogosParaSitemap(0, TAMANHO_PRIORIDADE)) {
      adicionarUrlDeJogo(xml, jogo, false);
    }
    fecharUrlset(xml);
    return xml.toString();
  }

  /** @param pagina 1-indexed, como aparece na URL ({@code sitemap-jogos-1.xml}) */
  public String gerarPaginaDeJogos(int pagina) {
    StringBuilder xml = new StringBuilder();
    abrirUrlset(xml);
    for (RepositorioJogos.JogoParaSitemap jogo : jogos.listarJogosParaSitemap(pagina - 1, TAMANHO_PAGINA)) {
      adicionarUrlDeJogo(xml, jogo, true);
    }
    fecharUrlset(xml);
    return xml.toString();
  }

  public int totalPaginasDeJogos() {
    long total = jogos.contarJogosParaSitemap();
    return (int) Math.ceil(total / (double) TAMANHO_PAGINA);
  }

  private void abrirUrlset(StringBuilder xml) {
    xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    xml.append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\" xmlns:xhtml=\"http://www.w3.org/1999/xhtml\">\n");
  }

  /**
   * Site em dois idiomas (16/10/2026): portugues na raiz, ingles sob "/en" (ver
   * frontend/src/app/i18n/idioma.ts). Cada pagina entra duas vezes, uma por idioma, e as duas listam
   * as mesmas alternativas (pt-BR, en e x-default = portugues), que e o formato que o Google pede pra
   * hreflang em sitemap: sem isso ele so acha as paginas em ingles pelos links, devagar.
   *
   * <p>Dobra as URLs por arquivo: 10 mil jogos viram 20 mil {@code <url>}, ainda abaixo do limite de
   * 50 mil e de 50 MB do protocolo (TAMANHO_PAGINA).
   *
   * @param extra tags depois do {@code <loc>} (changefreq ou lastmod), iguais nos dois idiomas
   */
  private void adicionarNosDoisIdiomas(StringBuilder xml, String caminho, String extra) {
    String portugues = frontendUrl + caminho;
    String ingles = frontendUrl + "/en" + caminho;
    String alternativas = "<xhtml:link rel=\"alternate\" hreflang=\"pt-BR\" href=\"" + portugues + "\"/>"
        + "<xhtml:link rel=\"alternate\" hreflang=\"en\" href=\"" + ingles + "\"/>"
        + "<xhtml:link rel=\"alternate\" hreflang=\"x-default\" href=\"" + portugues + "\"/>";
    for (String loc : List.of(portugues, ingles)) {
      xml.append("  <url><loc>").append(loc).append("</loc>").append(extra).append(alternativas).append("</url>\n");
    }
  }

  private void adicionarSoPortugues(StringBuilder xml, String caminho, String extra) {
    xml.append("  <url><loc>").append(frontendUrl).append(caminho).append("</loc>").append(extra).append("</url>\n");
  }

  /**
   * Hubs e paginas estaticas. Sem lastmod: nao ha uma data unica que as represente (preco novo a
   * cada 10 min nos hubs; textos legais sem data de revisao aqui). Inventar "hoje" faria o Google
   * ignorar o campo. Cada caminho sai em /en so quando {@code nosDoisIdiomas} e verdadeiro.
   */
  private void adicionarPaginasEstaticas(StringBuilder xml, boolean nosDoisIdiomas) {
    for (String caminho : CAMINHOS_HUBS_DIARIOS) {
      adicionarCaminho(xml, caminho, "<changefreq>daily</changefreq>", nosDoisIdiomas);
    }
    for (String caminho : CAMINHOS_HUBS_MENSAIS) {
      adicionarCaminho(xml, caminho, "<changefreq>monthly</changefreq>", nosDoisIdiomas);
    }
  }

  private void adicionarCaminho(StringBuilder xml, String caminho, String extra, boolean nosDoisIdiomas) {
    if (nosDoisIdiomas) {
      adicionarNosDoisIdiomas(xml, caminho, extra);
    } else {
      adicionarSoPortugues(xml, caminho, extra);
    }
  }

  private void fecharUrlset(StringBuilder xml) {
    xml.append("</urlset>\n");
  }

  /**
   * <p>Sem {@code changefreq}: o Google declarou publicamente que ignora o campo, e ele so
   * disputava espaco com o {@code lastmod}, que e o sinal que a pagina de jogo tem de verdade.
   *
   * <p>Data sem hora (o protocolo aceita as duas formas) porque a precisao real e essa: o
   * historico guarda quando o preco mudou, nao um horario que valha propagar. Jogo sem data
   * conhecida sai <b>sem</b> a tag, nunca com uma inventada — {@code lastmod} so serve enquanto o
   * crawler puder confiar nele.
   */
  private void adicionarUrlDeJogo(StringBuilder xml, RepositorioJogos.JogoParaSitemap jogo, boolean nosDoisIdiomas) {
    String lastmod = jogo.atualizadoEm() == null ? ""
        : "<lastmod>" + DateTimeFormatter.ISO_LOCAL_DATE.format(jogo.atualizadoEm().atZone(ZoneOffset.UTC)) + "</lastmod>";
    String caminho = "/jogo/" + jogo.slug();
    if (nosDoisIdiomas) {
      adicionarNosDoisIdiomas(xml, caminho, lastmod);
    } else {
      adicionarSoPortugues(xml, caminho, lastmod);
    }
  }
}
