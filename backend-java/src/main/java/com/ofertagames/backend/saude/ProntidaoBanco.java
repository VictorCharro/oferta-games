package com.ofertagames.backend.saude;

import jakarta.annotation.PostConstruct;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Contrato de schema versionado no codigo; nunca aplica migrations durante o startup. */
@Component
class ProntidaoBanco {
  private final JdbcTemplate catalogo;
  private final JdbcTemplate conta;
  private volatile long validade;
  private volatile boolean pronta;

  ProntidaoBanco(@Qualifier("catalogo") DataSource catalogo, DataSource conta) {
    this.catalogo = new JdbcTemplate(catalogo);
    this.conta = new JdbcTemplate(conta);
    this.catalogo.setQueryTimeout(3);
    this.conta.setQueryTimeout(3);
  }

  @PostConstruct
  void validarInicio() {
    if (!verificar()) throw new IllegalStateException("Schema/bancos indisponiveis ou catalogo vazio; aplicar migrations antes do deploy");
  }

  synchronized boolean verificar() {
    if (System.nanoTime() < validade) return pronta;
    try {
      validarCatalogo(catalogo);
      conta.execute("""
          SELECT l.owner_token, s.execucao_token, d.user_id
          FROM public.sync_locks l, public.coleta_status s, public.account_deletions d WHERE false
          """);
      pronta = Boolean.TRUE.equals(conta.queryForObject("""
          SELECT relrowsecurity FROM pg_class WHERE oid = 'public.account_deletions'::regclass
          """, Boolean.class));
    } catch (RuntimeException erro) { pronta = false; }
    validade = System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos();
    return pronta;
  }

  static void validarCatalogo(JdbcTemplate jdbc) {
    jdbc.execute("""
        SELECT g.rank_updated_at, o.region, h.region, d.short_description, a.api_name
        FROM public.games g, public.offers o, public.price_history h,
          public.game_details_en d, public.game_achievements_en a WHERE false
        """);
    boolean pronto = Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM public.games)
          AND EXISTS(SELECT 1 FROM pg_index WHERE indexrelid = to_regclass('public.idx_games_rank') AND indisvalid)
          AND EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid = 'public.offers'::regclass
            AND conname = 'offers_game_id_source_store_name_region_key')
          AND NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid = 'public.offers'::regclass
            AND conname = 'offers_game_id_source_store_name_key')
        """, Boolean.class));
    if (!pronto) throw new IllegalStateException("Catalogo ainda nao esta pronto");
  }
}
