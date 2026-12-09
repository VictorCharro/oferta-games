package com.ofertagames.backend.configuracao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.URI;
import org.junit.jupiter.api.Test;

class UrlExternaTest {
  private static InetAddress ip(String texto) {
    try { return InetAddress.getByName(texto); } catch (Exception e) { throw new IllegalStateException(e); }
  }

  private static boolean segura(String url, String ipResolvido) {
    return UrlExterna.segura(URI.create(url), host -> new InetAddress[] {ip(ipResolvido)});
  }

  @Test void aceitaHttpsParaIpPublico() {
    assertTrue(segura("https://store.steampowered.com/app/10", "23.45.67.89"));
    assertTrue(segura("https://exemplo.com/x", "2606:4700:4700::1111"));
  }

  @Test void recusaEsquemaQueNaoSejaHttps() {
    assertFalse(segura("http://store.steampowered.com/app/10", "23.45.67.89"));
    assertFalse(segura("ftp://exemplo.com/x", "23.45.67.89"));
    assertFalse(segura("file:///etc/passwd", "23.45.67.89"));
  }

  @Test void recusaIpsInternos() {
    for (String interno : new String[] {"127.0.0.1", "10.0.0.5", "172.18.0.3", "192.168.1.1", "169.254.169.254",
        "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "224.0.0.1", "198.18.0.1"}) {
      assertFalse(segura("https://catalogo-db/x", interno), interno);
    }
  }

  @Test void recusaSeQualquerEnderecoResolvidoForInterno() {
    assertFalse(UrlExterna.segura(URI.create("https://exemplo.com/"),
        host -> new InetAddress[] {ip("23.45.67.89"), ip("10.0.0.1")}));
  }

  @Test void recusaHostSemResolucaoCredencialEIpLiteralInterno() {
    assertFalse(UrlExterna.segura(URI.create("https://nao-existe.invalid/"), host -> new InetAddress[0]));
    assertFalse(segura("https://usuario@exemplo.com/", "23.45.67.89"));
    assertFalse(UrlExterna.segura(URI.create("https://169.254.169.254/latest/meta-data/")));
    assertFalse(UrlExterna.segura(URI.create("https://127.0.0.1:8080/")));
  }
}
