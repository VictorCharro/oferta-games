package com.ofertagames.backend.erros;

import com.ofertagames.backend.comum.LimitePorJanela;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Abre uma issue no GitHub (label {@code erro}) pra cada erro de runtime novo, a partir do mesmo
 * agrupamento por assinatura da aba Erros do admin ({@link RegistroErros}). Pedido do dono em
 * 07/12/2026: o erro vira tarefa rastreavel sem ninguem precisar abrir o admin.
 *
 * <p><b>Uma issue por assinatura.</b> O titulo termina com {@code [12 primeiros hex da
 * assinatura]}; e assim que a issue e achada de novo (lista as issues com a label uma vez por
 * processo e guarda em memoria). Primeira ocorrencia cria; issue fechada que volta a ocorrer e
 * reaberta com comentario; erro ja aberto so ganha comentario com a contagem no maximo uma vez a
 * cada {@link #INTERVALO_COMENTARIO}. Nunca um comentario por ocorrencia.
 *
 * <p><b>Nunca atrapalha a requisicao:</b> o chamador so poe a tarefa numa fila de uma thread
 * (fila cheia = descarta e loga). Falha do GitHub vira log. Freios contra robo que gera erro em
 * massa: teto de chamadas por hora, teto de issues novas por hora e por dia, e pausa de
 * {@link #PAUSA_APOS_FALHAS} depois de {@value #FALHAS_PARA_PAUSAR} falhas seguidas (token
 * errado, GitHub fora).
 *
 * <p><b>Sem dado pessoal:</b> mensagem, pilha e rota passam por {@link #limpar} (e-mail, IP,
 * token, JWT, UUID, SteamID e parametros de segredo viram marcador) e sao cortadas. Nao vai
 * user-agent, cabecalho nem query string.
 *
 * <p><b>Desligado por padrao</b> ({@code GITHUB_ISSUES_TOKEN} vazio). Token fine-grained so com
 * "Issues: Read and write" no repositorio — ver doc.md, "Quando algo cair".
 */
@Component
public class NotificadorGithub {
  private static final Logger logger = LoggerFactory.getLogger(NotificadorGithub.class);

  static final int CHAMADAS_POR_HORA = 30;
  static final int ISSUES_NOVAS_POR_HORA = 10;
  static final int ISSUES_NOVAS_POR_DIA = 30;
  static final int FALHAS_PARA_PAUSAR = 3;
  static final Duration PAUSA_APOS_FALHAS = Duration.ofMinutes(30);
  static final Duration INTERVALO_COMENTARIO = Duration.ofHours(24);
  private static final int PAGINAS_MAXIMAS = 10;
  private static final int TAMANHO_FILA = 100;
  private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("America/Sao_Paulo"));
  private static final Pattern MARCADOR_TITULO = Pattern.compile("\\[([0-9a-f]{12})\\]\\s*$");

  enum Tipo { NOVO, REABERTO, OCORRENCIA }

  record Evento(Tipo tipo, String origem, String chave, String mensagem, String detalhe, String pagina) {}

  /** Estado conhecido de uma issue. {@code ultimoAviso}: criacao, reabertura ou ultimo comentario. */
  static final class Issue {
    final long numero;
    volatile boolean aberta;
    volatile Instant ultimoAviso;

    Issue(long numero, boolean aberta, Instant ultimoAviso) {
      this.numero = numero;
      this.aberta = aberta;
      this.ultimoAviso = ultimoAviso;
    }
  }

  private final RestClient http;
  private final boolean habilitado;
  private final String caminhoRepo;
  private final String label;
  private final Set<String> origens;
  private final Executor executor;
  private final Clock relogio;

  private final LimitePorJanela chamadasHora = new LimitePorJanela(CHAMADAS_POR_HORA, Duration.ofHours(1));
  private final LimitePorJanela novasHora = new LimitePorJanela(ISSUES_NOVAS_POR_HORA, Duration.ofHours(1));
  private final LimitePorJanela novasDia = new LimitePorJanela(ISSUES_NOVAS_POR_DIA, Duration.ofDays(1));

  private final Map<String, Issue> issues = new ConcurrentHashMap<>();
  private final Map<String, Integer> pendentes = new ConcurrentHashMap<>();
  private final Set<String> naFila = ConcurrentHashMap.newKeySet();
  private volatile boolean cacheCarregado;
  private int falhasSeguidas;
  private Instant pausadoAte = Instant.EPOCH;

  @Autowired
  NotificadorGithub(
      RestClient.Builder builder,
      @Value("${app.alerta.github.token:}") String token,
      @Value("${app.alerta.github.repositorio:VictorCharro/oferta-games}") String repositorio,
      @Value("${app.alerta.github.label:erro}") String label,
      @Value("${app.alerta.github.origens:servidor,navegador}") String origens) {
    this(builder, token, repositorio, label, origens, filaDeUmaThread(), Clock.systemUTC());
  }

  NotificadorGithub(RestClient.Builder builder, String token, String repositorio, String label, String origens,
      Executor executor, Clock relogio) {
    this.habilitado = token != null && !token.isBlank() && repositorio != null && repositorio.contains("/");
    this.http = builder.baseUrl("https://api.github.com")
        .defaultHeader("Accept", "application/vnd.github+json")
        .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
        .defaultHeader("User-Agent", "oferta-games-backend")
        .defaultHeader("Authorization", "Bearer " + (token == null ? "" : token.strip()))
        .build();
    this.caminhoRepo = "/repos/" + (repositorio == null ? "" : repositorio.strip());
    this.label = label;
    this.origens = Arrays.stream(origens.split(",")).map(String::strip).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    this.executor = executor;
    this.relogio = relogio;
  }

  private static Executor filaDeUmaThread() {
    // Uma thread so: as tarefas da mesma assinatura rodam em ordem, sem duas criarem a mesma issue.
    return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(TAMANHO_FILA),
        tarefa -> {
          Thread t = new Thread(tarefa, "issue-github");
          t.setDaemon(true);
          return t;
        },
        (tarefa, fila) -> logger.warn("Issue de erro descartada: fila do GitHub cheia"));
  }

  /** Assinatura nunca vista (primeira ocorrencia). */
  public void erroNovo(String origem, String assinatura, String mensagem, String detalhe, String pagina) {
    agendar(new Evento(Tipo.NOVO, origem, chave(assinatura), mensagem, detalhe, pagina), true);
  }

  /** Erro marcado como resolvido no admin voltou a acontecer. */
  public void erroReaberto(String origem, String assinatura, String mensagem, String detalhe, String pagina) {
    agendar(new Evento(Tipo.REABERTO, origem, chave(assinatura), mensagem, detalhe, pagina), true);
  }

  /**
   * Mais uma ocorrencia de um erro ja ativo. Chamado em TODA ocorrencia: so conta em memoria e so
   * agenda trabalho quando ha algo a fazer (sem issue ainda, issue fechada ou comentario vencido).
   */
  public void ocorrencia(String origem, String assinatura, String mensagem, String detalhe, String pagina) {
    if (!habilitado || !origens.contains(origem)) return;
    String chave = chave(assinatura);
    pendentes.merge(chave, 1, Integer::sum);
    Issue issue = issues.get(chave);
    boolean temTrabalho = !cacheCarregado || issue == null || !issue.aberta
        || Duration.between(issue.ultimoAviso, relogio.instant()).compareTo(INTERVALO_COMENTARIO) >= 0;
    if (temTrabalho) agendar(new Evento(Tipo.OCORRENCIA, origem, chave, mensagem, detalhe, pagina), false);
  }

  private void agendar(Evento evento, boolean sempre) {
    if (!habilitado || !origens.contains(evento.origem())) return;
    // Ocorrencia repetida com tarefa ja na fila nao enfileira outra (rajada de um mesmo erro).
    if (!sempre && !naFila.add(evento.chave())) return;
    try {
      executor.execute(() -> {
        naFila.remove(evento.chave());
        processar(evento);
      });
    } catch (RuntimeException falha) {
      naFila.remove(evento.chave());
      logger.warn("Nao foi possivel agendar issue de erro: {}", falha.toString());
    }
  }

  void processar(Evento evento) {
    try {
      if (relogio.instant().isBefore(pausadoAte)) return;
      if (!cacheCarregado) carregarIssues();
      Issue issue = issues.get(evento.chave());
      Instant agora = relogio.instant();

      if (issue == null) {
        if (!novasHora.tentarConsumir() || !novasDia.tentarConsumir()) {
          logger.warn("Issue de erro nao criada: teto de issues novas atingido ({})", evento.chave());
          return;
        }
        if (!podeChamar()) return;
        long numero = criarIssue(evento);
        issues.put(evento.chave(), new Issue(numero, true, agora));
        pendentes.remove(evento.chave());
        logger.info("Issue #{} criada para o erro {}", numero, evento.chave());
      } else if (!issue.aberta) {
        if (!podeChamar()) return;
        comentar(issue, "Voltou a ocorrer depois de fechada; reaberta automaticamente.", evento);
        alterarEstado(issue.numero, "open");
        issue.aberta = true;
        issue.ultimoAviso = agora;
      } else if (evento.tipo() == Tipo.REABERTO) {
        if (!podeChamar()) return;
        comentar(issue, "Estava marcado como resolvido na aba Erros do admin e voltou a ocorrer.", evento);
        issue.ultimoAviso = agora;
      } else if (Duration.between(issue.ultimoAviso, agora).compareTo(INTERVALO_COMENTARIO) >= 0
          && pendentes.getOrDefault(evento.chave(), 0) > 0) {
        if (!podeChamar()) return;
        comentar(issue, "Continua ocorrendo.", evento);
        issue.ultimoAviso = agora;
      } else {
        return;
      }
      falhasSeguidas = 0;
    } catch (RuntimeException falha) {
      registrarFalha(falha);
    }
  }

  private boolean podeChamar() {
    if (chamadasHora.tentarConsumir()) return true;
    logger.warn("Chamada ao GitHub descartada: teto de {}/hora atingido", CHAMADAS_POR_HORA);
    return false;
  }

  private void registrarFalha(RuntimeException falha) {
    String motivo = falha instanceof RestClientResponseException http
        ? "HTTP " + http.getStatusCode().value() + dicaDeConfiguracao(http.getStatusCode())
        : falha.toString();
    logger.warn("Falha ao criar/atualizar issue de erro no GitHub: {}", motivo);
    if (++falhasSeguidas >= FALHAS_PARA_PAUSAR) {
      pausadoAte = relogio.instant().plus(PAUSA_APOS_FALHAS);
      falhasSeguidas = 0;
      logger.warn("Issues de erro pausadas por {} min depois de {} falhas seguidas", PAUSA_APOS_FALHAS.toMinutes(), FALHAS_PARA_PAUSAR);
    }
  }

  private static String dicaDeConfiguracao(HttpStatusCode status) {
    int codigo = status.value();
    if (codigo == 401) return " (token invalido ou vencido: GITHUB_ISSUES_TOKEN)";
    if (codigo == 403 || codigo == 404) return " (token sem permissao de Issues nesse repositorio ou repositorio errado)";
    return "";
  }

  private void carregarIssues() {
    for (int pagina = 1; pagina <= PAGINAS_MAXIMAS; pagina++) {
      int numeroPagina = pagina;
      List<Map<String, Object>> lista = http.get()
          .uri(uri -> uri.path(caminhoRepo + "/issues")
              .queryParam("labels", "{label}").queryParam("state", "all")
              .queryParam("per_page", 100).queryParam("page", numeroPagina)
              .build(Map.of("label", label)))
          .retrieve()
          .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {});
      if (lista == null || lista.isEmpty()) break;
      for (Map<String, Object> item : lista) {
        if (item.containsKey("pull_request")) continue;
        Matcher marcador = MARCADOR_TITULO.matcher(String.valueOf(item.get("title")));
        if (!marcador.find()) continue;
        Instant atualizada = item.get("updated_at") instanceof String texto ? Instant.parse(texto) : relogio.instant();
        issues.putIfAbsent(marcador.group(1), new Issue(((Number) item.get("number")).longValue(),
            "open".equals(item.get("state")), atualizada));
      }
      if (lista.size() < 100) break;
    }
    cacheCarregado = true;
  }

  private long criarIssue(Evento evento) {
    Map<String, Object> criada = http.post()
        .uri(caminhoRepo + "/issues")
        .body(Map.of("title", titulo(evento), "body", corpo(evento), "labels", List.of(label)))
        .retrieve()
        .body(new ParameterizedTypeReference<Map<String, Object>>() {});
    if (criada == null || !(criada.get("number") instanceof Number numero)) {
      throw new IllegalStateException("GitHub nao devolveu o numero da issue");
    }
    // O GitHub descarta label em silencio quando o token nao pode aplica-la. Sem a label, a issue
    // nao e achada depois de reiniciar e o mesmo erro ganharia outra issue: avisa alto no log.
    if (!String.valueOf(criada.get("labels")).contains("name=" + label)) {
      logger.warn("Issue #{} criada SEM a label \"{}\": crie a label no repositorio e confira a permissao do token",
          numero, label);
    }
    return numero.longValue();
  }

  private void comentar(Issue issue, String abertura, Evento evento) {
    int ocorrencias = pendentes.getOrDefault(evento.chave(), 0);
    pendentes.remove(evento.chave());
    String texto = abertura + "\n\n"
        + "- Ocorrencias desde o ultimo aviso: " + Math.max(1, ocorrencias) + " (contagem total na aba Erros do admin)\n"
        + "- Ultima: " + FORMATO.format(relogio.instant()) + " (Brasilia)" + rota(evento.pagina()) + "\n";
    http.post()
        .uri(caminhoRepo + "/issues/" + issue.numero + "/comments")
        .body(Map.of("body", texto))
        .retrieve()
        .toBodilessEntity();
  }

  private void alterarEstado(long numero, String estado) {
    http.patch()
        .uri(caminhoRepo + "/issues/" + numero)
        .body(Map.of("state", estado))
        .retrieve()
        .toBodilessEntity();
  }

  String titulo(Evento evento) {
    String primeiraLinha = limpar(evento.mensagem()).lines().findFirst().orElse("(sem mensagem)");
    // "com.x.y.QueryTimeoutException: ..." -> "QueryTimeoutException: ..."
    primeiraLinha = primeiraLinha.replaceFirst("^(?:[a-z_][\\w$]*\\.)+([A-Z][\\w$]*)", "$1");
    return "[ERRO] " + cortar(primeiraLinha, 150) + " [" + evento.chave() + "]";
  }

  String corpo(Evento evento) {
    String mensagem = cortar(limpar(evento.mensagem()), 1500);
    String pilha = evento.detalhe() == null ? "" : cortar(limpar(evento.detalhe()), 3000);
    StringBuilder corpo = new StringBuilder()
        .append("Erro registrado automaticamente pelo backend (origem: `").append(evento.origem()).append("`).\n\n")
        .append("- Assinatura: `").append(evento.chave()).append("` (mesmo agrupamento da aba Erros do admin)\n")
        .append("- Primeira ocorrencia: ").append(FORMATO.format(relogio.instant())).append(" (Brasilia)")
        .append(rota(evento.pagina())).append("\n\n")
        .append("### Mensagem\n\n```\n").append(semCercas(mensagem)).append("\n```\n");
    if (!pilha.isBlank()) {
      corpo.append("\n### Pilha (so linhas do projeto, cortada)\n\n```\n").append(semCercas(pilha)).append("\n```\n");
    }
    return corpo.append("\nDetalhes e contagem: https://ofertagames.com/admin/coleta?aba=erros\n").toString();
  }

  private static String rota(String pagina) {
    if (pagina == null || pagina.isBlank()) return "";
    String semQuery = pagina.replaceAll("\\?.*$", "");
    return "\n- Rota: `" + semCercas(cortar(limpar(semQuery), 200)).replace("`", "'") + "`";
  }

  static String chave(String assinatura) {
    return assinatura == null || assinatura.length() < 12 ? String.valueOf(assinatura) : assinatura.substring(0, 12);
  }

  private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
  private static final Pattern BEARER = Pattern.compile("(?i)\\bbearer\\s+[\\w.~+/=-]+");
  private static final Pattern JWT = Pattern.compile("\\beyJ[\\w-]+\\.[\\w-]+\\.[\\w-]*");
  private static final Pattern SEGREDO_EM_PARAMETRO = Pattern.compile(
      "(?i)\\b(token|access_token|apikey|api_key|key|senha|password|secret|authorization|cookie|code)(\\s*[=:]\\s*)([^\\s&,;\"']+)");
  private static final Pattern UUID = Pattern.compile("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
  private static final Pattern STEAM_ID = Pattern.compile("\\b7656119\\d{10}\\b");
  private static final Pattern IPV4 = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
  private static final Pattern IPV6 = Pattern.compile(
      "(?i)(?<![\\w:])(?=[0-9a-f:]*::|(?:[0-9a-f]{1,4}:){3})[0-9a-f]{0,4}(?::[0-9a-f]{0,4}){2,7}(?![\\w:])");
  private static final Pattern TOKEN_LONGO = Pattern.compile("\\b[A-Za-z0-9_-]{40,}\\b");

  /** Tira dado pessoal e segredo de um texto de erro antes de ir pro GitHub. */
  static String limpar(String texto) {
    if (texto == null) return "";
    String limpo = EMAIL.matcher(texto).replaceAll("<email>");
    limpo = BEARER.matcher(limpo).replaceAll("Bearer <oculto>");
    limpo = JWT.matcher(limpo).replaceAll("<jwt>");
    limpo = SEGREDO_EM_PARAMETRO.matcher(limpo).replaceAll("$1$2<oculto>");
    limpo = UUID.matcher(limpo).replaceAll("<uuid>");
    limpo = STEAM_ID.matcher(limpo).replaceAll("<steamid>");
    limpo = IPV4.matcher(limpo).replaceAll("<ip>");
    limpo = IPV6.matcher(limpo).replaceAll("<ip>");
    return TOKEN_LONGO.matcher(limpo).replaceAll("<token>");
  }

  private static String semCercas(String texto) {
    return texto.replace("```", "'''");
  }

  private static String cortar(String texto, int max) {
    return texto.length() > max ? texto.substring(0, max) + "…" : texto;
  }
}
