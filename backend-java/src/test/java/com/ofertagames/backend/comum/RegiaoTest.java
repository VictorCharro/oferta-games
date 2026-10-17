package com.ofertagames.backend.comum;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RegiaoTest {
  @Test void parametroAusenteOuInvalidoCaiNoBrasil() {
    assertEquals(Regiao.BR, Regiao.deParametro(null));
    assertEquals(Regiao.BR, Regiao.deParametro("  "));
    assertEquals(Regiao.BR, Regiao.deParametro("XX"));
    assertEquals(Regiao.BR, Regiao.deParametro("BR' OR 1=1 --"));
  }

  @Test void aceitaRegiaoConhecidaEmQualquerCaixa() {
    assertEquals(Regiao.US, Regiao.deParametro("US"));
    assertEquals(Regiao.US, Regiao.deParametro(" us "));
  }

  @Test void moedaEFiltroSqlDeCadaRegiao() {
    assertEquals("BRL", Regiao.BR.moeda());
    assertEquals("USD", Regiao.US.moeda());
    assertEquals(" AND o.region = 'US'", Regiao.US.filtroSql("o"));
  }
}
