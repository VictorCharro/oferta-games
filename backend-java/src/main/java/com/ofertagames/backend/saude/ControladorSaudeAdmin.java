package com.ofertagames.backend.saude;

import com.ofertagames.backend.autenticacao.Administradores;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Aba Saude do admin: VM, trafego/robos, consultas lentas. So leitura. */
@RestController
public class ControladorSaudeAdmin {
  private static final Logger logger = LoggerFactory.getLogger(ControladorSaudeAdmin.class);

  public record ConsultaLenta(String consulta, long chamadas, double totalSegundos, double mediaMs, double maximoMs) {}

  public record RespostaSaude(
      Instant agora,
      Instant iniciadoEm,
      String versao,
      AmostradorSaude.Amostra atual,
      int cpus,
      List<AmostradorSaude.Amostra> historico,
      MonitorTrafego.Resumo trafego,
      List<ConsultaLenta> consultasLentas,
      String consultasLentasIndisponivel) {}

  private final Administradores administradores;
  private final AmostradorSaude amostrador;
  private final MonitorTrafego trafego;
  private final JdbcClient catalogo;
  private final String versao;

  ControladorSaudeAdmin(Administradores administradores, AmostradorSaude amostrador, MonitorTrafego trafego,
      @Qualifier("catalogo") JdbcClient catalogo, @Value("${app.versao:${GIT_COMMIT:desconhecida}}") String versao) {
    this.administradores = administradores;
    this.amostrador = amostrador;
    this.trafego = trafego;
    this.catalogo = catalogo;
    this.versao = versao;
  }

  @GetMapping("/api/admin/saude")
  RespostaSaude consultar(@RequestHeader(value = "Authorization", required = false) String autorizacao) {
    administradores.exigir(autorizacao);
    List<ConsultaLenta> lentas = List.of();
    String indisponivel = null;
    try {
      lentas = catalogo.sql("""
          SELECT left(regexp_replace(query, '\\s+', ' ', 'g'), 220) AS consulta, calls,
                 total_exec_time / 1000.0 AS total_s, mean_exec_time AS media_ms, max_exec_time AS max_ms
          FROM pg_stat_statements
          WHERE query NOT ILIKE '%pg_stat_statements%'
          ORDER BY total_exec_time DESC LIMIT 10
          """)
          .query((rs, i) -> new ConsultaLenta(rs.getString("consulta"), rs.getLong("calls"),
              rs.getDouble("total_s"), rs.getDouble("media_ms"), rs.getDouble("max_ms")))
          .list();
    } catch (RuntimeException erro) {
      logger.warn("pg_stat_statements indisponivel: {}", erro.getClass().getSimpleName());
      indisponivel = "pg_stat_statements não está ativo neste banco.";
    }
    return new RespostaSaude(Instant.now(),
        Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()),
        versao, amostrador.atual(), Runtime.getRuntime().availableProcessors(), amostrador.historico(144),
        trafego.resumo(), lentas, indisponivel);
  }
}
