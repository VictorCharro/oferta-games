package com.ofertagames.backend.jogos;

public record ResultadoAtualizacaoJogo(boolean ok, int updated, java.util.List<String> regioesPendentes) {
  public ResultadoAtualizacaoJogo(boolean ok, int updated) { this(ok, updated, java.util.List.of()); }
  public ResultadoAtualizacaoJogo { regioesPendentes = java.util.List.copyOf(regioesPendentes); }
}
