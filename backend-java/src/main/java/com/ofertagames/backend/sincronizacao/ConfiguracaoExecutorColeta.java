package com.ofertagames.backend.sincronizacao;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
class ConfiguracaoExecutorColeta {
  @Bean("executorColetaManual")
  ThreadPoolTaskExecutor executorColetaManual() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(1);
    executor.setThreadNamePrefix("coleta-manual-");
    executor.initialize();
    return executor;
  }

  /**
   * Detalhes da Steam em ingles sob demanda (ServicoDetalhesInglesSobDemanda). Separado do manual
   * pra visita no site em ingles nao disputar a unica vaga dele com conquistas e coletas do admin.
   * Fila curta: visita que nao coube so ganha o ingles numa proxima.
   */
  @Bean("executorDetalhesIngles")
  ThreadPoolTaskExecutor executorDetalhesIngles() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(20);
    executor.setThreadNamePrefix("detalhes-en-");
    executor.initialize();
    return executor;
  }
}
