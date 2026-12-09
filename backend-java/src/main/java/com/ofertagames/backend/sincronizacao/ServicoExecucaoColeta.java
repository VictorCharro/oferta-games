package com.ofertagames.backend.sincronizacao;

import com.ofertagames.backend.alertas.NotificadorWhatsapp;
import jakarta.annotation.PreDestroy;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Lease compartilhado e renovavel; somente seu proprietario pode renovar, finalizar ou liberar. */
@Service
public class ServicoExecucaoColeta {
  private static final Logger logger = LoggerFactory.getLogger(ServicoExecucaoColeta.class);
  private static final String BLOQUEIO = "coleta-oferta-games";
  private final RepositorioControleColeta controle;
  private final EstadoColeta estado;
  private final NotificadorWhatsapp whatsapp;
  private final AtomicReference<Thread> executando = new AtomicReference<>();
  private final AtomicBoolean parando = new AtomicBoolean();
  private final ScheduledExecutorService renovacoes = Executors.newSingleThreadScheduledExecutor(r -> {
    Thread t = new Thread(r, "renovacao-trava-coleta"); t.setDaemon(true); return t;
  });

  ServicoExecucaoColeta(RepositorioControleColeta controle, EstadoColeta estado, NotificadorWhatsapp whatsapp) {
    this.controle = controle; this.estado = estado; this.whatsapp = whatsapp;
  }

  public boolean executar(String tipo, Supplier<ResultadoRodadaColeta> coleta) {
    Thread thread = Thread.currentThread();
    if (parando.get()) return false;
    if (!executando.compareAndSet(null, thread)) {
      logger.info("Coleta {} pulada: esta instancia ja esta rodando outra coleta", tipo);
      return false;
    }
    String token = UUID.randomUUID().toString();
    boolean adquirida = false;
    ScheduledFuture<?> renovacao = null;
    AtomicBoolean perdeu = new AtomicBoolean();
    AtomicBoolean ativa = new AtomicBoolean(true);
    long inicio = System.nanoTime();
    try {
      adquirida = controle.tentarAdquirir(BLOQUEIO, token);
      if (!adquirida) {
        logger.info("Coleta {} pulada: a trava esta com outra coleta", tipo);
        return false;
      }
      if (parando.get()) return false;
      renovacao = renovacoes.scheduleAtFixedRate(() -> {
        try {
          if (!controle.renovar(BLOQUEIO, token)) throw new IllegalStateException("Proprietario da trava mudou");
        } catch (RuntimeException erro) {
          synchronized (ativa) {
            if (ativa.get()) {
              perdeu.set(true);
              thread.interrupt();
              logger.warn("Renovacao da trava falhou; interrompendo coleta de {}", tipo);
            }
          }
        }
      }, 30, 30, TimeUnit.SECONDS);
      // Incluido no try/finally: falha no registro de inicio tambem libera a trava.
      estado.iniciar(tipo, token);
      ResultadoRodadaColeta resultado = coleta.get();
      if (perdeu.get() || thread.isInterrupted() || !controle.renovar(BLOQUEIO, token)) {
        throw new IllegalStateException("Coleta interrompida ou sem propriedade da trava");
      }
      estado.concluir(tipo, token, resultado, duracao(inicio));
      return true;
    } catch (RuntimeException erro) {
      if (adquirida && parando.get()) {
        // Deploy/desligamento no meio da rodada: a interrupcao faz a proxima conexao falhar
        // (CannotGetJdbcConnectionException em 08/12/2026) e isso nao e defeito da coleta.
        // Limpa a marca de interrupcao pra conseguir registrar e liberar a trava.
        Thread.interrupted();
        logger.info("Coleta {} interrompida pelo desligamento do backend", tipo);
        try { estado.interromper(tipo, token); }
        catch (RuntimeException registro) { logger.warn("Interrupcao de {} nao registrada", tipo); }
        return false;
      }
      if (adquirida) {
        try { estado.falhar(tipo, token, erro, duracao(inicio)); }
        catch (RuntimeException registro) { erro.addSuppressed(registro); }
        whatsapp.avisarFalhaDeColeta(tipo, EstadoColeta.resumirErro(erro));
      }
      throw erro;
    } finally {
      synchronized (ativa) { ativa.set(false); }
      if (renovacao != null) renovacao.cancel(false);
      if (adquirida) {
        try { controle.liberar(BLOQUEIO, token); }
        catch (RuntimeException erro) { logger.warn("Trava nao liberada; aguardara expiracao do lease"); }
      }
      executando.compareAndSet(thread, null);
      if (parando.get()) renovacoes.shutdown();
    }
  }

  /** Interrompe o trabalho; a trava so e liberada quando ele realmente sair do finally. */
  @PreDestroy
  void liberarTravaAoParar() {
    parando.set(true);
    Thread thread = executando.get();
    if (thread != null) thread.interrupt();
    else renovacoes.shutdown();
  }

  public EstadoColeta.RegistroColeta consultar(String tipo) { return estado.consultar(tipo); }
  private static long duracao(long inicio) { return (System.nanoTime() - inicio) / 1_000_000; }
}
