package com.ofertagames.backend.configuracao;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Dois bancos desde a migracao do catalogo pra fora do Supabase (cota free de 500MB estourando -
 * ver docs/superpowers/plans, se existir, ou o historico do chat): {@code DATABASE_URL} continua
 * sendo o Supabase (auth-adjacent: favoritos, perfil, avaliacoes, notificacoes, conexoes) e
 * {@code CATALOG_DATABASE_URL} e o Postgres novo, self-hosted na VM Oracle (games/game_details/
 * game_achievements/offers/price_history/instant_gaming_catalog - dados de catalogo, sem FK com
 * usuario nenhum).
 *
 * <p>O DataSource do Supabase continua {@code @Primary}: e o que a maioria dos repositorios usa
 * (todo mundo que injeta {@code JdbcClient}/{@code JdbcTemplate} sem qualifier). Só quem mexe em
 * catalogo usa os beans qualificados com {@code "catalogo"}.
 *
 * <p><b>Cuidado que ja causou um bug em producao:</b> os beans {@code JdbcClient}/
 * {@code JdbcTemplate}/{@code PlatformTransactionManager} do Supabase sao declarados aqui
 * EXPLICITAMENTE (com {@code @Primary}), em vez de deixar a autoconfiguracao do Spring Boot criar
 * o bean default sozinha. Declarar SO o bean do catalogo (com {@code @Qualifier}, sem
 * {@code @Primary}) nao basta: a autoconfiguracao do Spring Boot para {@code JdbcClient} (e para
 * o {@code PlatformTransactionManager}) tem {@code @ConditionalOnMissingBean} — como o bean do
 * catalogo ja existe, a autoconfiguracao desiste de criar o bean default, e o unico
 * {@code JdbcClient} que sobra no contexto (o do catalogo) acaba injetado em TODO MUNDO, inclusive
 * quem nunca pediu qualifier nenhum. Foi exatamente isso que quebrou {@code EstadoColeta} logo
 * apos a migracao (tentou rodar {@code UPDATE coleta_status} — tabela que continua no Supabase —
 * contra o banco de catalogo). Declarando os dois pares aqui, explicitamente, elimina essa
 * dependencia fragil de como a autoconfiguracao decide se cria ou nao o bean default.
 */
@Configuration
public class ConfiguracaoBancoDados {
  /**
   * Teto de cada consulta (issue #94), em segundos. 15 s veio de ~48 h de pg_stat_statements: a
   * consulta mais lenta do app levou 5,7 s; so o COPY do backup passou disso, e ele roda fora do
   * pool (pg_dump). Ajustavel por {@code STATEMENT_TIMEOUT_SEGUNDOS} sem recompilar.
   */
  static final int TIMEOUT_CONSULTA_PADRAO_SEGUNDOS = 15;

  private static final int TIMEOUT_CONSULTA_SEGUNDOS =
      lerTimeoutSegundos(System.getenv("STATEMENT_TIMEOUT_SEGUNDOS"));

  @Bean
  @Primary
  DataSource fonteDados() {
    // 5 conexoes e o teto que o Supabase free/pooler comporta - nao da pra subir isso sem
    // upgrade de plano.
    // Sem timeout no servidor aqui: o pooler do Supabase (Supavisor, modo transaction) nao garante
    // que um SET/options de sessao fique na conexao do Postgres que vai rodar a consulta. O teto
    // deste pool e o do driver, posto nos JdbcTemplate/JdbcClient abaixo.
    return criarDataSource("DATABASE_URL", "oferta-games-pool", 5, false);
  }

  @Bean
  @Qualifier("catalogo")
  DataSource fonteDadosCatalogo() {
    // Postgres self-hosted na VM, sem limite de plano - 5 sequer bastava pro trafego real
    // (queries da Home concorrentes + jobs de sincronizacao agendados esgotavam o pool em minutos,
    // ver incidente de 2026-09-10: "Connection is not available, request timed out"). 20 da folga
    // real; a VM tem RAM de sobra pra isso.
    return criarDataSource("CATALOG_DATABASE_URL", "oferta-games-catalogo-pool", 20, true);
  }

  @Bean
  @Primary
  JdbcClient jdbcClient(DataSource fonteDados) {
    return JdbcClient.create(templateComTimeout(fonteDados));
  }

  @Bean
  @Qualifier("catalogo")
  JdbcClient jdbcClientCatalogo(@Qualifier("catalogo") DataSource fonteDadosCatalogo) {
    return JdbcClient.create(templateComTimeout(fonteDadosCatalogo));
  }

