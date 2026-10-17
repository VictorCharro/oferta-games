package com.ofertagames.backend.jogos;

import com.ofertagames.backend.comum.LimitePorJanela;
import java.time.Duration;
import java.time.Instant;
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
 * Coleta os detalhes da Steam em ingles quando alguem abre um jogo no site em /en e eles ainda nao
 * existem (17/10/2026). Mesmo modelo de {@link ServicoConquistasSobDemanda}: abrir a pagina e o
 * sinal de interesse, e guardar ingles dos 88 mil jogos que ninguem abre em ingles seria so custo
 * (o job cobre os do ranking, ver {@link ServicoCatalogo#preencherDetalhesIngles}).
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
   * Coletas por hora. Uma chamada a loja da Steam cada (sem chave, limite por IP de ~200 a cada 5
   * minutos, dividido com os jobs). 300/h e folgado pro trafego organico e segura um robo que
   * percorra /en/jogo/... em massa.
   */
  private final LimitePorJanela limite = new LimitePorJanela(300, Duration.ofHours(1));

  /**
   * Tentativa recente por jogo: a Steam as vezes nao responde (ou o jogo saiu da loja) e nada e
   * gravado; sem isto cada visita tentaria de novo. Em memoria: reiniciar libera uma tentativa
   * extra, o que e barato.
   */
  private static final Duration INTERVALO_ENTRE_TENTATIVAS = Duration.ofHours(6);
  private final Map<Long, Instant> tentadoEm = new ConcurrentHashMap<>();
  private final Set<Long> emAndamento = ConcurrentHashMap.newKeySet();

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

  /** Agenda a coleta do jogo, se ele tem pagina na Steam e nao foi tentado ha pouco. */
  public void agendar(long jogoId) {
    try {
      Instant agora = Instant.now();
      Instant ultimo = tentadoEm.get(jogoId);
      if (ultimo != null && ultimo.isAfter(agora.minus(INTERVALO_ENTRE_TENTATIVAS))) return;
      Integer steamAppId = jogos.buscarSteamAppId(jogoId).orElse(null);
      if (steamAppId == null || !emAndamento.add(jogoId)) return;
      if (!limite.tentarConsumir()) {
        emAndamento.remove(jogoId);
        return;
      }
      tentadoEm.put(jogoId, agora);
      try {
        executor.execute(() -> {
          try {
            catalogo.coletarDetalhesIngles(jogoId, steamAppId);
          } catch (RuntimeException erro) {
            log.warn("Falha nos detalhes em ingles do jogo {}: {}", jogoId, erro.toString());
          } finally {
            emAndamento.remove(jogoId);
          }
        });
      } catch (TaskRejectedException filaCheia) {
        emAndamento.remove(jogoId);
        tentadoEm.remove(jogoId);
      }
    } catch (RuntimeException erro) {
      log.warn("Falha agendando detalhes em ingles do jogo {}: {}", jogoId, erro.toString());
    }
  }
}
