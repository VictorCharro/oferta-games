package com.ofertagames.backend.notificacoes;

import java.math.BigDecimal;

/**
 * @param tipo {@code "queda"} (alerta comum) ou {@code "meta_atingida"} (o preco cruzou a meta que
 *     o usuario definiu). Ver {@code RepositorioNotificacoes.registrarQueda}
 * @param moeda ISO 4217 dos precos ({@code BRL} ou {@code USD}): o alerta e da regiao em que o jogo
 *     e monitorado, e o site formata o valor por ela
 */
public record NotificacaoPreco(
    long id,
    String slug,
    String titulo,
    BigDecimal precoAnterior,
    BigDecimal precoAtual,
    String loja,
    String tipo,
    boolean lida,
    String criadaEm,
    String moeda
) {}