  @Bean
  @Primary
  JdbcTemplate jdbcTemplate(DataSource fonteDados) {
    return templateComTimeout(fonteDados);
  }

  @Bean
  @Qualifier("catalogo")
  JdbcTemplate jdbcTemplateCatalogo(@Qualifier("catalogo") DataSource fonteDadosCatalogo) {
    return templateComTimeout(fonteDadosCatalogo);
  }

  @Bean
  @Primary
  PlatformTransactionManager transactionManager(DataSource fonteDados) {
    return new DataSourceTransactionManager(fonteDados);
  }

  @Bean
  @Qualifier("catalogo")
  PlatformTransactionManager transactionManagerCatalogo(@Qualifier("catalogo") DataSource fonteDadosCatalogo) {
    return new DataSourceTransactionManager(fonteDadosCatalogo);
  }

  /**
   * Timeout do lado do driver ({@code Statement.setQueryTimeout}): passado o tempo, o pgjdbc manda
   * um pedido de cancelamento ao servidor. Vale pros dois pools, inclusive o do Supabase, onde o
   * timeout de sessao nao e confiavel por causa do pooler.
   */
  private static JdbcTemplate templateComTimeout(DataSource fonteDados) {
    JdbcTemplate template = new JdbcTemplate(fonteDados);
    template.setQueryTimeout(TIMEOUT_CONSULTA_SEGUNDOS);
    return template;
  }

  /** Valor da variavel em segundos; vazio, invalido ou menor que 1 cai no padrao de 15 s. */
  static int lerTimeoutSegundos(String valor) {
    if (valor == null || valor.isBlank()) {
      return TIMEOUT_CONSULTA_PADRAO_SEGUNDOS;
    }
    try {
      int segundos = Integer.parseInt(valor.trim());
      return segundos > 0 ? segundos : TIMEOUT_CONSULTA_PADRAO_SEGUNDOS;
    } catch (NumberFormatException e) {
      return TIMEOUT_CONSULTA_PADRAO_SEGUNDOS;
    }
  }

  private static DataSource criarDataSource(
      String variavelAmbiente, String nomePool, int tamanhoPool, boolean timeoutNoServidor) {
    String urlBanco = System.getenv(variavelAmbiente);
    if (urlBanco == null || urlBanco.isBlank()) {
      throw new IllegalStateException(variavelAmbiente + " nao configurada");
    }

    URI uri = URI.create(urlBanco);
    String[] credenciais = extrairCredenciais(uri);
    String urlJdbc = "jdbc:postgresql://" + uri.getHost() + ":" + uri.getPort() + uri.getPath();
    urlJdbc += uri.getQuery() == null || uri.getQuery().isBlank() ? "?sslmode=require" : "?" + uri.getQuery();

    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(urlJdbc);
    config.setUsername(credenciais[0]);
    config.setPassword(credenciais[1]);
    config.setMaximumPoolSize(tamanhoPool);
    config.setMinimumIdle(0);
    // O pooler Supavisor em modo transaction (porta 6543) não suporta prepared statements. O
    // Postgres direto da VM (catalogo) nao usa pooler nenhum, mas manter a mesma flag não tem
    // custo nenhum nele.
    config.addDataSourceProperty("prepareThreshold", "0");
    if (timeoutNoServidor) {
      // Postgres direto (sem pooler): o statement_timeout vai no parametro de inicio da conexao e
      // vale pra conexao inteira. E o servidor que corta, mesmo se o backend travar ou cair.
      config.addDataSourceProperty("options", "-c statement_timeout=" + TIMEOUT_CONSULTA_SEGUNDOS * 1000);
    }
    // Detecta conexao presa (nao devolvida ao pool) e loga stack trace de quem pegou ela -
    // adicionado depois do incidente de pool exhaustion de 2026-09-10 pra ter diagnostico
    // concreto se acontecer de novo, em vez de so ver "pool esgotado" sem saber qual codigo
    // segurou a conexao.
    config.setLeakDetectionThreshold(20000);
    config.setPoolName(nomePool);
    return new HikariDataSource(config);
  }

  private static String[] extrairCredenciais(URI uri) {
    String usuarioSenha = uri.getRawUserInfo();
    if (usuarioSenha == null || usuarioSenha.isBlank()) {
      return new String[] {"", ""};
    }

    String[] partes = usuarioSenha.split(":", 2);
    String usuario = decodificar(partes[0]);
    String senha = partes.length > 1 ? decodificar(partes[1]) : "";
    return new String[] {usuario, senha};
  }

  private static String decodificar(String valor) {
    return URLDecoder.decode(valor, StandardCharsets.UTF_8);
  }
}
