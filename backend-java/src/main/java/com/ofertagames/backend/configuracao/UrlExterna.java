package com.ofertagames.backend.configuracao;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.function.Function;

/**
 * Validacao de URL antes de o backend fazer uma requisicao por ordem de dado externo (#85).
 *
 * <p>Exige https e recusa destino que resolva pra endereco interno (loopback, privado, link-local
 * e o metadata da nuvem em 169.254.169.254, CGNAT, multicast, ULA do IPv6). Evita varredura cega da
 * rede do compose ({@code catalogo-db}, {@code umami}) por uma URL vinda da ITAD ou de uma tag do
 * HTML de terceiros. Quem segue redirecionamento precisa validar CADA salto.
 *
 * <p>Limite conhecido: a checagem resolve o DNS antes e o cliente resolve de novo ao conectar
 * (DNS rebinding); como a resposta e descartada e o alvo vem de fonte quase confiavel, o risco
 * restante e baixo.
 */
public final class UrlExterna {
  private UrlExterna() {}

  public static boolean segura(URI uri) {
    return segura(uri, host -> {
      try {
        return InetAddress.getAllByName(host);
      } catch (UnknownHostException erro) {
        return new InetAddress[0];
      }
    });
  }

  static boolean segura(URI uri, Function<String, InetAddress[]> resolvedor) {
    if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())) return false;
    // Credencial na URL (https://usuario@host) e usada pra enganar leitura do host.
    if (uri.getUserInfo() != null) return false;
    String host = uri.getHost();
    if (host == null || host.isBlank()) return false;
    InetAddress[] enderecos = resolvedor.apply(host);
    if (enderecos == null || enderecos.length == 0) return false;
    for (InetAddress endereco : enderecos) {
      if (!enderecoPublico(endereco)) return false;
    }
    return true;
  }

  static boolean enderecoPublico(InetAddress a) {
    if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
        || a.isSiteLocalAddress() || a.isMulticastAddress()) {
      return false;
    }
    byte[] b = a.getAddress();
    if (b.length == 4) {
      int primeiro = b[0] & 0xff;
      int segundo = b[1] & 0xff;
      if (primeiro == 0) return false;                              // 0.0.0.0/8
      if (primeiro == 100 && segundo >= 64 && segundo <= 127) return false; // CGNAT 100.64/10
      if (primeiro == 198 && (segundo == 18 || segundo == 19)) return false; // benchmark 198.18/15
      if (primeiro >= 240) return false;                            // reservado/broadcast
    } else if (b.length == 16) {
      if ((b[0] & 0xfe) == 0xfc) return false;                      // ULA fc00::/7
    }
    return true;
  }
}
