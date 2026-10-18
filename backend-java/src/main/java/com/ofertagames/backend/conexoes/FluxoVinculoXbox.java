package com.ofertagames.backend.conexoes;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * OpenXBL nao documenta eco de state/PKCE. Exige inicio autenticado no mesmo navegador e,
 * apos o claim, consentimento explicito para o gamertag retornado antes de gravar o vinculo.
 * Tokens ficam somente no servidor. Restart/eviction invalida o fluxo: o usuario inicia de novo.
 */
@Service
class FluxoVinculoXbox {
  private final Cache<String, String> inicios;
  private final Cache<String, Pendente> confirmacoes;
  private final ClienteXbl xbl;
  private final RepositorioConexoesXbox conexoes;

  @Autowired
  FluxoVinculoXbox(ClienteXbl xbl, RepositorioConexoesXbox conexoes) {
    this(xbl, conexoes, Ticker.systemTicker());
  }

  FluxoVinculoXbox(ClienteXbl xbl, RepositorioConexoesXbox conexoes, Ticker ticker) {
    this.xbl = xbl;
    this.conexoes = conexoes;
    inicios = Caffeine.newBuilder().ticker(ticker).expireAfterWrite(Duration.ofMinutes(10)).maximumSize(500).build();
    confirmacoes = Caffeine.newBuilder().ticker(ticker).expireAfterWrite(Duration.ofMinutes(5)).maximumSize(500).build();
  }

  Inicio iniciar(String usuario) {
    if (!xbl.configurada()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
    String tentativa = UUID.randomUUID().toString();
    inicios.put(tentativa, usuario);
    return new Inicio(tentativa, "https://api.xbl.io/app/auth/" + xbl.appKey());
  }

  Previa preparar(String usuario, String tentativa, String code) {
    if (tentativa == null || code == null || code.isBlank() || code.length() > 2048
        || !inicios.asMap().remove(tentativa, usuario)) throw invalido();
    var claim = xbl.trocarCodigo(code);
    if (claim == null || claim.xuid() == null || claim.xuid().isBlank()
        || claim.gamertag() == null || claim.gamertag().isBlank()
        || claim.tokenUsuario() == null || claim.tokenUsuario().isBlank()) throw invalido();
    String confirmacao = UUID.randomUUID().toString();
    confirmacoes.put(confirmacao, new Pendente(usuario, claim));
    return new Previa(confirmacao, claim.gamertag(), claim.xuid());
  }

  void confirmar(String usuario, String confirmacao) {
    Pendente pendente = confirmacao == null ? null : confirmacoes.getIfPresent(confirmacao);
    if (pendente == null || !pendente.usuario().equals(usuario)
        || !confirmacoes.asMap().remove(confirmacao, pendente)) throw invalido();
    var c = pendente.claim();
    conexoes.salvarConexao(usuario, c.xuid(), c.gamertag(), c.avatar(), c.gamerscore(), c.tokenUsuario());
  }

  private ResponseStatusException invalido() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Conexao Xbox expirada ou invalida; inicie novamente");
  }

  record Inicio(String tentativa, String url) {}
  record Previa(String confirmacao, String gamertag, String xuid) {}
  private record Pendente(String usuario, ClienteXbl.RespostaClaimXbl claim) {}
}
