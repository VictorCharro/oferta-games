package com.ofertagames.backend.saude;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Tira uma amostra da VM e da JVM por minuto e guarda as ultimas 24h em memoria (some no deploy). */
@Component
public class AmostradorSaude {
  static final int MAXIMO = 24 * 60;

  public record Amostra(Instant em, double carga, double cargaPorCpu, long memoriaUsadaMb, long memoriaTotalMb,
      long heapUsadoMb, int threads, double discoUsadoPct) {}

  private final ArrayDeque<Amostra> amostras = new ArrayDeque<>();

  @Scheduled(fixedDelay = 60_000, initialDelay = 5_000)
  void coletar() {
    Amostra a = tirar();
    synchronized (amostras) {
      amostras.addLast(a);
      while (amostras.size() > MAXIMO) amostras.removeFirst();
    }
  }

  public Amostra atual() {
    return tirar();
  }

  /** Historico das ultimas 24h, reduzido a no maximo {@code pontos} amostras. */
  public List<Amostra> historico(int pontos) {
    List<Amostra> copia;
    synchronized (amostras) {
      copia = new ArrayList<>(amostras);
    }
    if (copia.size() <= pontos) return copia;
    List<Amostra> reduzida = new ArrayList<>();
    double passo = (double) copia.size() / pontos;
    for (int i = 0; i < pontos; i++) reduzida.add(copia.get((int) (i * passo)));
    return reduzida;
  }

  private static Amostra tirar() {
    var so = ManagementFactory.getOperatingSystemMXBean();
    int cpus = Math.max(1, so.getAvailableProcessors());
    double carga = Math.max(0, so.getSystemLoadAverage());
    long[] mem = memoriaMb();
    Runtime rt = Runtime.getRuntime();
    File raiz = new File("/");
    double disco = raiz.getTotalSpace() == 0 ? 0 : 100.0 * (raiz.getTotalSpace() - raiz.getUsableSpace()) / raiz.getTotalSpace();
    return new Amostra(Instant.now(), carga, carga / cpus, mem[0], mem[1],
        (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024), Thread.activeCount(), disco);
  }

  /** {usada, total} em MB lido de /proc/meminfo; {0, 0} fora de Linux. */
  private static long[] memoriaMb() {
    try {
      long total = 0, disponivel = 0;
      for (String linha : Files.readAllLines(Path.of("/proc/meminfo"))) {
        if (linha.startsWith("MemTotal:")) total = kb(linha);
        else if (linha.startsWith("MemAvailable:")) disponivel = kb(linha);
      }
      return new long[] {(total - disponivel) / 1024, total / 1024};
    } catch (Exception erro) {
      return new long[] {0, 0};
    }
  }

  private static long kb(String linha) {
    return Long.parseLong(linha.replaceAll("[^0-9]", ""));
  }
}
