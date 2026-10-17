package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.LimitePorJanela;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

/**
 * Coleta da Steam em ingles quando alguem abre um jogo (ou um perfil) no site em /en e ainda nao
 * ha traducao (17/10/2026): os detalhes da pagina do jogo ({@link #agendar}) e o nome/descricao
 * das conquistas ({@link #agendarConquistas}). Mesmo modelo de {@link ServicoConquistasSobDemanda}:
 * abrir a pagina e o sinal de interesse, e guardar ingles do catalogo inteiro que ninguem abre em
 * ingles seria so custo (o job cobre os detalhes dos jogos do ranking, ver
 * {@link ServicoCatalogo#preencherDetalhesIngles}).
 *
 * <p>Roda fora da requisicao: a primeira visita ve o portugues e a seguinte, o ingles. Esperar a
 * Steam dentro da requisicao atrasaria a pagina (e o Google mede isso) pra ganhar uma visita so.
 *
 * <p>Nunca lanca: e efeito colateral de uma leitura.
 */
@Service
public class ServicoDetalhesInglesSobDemanda {
  private static final Logger log = LoggerFactory.getLogger(ServicoDetalhesInglesSobDemanda.class);

  /**
   * Coletas por hora, somando detalhes e conquistas (uma chamada a Steam cada). Detalhes usam a loja
   * (sem chave, ~200 a cada 5 minutos por IP, dividido com os jobs); conquistas usam a Web API (100
   * mil por dia). 300/h e folgado pro trafego organico e segura um robo que percorra /en em massa.
   */
  private final LimitePorJanela limite = new LimitePorJanela(300, Duration.ofHours(1));

  /**
   * Tentativa recente por jogo e tipo: a Steam as vezes nao responde (ou o jogo saiu da loja) e
   * nada e gravado; sem isto cada visita tentaria de novo. Em memoria: reiniciar libera uma
   * tentativa extra, o que e barato.
   */
  private static final Duration INTERVALO_ENTRE_TENTATIVAS = Duration.ofHours(6);
  private final Map<String, Instant> tentadoEm = new ConcurrentHashMap<>();
  private final Set<String> emAndamento = ConcurrentHashMap.newKeySet();

  private final ServicoCatalogo catalogo;
  private final RepositorioJogos jogos;
  private final TaskExecutor executor;

  ServicoDetalhesInglesSobDemanda(
      ServicoCatalogo catalogo,
      RepositorioJogos jogos,
      @Qualifier("executorDetalhesIngles") TaskExecutor executor) {
    this.catalogo = catalogo;
    this.jogos = jogos;
    this.executor = executor;
  }

  /** Detalhes da pagina do jogo em ingles (quem chama ja viu que eles nao existem). */
  public void agendar(long jogoId) {
    agendar("detalhes", jogoId, catalogo::coletarDetalhesIngles);
  }

  /** Conquistas em ingles, se o jogo tem conquistas e nenhuma traduzida ainda. */
  public void agendarConquistas(long jogoId) {
    try {
      if (recente("conquistas:" + jogoId) || !jogos.precisaConquistasEmIngles(jogoId)) return;
    } catch (RuntimeException erro) {
      log.warn("Falha verificando conquistas em ingles do jogo {}: {}", jogoId, erro.toString());
      return;
    }
    agendar("conquistas", jogoId, catalogo::coletarConquistasIngles);
  }

  /** Conquistas recentes de um perfil em /en: varios jogos de uma vez. */
  public void agendarConquistas(Collection<Long> jogoIds) {
    jogoIds.forEach(this::agendarConquistas);
  }

  private interface Coleta {
    boolean coletar(long jogoId, int steamAppId);
  }

  private boolean recente(String chave) {
    Instant ultimo = tentadoEm.get(chave);
    return ultimo != null && ultimo.isAfter(Instant.now().minus(INTERVALO_ENTRE_TENTATIVAS));
  }

  private void agendar(String tipo, long jogoId, Coleta coleta) {
    String chave = tipo + ":" + jogoId;
    try {
      if (recente(chave)) return;
      Integer steamAppId = jogos.buscarSteamAppId(jogoId).orElse(null);
      if (steamAppId == null || !emAndamento.add(chave)) return;
      if (!limite.tentarConsumir()) {
        emAndamento.remove(chave);
        return;
      }
      tentadoEm.put(chave, Instant.now());
      try {
        executor.execute(() -> {
          try {
            coleta.coletar(jogoId, steamAppId);
          } catch (RuntimeException erro) {
            log.warn("Falha na coleta em ingles ({}) do jogo {}: {}", tipo, jogoId, erro.toString());
          } finally {
            emAndamento.remove(chave);
          }
        });
      } catch (TaskRejectedException filaCheia) {
        emAndamento.remove(chave);
        tentadoEm.remove(chave);
      }
    } catch (RuntimeException erro) {
      log.warn("Falha agendando coleta em ingles ({}) do jogo {}: {}", tipo, jogoId, erro.toString());
    }
  }
}
