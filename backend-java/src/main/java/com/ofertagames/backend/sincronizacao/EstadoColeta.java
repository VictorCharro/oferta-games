package com.ofertagames.backend.sincronizacao;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Status e contadores de cada tipo de coleta, mostrados em {@code /admin/coleta}.
 *
 * <p>Persistido na tabela {@code coleta_status}, e nao num {@code Map} em memoria: o backend
 * redeploya varias vezes ao dia (todo push que toca {@code backend-java/}), e um Map perderia
 * status e contadores a cada deploy, fazendo a tela de admin parecer resetada o tempo todo.
 */
@Component
public class EstadoColeta {
  private final JdbcClient jdbc;

  EstadoColeta(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** No blue-green, o boot nao pode limpar uma execucao de outra instancia ainda viva. */
  @PostConstruct
  void limparExecucoesTravadas() {
    jdbc.sql("""
        UPDATE coleta_status s SET em_execucao = false
        WHERE em_execucao AND NOT EXISTS (
          SELECT 1 FROM sync_locks l WHERE l.locked_until > now()
          AND (s.execucao_token IS NULL OR l.owner_token = s.execucao_token))
        """).update();
  }

  void iniciar(String tipo, String token) {
    jdbc.sql("""
        INSERT INTO coleta_status (tipo, em_execucao, inicio_atual, execucao_token)
        VALUES (:tipo, true, now(), CAST(:token AS uuid))
        ON CONFLICT (tipo) DO UPDATE
          SET em_execucao = true, inicio_atual = now(), execucao_token = EXCLUDED.execucao_token
        """)
        .param("tipo", tipo)
        .param("token", token)
        .update();
  }

  void concluir(String tipo, String token, ResultadoRodadaColeta resultado, long duracaoMs) {
    jdbc.sql("""
        INSERT INTO coleta_status (tipo, em_execucao, inicio_atual, ultima_conclusao, ultima_duracao_ms, jogos_atualizados, ofertas_atualizadas, ultimo_erro, execucao_token)
        VALUES (:tipo, false, NULL, now(), :duracaoMs, :jogosAtualizados, :ofertasAtualizadas, NULL, CAST(:token AS uuid))
        ON CONFLICT (tipo) DO UPDATE
          SET em_execucao = false,
              inicio_atual = NULL,
              ultima_conclusao = now(),
              ultima_duracao_ms = EXCLUDED.ultima_duracao_ms,
              jogos_atualizados = EXCLUDED.jogos_atualizados,
              ofertas_atualizadas = EXCLUDED.ofertas_atualizadas,
              ultimo_erro = NULL
          WHERE coleta_status.execucao_token = CAST(:token AS uuid)
        """)
        .param("tipo", tipo)
        .param("token", token)
        .param("duracaoMs", duracaoMs)
        .param("jogosAtualizados", resultado.jogosAtualizados())
        .param("ofertasAtualizadas", resultado.ofertasAtualizadas())
        .update();
  }

  /** Rodada cortada pelo desligamento: so deixa de constar como em execucao. */
  void interromper(String tipo, String token) {
    jdbc.sql("""
        UPDATE coleta_status SET em_execucao = false, inicio_atual = NULL
        WHERE tipo = :tipo AND execucao_token = CAST(:token AS uuid)
        """)
        .param("tipo", tipo)
        .param("token", token)
        .update();
  }

  void falhar(String tipo, String token, RuntimeException erro, long duracaoMs) {
    String resumo = resumirErro(erro);
    jdbc.sql("""
        INSERT INTO coleta_status (tipo, em_execucao, inicio_atual, ultima_duracao_ms, ultimo_erro, execucao_token)
        VALUES (:tipo, false, NULL, :duracaoMs, :erro, CAST(:token AS uuid))
        ON CONFLICT (tipo) DO UPDATE
          SET em_execucao = false,
              inicio_atual = NULL,
              ultima_duracao_ms = EXCLUDED.ultima_duracao_ms,
              ultimo_erro = EXCLUDED.ultimo_erro
          WHERE coleta_status.execucao_token = CAST(:token AS uuid)
        """)
        .param("tipo", tipo)
        .param("token", token)
        .param("duracaoMs", duracaoMs)
        .param("erro", resumo)
        .update();
  }

  RegistroColeta consultar(String tipo) {
    return jdbc.sql("""
        SELECT tipo, em_execucao AND EXISTS (
          SELECT 1 FROM sync_locks l WHERE l.locked_until > now()
          AND (coleta_status.execucao_token IS NULL OR l.owner_token = coleta_status.execucao_token)) AS em_execucao,
               inicio_atual, ultima_conclusao, ultima_duracao_ms,
               jogos_atualizados, ofertas_atualizadas, ultimo_erro
        FROM coleta_status
        WHERE tipo = :tipo
        """)
        .param("tipo", tipo)
        .query((rs, linha) -> new RegistroColeta(
            rs.getString("tipo"),
            rs.getBoolean("em_execucao"),
            instanteOuNulo(rs.getTimestamp("inicio_atual")),
            instanteOuNulo(rs.getTimestamp("ultima_conclusao")),
            (Long) rs.getObject("ultima_duracao_ms"),
            rs.getInt("jogos_atualizados"),
            rs.getInt("ofertas_atualizadas"),
            rs.getString("ultimo_erro")))
        .optional()
        .orElseGet(() -> RegistroColeta.vazio(tipo));
  }

  private static Instant instanteOuNulo(java.sql.Timestamp valor) {
    return valor == null ? null : valor.toInstant();
  }

  /** Package-private: reaproveitado por {@link ServicoExecucaoColeta} pro texto do aviso de WhatsApp. */
  static String resumirErro(RuntimeException erro) {
    String mensagem = erro.getMessage();
    return erro.getClass().getSimpleName() + (mensagem == null || mensagem.isBlank() ? "" : ": " + mensagem);
  }

  public record RegistroColeta(
      String tipo,
      boolean emExecucao,
      Instant inicioAtual,
      Instant ultimaConclusao,
      Long ultimaDuracaoMs,
      int jogosAtualizados,
      int ofertasAtualizadas,
      String ultimoErro
  ) {
    static RegistroColeta vazio(String tipo) {
      return new RegistroColeta(tipo, false, null, null, null, 0, 0, null);
    }

    public Long duracaoAtualMs() {
      return inicioAtual == null ? null : Duration.between(inicioAtual, Instant.now()).toMillis();
    }
  }
}
