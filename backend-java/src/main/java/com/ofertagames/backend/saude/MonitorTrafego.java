package com.ofertagames.backend.saude;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Contadores de trafego da API para a aba Saude do admin: quem mais pede (IP e user-agent), quantos
 * 429/5xx e latencia por rota. Tudo em memoria e limitado (some no deploy e guarda so a ultima hora).
 * Nao guarda corpo, query string nem cabecalho de autorizacao.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class MonitorTrafego extends OncePerRequestFilter {
  private static final Pattern ROBO = Pattern.compile(
      "bot|crawl|spider|slurp|claude|gpt|bytespider|ahrefs|semrush|mj12|petal|meta-webindexer|facebookexternalhit|python-requests|curl|wget|scrapy|go-http-client|headless",
      Pattern.CASE_INSENSITIVE);
  private static final Pattern SEGMENTO_VARIAVEL = Pattern.compile("^(\\d+|[0-9a-f-]{16,}|.*[0-9].*)$");
  private static final int MINUTOS = 60;

  public record Minuto(long epochMinuto, long requisicoes, long limitadas, long erros5xx) {}

  public record Cliente(String ip, String agente, boolean robo, long requisicoes, long limitadas, String ultimaRota) {}

  public record Rota(String rota, long requisicoes, long erros5xx, double mediaMs, long maximoMs) {}

  public record Resumo(long requisicoes, long limitadas, long erros5xx, long robos, List<Minuto> porMinuto,
      List<Cliente> topClientes, List<Rota> topRotas, List<Rota> rotasLentas) {}

  private static final class ContCliente {
    final String agente;
    final boolean robo;
    final AtomicLong total = new AtomicLong();
    final AtomicLong limitadas = new AtomicLong();
    volatile String ultimaRota = "";

    ContCliente(String agente, boolean robo) {
      this.agente = agente;
      this.robo = robo;
    }
  }

  private static final class ContRota {
    final AtomicLong total = new AtomicLong();
    final AtomicLong erros = new AtomicLong();
    final AtomicLong somaMs = new AtomicLong();
    final AtomicLong maxMs = new AtomicLong();
  }

  private final long[] minutoId = new long[MINUTOS];
  private final long[] reqs = new long[MINUTOS];
  private final long[] lims = new long[MINUTOS];
  private final long[] errs = new long[MINUTOS];

  private final Cache<String, ContCliente> clientes = Caffeine.newBuilder()
      .expireAfterAccess(Duration.ofHours(1)).maximumSize(20_000).build();
  private final Cache<String, ContRota> rotas = Caffeine.newBuilder()
      .expireAfterAccess(Duration.ofHours(1)).maximumSize(500).build();
  private final ConcurrentHashMap<String, Boolean> ignorado = new ConcurrentHashMap<>();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest requisicao) {
    String uri = requisicao.getRequestURI();
    // O proprio painel e o health check nao representam trafego de visitante.
    return uri.startsWith("/actuator") || uri.startsWith("/api/admin");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest requisicao, HttpServletResponse resposta, FilterChain cadeia)
      throws ServletException, IOException {
    long inicio = System.nanoTime();
    try {
      cadeia.doFilter(requisicao, resposta);
    } finally {
      registrar(requisicao, resposta.getStatus(), (System.nanoTime() - inicio) / 1_000_000);
    }
  }

  void registrar(HttpServletRequest requisicao, int status, long ms) {
    String rota = normalizar(requisicao.getRequestURI());
    String ip = ipCliente(requisicao);
    String agente = familiaAgente(requisicao.getHeader("User-Agent"));
    boolean robo = ROBO.matcher(requisicao.getHeader("User-Agent") == null ? "" : requisicao.getHeader("User-Agent")).find();
    boolean limitada = status == 429;
    boolean erro = status >= 500;

    long minuto = System.currentTimeMillis() / 60_000;
    int pos = (int) (minuto % MINUTOS);
    synchronized (minutoId) {
      if (minutoId[pos] != minuto) {
        minutoId[pos] = minuto;
        reqs[pos] = 0;
        lims[pos] = 0;
        errs[pos] = 0;
      }
      reqs[pos]++;
      if (limitada) lims[pos]++;
      if (erro) errs[pos]++;
    }

    ContCliente c = clientes.get(ip, k -> new ContCliente(agente, robo));
    c.total.incrementAndGet();
    if (limitada) c.limitadas.incrementAndGet();
    c.ultimaRota = rota;

    ContRota r = rotas.get(rota, k -> new ContRota());
    r.total.incrementAndGet();
    if (erro) r.erros.incrementAndGet();
    r.somaMs.addAndGet(ms);
    r.maxMs.accumulateAndGet(ms, Math::max);
  }

  public Resumo resumo() {
    long agora = System.currentTimeMillis() / 60_000;
    List<Minuto> serie = new ArrayList<>();
    long totalReq = 0, totalLim = 0, totalErr = 0;
    synchronized (minutoId) {
      for (long m = agora - MINUTOS + 1; m <= agora; m++) {
        int pos = (int) (m % MINUTOS);
        boolean valido = minutoId[pos] == m;
        long q = valido ? reqs[pos] : 0, l = valido ? lims[pos] : 0, e = valido ? errs[pos] : 0;
        serie.add(new Minuto(m, q, l, e));
        totalReq += q;
        totalLim += l;
        totalErr += e;
      }
    }
    List<Cliente> top = new ArrayList<>();
    long robos = 0;
    for (var entrada : clientes.asMap().entrySet()) {
      var c = entrada.getValue();
      if (c.robo) robos += c.total.get();
      top.add(new Cliente(entrada.getKey(), c.agente, c.robo, c.total.get(), c.limitadas.get(), c.ultimaRota));
    }
    top.sort(Comparator.comparingLong(Cliente::requisicoes).reversed());

    List<Rota> todasRotas = new ArrayList<>();
    for (var entrada : rotas.asMap().entrySet()) {
      var r = entrada.getValue();
      long n = Math.max(1, r.total.get());
      todasRotas.add(new Rota(entrada.getKey(), r.total.get(), r.erros.get(), (double) r.somaMs.get() / n, r.maxMs.get()));
    }
    List<Rota> maisPedidas = todasRotas.stream().sorted(Comparator.comparingLong(Rota::requisicoes).reversed()).limit(10).toList();
    List<Rota> maisLentas = todasRotas.stream().filter(r -> r.requisicoes() >= 3)
        .sorted(Comparator.comparingDouble(Rota::mediaMs).reversed()).limit(10).toList();
    return new Resumo(totalReq, totalLim, totalErr, robos, serie, top.stream().limit(10).toList(), maisPedidas, maisLentas);
  }

  /** Mantem so os primeiros segmentos e troca ids por {id}: evita uma chave por jogo. */
  static String normalizar(String uri) {
    String[] partes = uri.split("/");
    StringBuilder sb = new StringBuilder();
    int usados = 0;
    for (String p : partes) {
      if (p.isEmpty()) continue;
      if (usados >= 3) break;
      sb.append('/').append(usados >= 1 && SEGMENTO_VARIAVEL.matcher(p).matches() ? "{id}" : p);
      usados++;
    }
    return sb.isEmpty() ? "/" : sb.toString();
  }

  static String familiaAgente(String ua) {
    if (ua == null || ua.isBlank()) return "(sem user-agent)";
    String baixo = ua.toLowerCase();
    for (String nome : new String[] {"claudebot", "gptbot", "googlebot", "bingbot", "bytespider", "ahrefsbot",
        "semrushbot", "meta-webindexer", "petalbot", "amazonbot", "applebot", "facebookexternalhit"}) {
      if (baixo.contains(nome)) return nome;
    }
    if (baixo.contains("vercel") || baixo.contains("node")) return "SSR/Node";
    if (baixo.contains("python")) return "python";
    if (baixo.contains("curl")) return "curl";
    if (baixo.contains("edg/")) return "Edge";
    if (baixo.contains("firefox")) return "Firefox";
    if (baixo.contains("chrome")) return "Chrome";
    if (baixo.contains("safari")) return "Safari";
    return ua.length() > 40 ? ua.substring(0, 40) : ua;
  }

  private static String ipCliente(HttpServletRequest requisicao) {
    String encaminhado = requisicao.getHeader("X-Forwarded-For");
    if (encaminhado == null || encaminhado.isBlank()) return requisicao.getRemoteAddr();
    String[] partes = encaminhado.split(",");
    return partes[partes.length - 1].trim();
  }
}
