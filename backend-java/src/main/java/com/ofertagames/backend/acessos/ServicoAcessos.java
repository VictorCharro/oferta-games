package com.ofertagames.backend.acessos;

import com.ofertagames.backend.acessos.ClienteUmami.Estatisticas;
import com.ofertagames.backend.acessos.ClienteUmami.Metrica;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Resumo da aba "Acessos" do admin: totais e tops do Umami por periodo, guardados por 5 minutos
 * (o painel atualiza sozinho e nao precisa martelar o Umami a cada abertura).
 */
@Service
public class ServicoAcessos {
  static final Duration VALIDADE_CACHE = Duration.ofMinutes(5);
  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private static final int LIMITE_TOP = 8;

  public enum Periodo {
    HOJE("hoje"), SETE_DIAS("7d"), TRINTA_DIAS("30d");

    final String parametro;

    Periodo(String parametro) {
      this.parametro = parametro;
    }

    public static Periodo deParametro(String valor) {
      for (Periodo p : values()) if (p.parametro.equals(valor)) return p;
      throw new IllegalArgumentException("periodo invalido: " + valor);
    }
  }

  public record ItemTop(String nome, long total) {}

  public record Totais(long visitantes, long visualizacoes, long visitas, long rejeicoes, long tempoTotalSegundos) {}

  public record ResumoAcessos(
      String periodo,
      Instant inicio,
      Instant fim,
      Totais atual,
      Totais anterior,
      List<ItemTop> paginas,
      List<ItemTop> paises,
      List<ItemTop> origens,
      List<ItemTop> aparelhos,
      List<ItemTop> navegadores,
      List<ItemTop> sistemas,
      List<ItemTop> eventos,
      String painelUrl,
      Instant atualizadoEm) {}

  private record EmCache(ResumoAcessos resumo, Instant validoAte) {}

  private final ClienteUmami umami;
  private final String painelUrl;
  private final Clock relogio;
  private final Map<Periodo, EmCache> cache = new ConcurrentHashMap<>();

  @Autowired
  ServicoAcessos(ClienteUmami umami, @Value("${app.umami.painel-url:}") String painelUrl) {
    this(umami, painelUrl, Clock.systemUTC());
  }

  ServicoAcessos(ClienteUmami umami, String painelUrl, Clock relogio) {
    this.umami = umami;
    this.painelUrl = painelUrl;
    this.relogio = relogio;
  }

  public boolean configurado() {
    return umami.configurado();
  }

  /** Lanca excecao se o Umami nao responder; quem chama devolve 503. */
  public ResumoAcessos resumo(Periodo periodo) {
    Instant agora = relogio.instant();
    EmCache emCache = cache.get(periodo);
    if (emCache != null && agora.isBefore(emCache.validoAte())) return emCache.resumo();

    Instant inicio = switch (periodo) {
      case HOJE -> LocalDate.ofInstant(agora, FUSO).atStartOfDay(FUSO).toInstant();
      case SETE_DIAS -> agora.minus(Duration.ofDays(7));
      case TRINTA_DIAS -> agora.minus(Duration.ofDays(30));
    };
    Estatisticas stats = umami.estatisticas(inicio, agora);
    ClienteUmami.Totais anterior = stats.comparison();
    ResumoAcessos resumo = new ResumoAcessos(
        periodo.parametro, inicio, agora,
        new Totais(stats.visitors(), stats.pageviews(), stats.visits(), stats.bounces(), stats.totaltime()),
        anterior == null ? null
            : new Totais(anterior.visitors(), anterior.pageviews(), anterior.visits(), anterior.bounces(), anterior.totaltime()),
        top("path", inicio, agora),
        top("country", inicio, agora),
        top("referrer", inicio, agora),
        top("device", inicio, agora),
        top("browser", inicio, agora),
        top("os", inicio, agora),
        top("event", inicio, agora),
        painelUrl,
        agora);
    cache.put(periodo, new EmCache(resumo, agora.plus(VALIDADE_CACHE)));
    return resumo;
  }

  private List<ItemTop> top(String tipo, Instant inicio, Instant fim) {
    return umami.metricas(tipo, inicio, fim, LIMITE_TOP).stream()
        .map((Metrica m) -> new ItemTop(m.x() == null || m.x().isBlank() ? "(direto)" : m.x(), m.y()))
        .toList();
  }
}
