package com.ofertagames.backend.usuarios;

import com.ofertagames.backend.autenticacao.Administradores;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Aba Usuarios do admin: so leitura. E-mail aparece aqui e nunca vai pra log. */
@RestController
public class ControladorUsuariosAdmin {
  private static final int TAMANHO_PAGINA = 50;

  private final Administradores administradores;
  private final RepositorioUsuariosAdmin repositorio;

  ControladorUsuariosAdmin(Administradores administradores, RepositorioUsuariosAdmin repositorio) {
    this.administradores = administradores;
    this.repositorio = repositorio;
  }

  public record RespostaUsuarios(
      RepositorioUsuariosAdmin.Contadores contadores,
      List<RepositorioUsuariosAdmin.CadastroDia> cadastrosPorDia,
      List<RepositorioUsuariosAdmin.Usuario> usuarios,
      int pagina,
      boolean temMais) {}

  @GetMapping("/api/admin/usuarios")
  RespostaUsuarios listar(
      @RequestHeader(value = "Authorization", required = false) String autorizacao,
      @RequestParam(defaultValue = "") String busca,
      @RequestParam(defaultValue = "0") int pagina) {
    administradores.exigir(autorizacao);
    String termo = busca.strip();
    if (termo.length() > 80) termo = termo.substring(0, 80);
    int p = Math.max(0, Math.min(pagina, 10_000));
    var itens = repositorio.listar(termo, TAMANHO_PAGINA + 1, p * TAMANHO_PAGINA);
    boolean temMais = itens.size() > TAMANHO_PAGINA;
    return new RespostaUsuarios(repositorio.contadores(), p == 0 ? repositorio.cadastrosPorDia(30) : List.of(),
        temMais ? itens.subList(0, TAMANHO_PAGINA) : itens, p, temMais);
  }
}
