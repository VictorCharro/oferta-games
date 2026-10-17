package com.ofertagames.backend.sitemap;

import com.ofertagames.backend.comum.LimitePorJanela;
import com.ofertagames.backend.jogos.RepositorioJogos;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Avisa os buscadores pelo IndexNow (17/10/2026) quando a pagina de um jogo muda de verdade: o
 * menor preco mudou na coleta. Quem le o IndexNow (Bing, que alimenta tambem DuckDuckGo e Yahoo,
 * Yandex, Seznam, Naver) reindexa em minutos em vez de esperar o rastreamento normal. O Google nao
 * participa; pra ele continua valendo o sitemap.
 *
 * <p>A chave nao e segredo: o protocolo exige que ela fique publica em
 * {@code https://ofertagames.com/<chave>.txt} (arquivo em {@code frontend/public}), e e isso que
 * prova que o aviso veio do dono do site.
 *
 * <p>So avisa paginas que estao no sitemap (mesmo filtro: sem DLC, com oferta visivel), nos dois
 * idiomas, e com dois freios: o mesmo jogo nao e reenviado por {@link #INTERVALO_POR_JOGO} (preco
 * que oscila a cada rodada geraria aviso a cada 10 minutos) e ha um teto diario de URLs. So liga
 * quando o site e HTTPS (producao): rodando local, {@code FRONTEND_URL} e http://localhost.
 *
 * <p>Nunca lanca: e efeito colateral da coleta de precos, que nao pode falhar por causa disto.
 */
@Service
public class ServicoIndexNow {
  private static final Logger log = LoggerFactory.getLogger(ServicoIndexNow.class);
  private static final URI ENDPOINT = URI.create("https://api.indexnow.org/indexnow");
  private static final Duration INTERVALO_POR_JOGO = Duration.ofHours(12);
  /** O protocolo aceita ate 10 mil URLs por envio. */
  private static final int URLS_POR_ENVIO = 10_000;

  private final RepositorioJogos jogos;
  private final RestClient http;
  private final String frontendUrl;
  private final String host;
  private final String chave;
  private final boolean ligado;
  private final LimitePorJanela urlsPorDia = new LimitePorJanela(20_000, Duration.ofDays(1));
  private final Map<String, Instant> avisadoEm = new ConcurrentHashMap<>();

  ServicoIndexNow(
      RepositorioJogos jogos,
      RestClient.Builder http,
      @Value("${app.frontend-url}") String frontendUrl,
      @Value("${app.indexnow-key}") String chave) {
    this.jogos = jogos;
    this.http = http.build();
    this.frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    this.host = URI.create(this.frontendUrl).getHost();
    this.chave = chave;
    this.ligado = this.frontendUrl.startsWith("https://") && chave != null && !chave.isBlank();
  }

  /** Avisa as paginas destes jogos (os que nao estao no sitemap sao ignorados). */
  public void avisarJogos(Collection<Long> jogoIds) {
    if (!ligado || jogoIds.isEmpty()) return;
    try {
      List<String> urls = urlsParaAvisar(jogos.listarSlugsIndexaveis(jogoIds), Instant.now());
      for (int inicio = 0; inicio < urls.size(); inicio += URLS_POR_ENVIO) {
        enviar(urls.subList(inicio, Math.min(inicio + URLS_POR_ENVIO, urls.size())));
      }
    } catch (RuntimeException erro) {
      log.warn("IndexNow: aviso nao enviado ({})", erro.toString());
    }
  }

  /** Paginas pt e /en de cada slug, tirando as avisadas ha pouco e respeitando o teto do dia. */
  List<String> urlsParaAvisar(Collection<String> slugs, Instant agora) {
    avisadoEm.values().removeIf(quando -> quando.isBefore(agora.minus(INTERVALO_POR_JOGO)));
    List<String> urls = new ArrayList<>();
    for (String slug : slugs) {
      if (avisadoEm.containsKey(slug)) continue;
      if (!urlsPorDia.tentarConsumir() || !urlsPorDia.tentarConsumir()) break;
      avisadoEm.put(slug, agora);
      urls.add(frontendUrl + "/jogo/" + slug);
      urls.add(frontendUrl + "/en/jogo/" + slug);
    }
    return urls;
  }

  private void enviar(List<String> urls) {
    if (urls.isEmpty()) return;
    http.post()
        .uri(ENDPOINT)
        .contentType(MediaType.APPLICATION_JSON)
        .body(Map.of(
            "host", host,
            "key", chave,
            "keyLocation", frontendUrl + "/" + chave + ".txt",
            "urlList", urls))
        .retrieve()
        .toBodilessEntity();
    log.info("IndexNow: {} paginas avisadas", urls.size());
  }
}
