package com.ofertagames.backend.contato;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ofertagames.backend.autenticacao.Administradores;
import com.ofertagames.backend.autenticacao.ServicoAutenticacao;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** Anexo do Fale conosco exige conta (#79); mensagem sem anexo segue aberta a anonimos. */
class ControladorContatoAnexoTest {
  private static final String TEXTO = "Mensagem com mais de dez caracteres";
  private final ServicoAutenticacao auth = mock(ServicoAutenticacao.class);
  private final RepositorioContato repo = mock(RepositorioContato.class);
  private final ArmazenamentoAnexos armazenamento = mock(ArmazenamentoAnexos.class);
  private final ControladorContato controlador = new ControladorContato(auth, mock(Administradores.class), repo, armazenamento);
  private final MockMultipartFile arquivo = new MockMultipartFile("anexos", "a.png", "image/png", new byte[] {1, 2, 3});

  @Test void anonimoComAnexoLevaDoisZeroUmSemLerOArquivo() {
    when(auth.buscarUsuarioPeloCabecalho(null)).thenReturn(Optional.empty());
    var erro = assertThrows(ResponseStatusException.class,
        () -> controlador.enviar(null, "problema", TEXTO, "/x", null, List.of(arquivo)));
    assertEquals(HttpStatus.UNAUTHORIZED, erro.getStatusCode());
    assertEquals(ControladorContato.MENSAGEM_ANEXO_EXIGE_CONTA, erro.getReason());
    verify(armazenamento, never()).validar(any());
    verify(repo, never()).registrar(any(), any(), any(), any(), any(), anyList());
  }

  @Test void tokenInvalidoComAnexoTambemEhRecusado() {
    when(auth.buscarUsuarioPeloCabecalho("Bearer lixo")).thenReturn(Optional.empty());
    var erro = assertThrows(ResponseStatusException.class,
        () -> controlador.enviar("Bearer lixo", "problema", TEXTO, "/x", null, List.of(arquivo)));
    assertEquals(HttpStatus.UNAUTHORIZED, erro.getStatusCode());
  }

  @Test void anonimoSemAnexoContinuaEnviando() {
    when(auth.buscarUsuarioOpcional(null)).thenReturn(Optional.empty());
    when(armazenamento.validar(any())).thenReturn(List.of());
    var resposta = controlador.enviar(null, "problema", TEXTO, "/x", null, null);
    assertEquals(HttpStatus.ACCEPTED, resposta.getStatusCode());
    verify(repo).registrar(eq("problema"), eq(TEXTO), any(), eq(null), any(), anyList());
  }

  @Test void arquivoVazioNaoContaComoAnexo() {
    when(auth.buscarUsuarioOpcional(null)).thenReturn(Optional.empty());
    when(armazenamento.validar(any())).thenReturn(List.of());
    var vazio = new MockMultipartFile("anexos", new byte[0]);
    assertEquals(HttpStatus.ACCEPTED, controlador.enviar(null, "problema", TEXTO, "/x", null, List.of(vazio)).getStatusCode());
  }

  @Test void logadoComAnexoPassa() {
    when(auth.buscarUsuarioPeloCabecalho("Bearer ok")).thenReturn(Optional.of("u1"));
    when(repo.contarDoUsuarioNasUltimas24h("u1")).thenReturn(0L);
    when(armazenamento.validar(any())).thenReturn(List.of());
    assertEquals(HttpStatus.ACCEPTED,
        controlador.enviar("Bearer ok", "problema", TEXTO, "/x", null, List.of(arquivo)).getStatusCode());
  }
}
