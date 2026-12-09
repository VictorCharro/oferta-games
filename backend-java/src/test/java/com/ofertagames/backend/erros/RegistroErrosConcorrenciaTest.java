package com.ofertagames.backend.erros;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Teto de assinaturas aguardando a 2a ocorrencia deve valer sob concorrencia (#86). */
class RegistroErrosConcorrenciaTest {

  @Test void removeEAddContinuamCorretos() {
    Set<String> set = RegistroErros.novoConjuntoAguardando(3);
    set.add("a");
    assertTrue(set.remove("a"));
    assertFalse(set.remove("a"));
    set.add("a"); set.add("b"); set.add("c"); set.add("d");
    assertEquals(3, set.size());
    assertFalse(set.contains("a"));
  }

  @Test void tetoSeSustentaComVariasThreads() throws Exception {
    int teto = 2000;
    for (int rodada = 0; rodada < 5; rodada++) {
      Set<String> set = RegistroErros.novoConjuntoAguardando(teto);
      ExecutorService pool = Executors.newFixedThreadPool(16);
      List<Future<?>> tarefas = new ArrayList<>();
      for (int t = 0; t < 16; t++) {
        int id = t;
        tarefas.add(pool.submit(() -> {
          for (int i = 0; i < 20_000; i++) {
            String chave = id + "-" + i;
            set.add(chave);
            if (i % 3 == 0) set.remove(chave);
          }
        }));
      }
      for (Future<?> f : tarefas) f.get(60, TimeUnit.SECONDS);
      pool.shutdownNow();
      assertTrue(set.size() <= teto, "tamanho " + set.size() + " passou do teto");
    }
  }
}
