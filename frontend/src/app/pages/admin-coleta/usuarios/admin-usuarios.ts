import { ChangeDetectorRef, Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AdministracaoService, RespostaUsuarios, UsuarioAdmin } from '../../../services/administracao';

/**
 * Aba "Usuários" do admin: quantas contas existem, cadastros por dia e a lista com o perfil de cada
 * uma. Só leitura. O e-mail aparece só aqui (nunca em log) e a busca vale por e-mail, handle e nome.
 */
@Component({
  selector: 'app-admin-usuarios',
  imports: [CommonModule, FormsModule],
  templateUrl: './admin-usuarios.html',
  styleUrls: ['../admin-comum.scss'],
})
export class AdminUsuarios implements OnInit {
  dados: RespostaUsuarios | null = null;
  usuarios: UsuarioAdmin[] = [];
  carregando = true;
  erro = '';
  busca = '';
  pagina = 0;
  private timer?: ReturnType<typeof setTimeout>;
  private seq = 0;

  constructor(private administracao: AdministracaoService, private cdr: ChangeDetectorRef) {}

  ngOnInit() {
    this.carregar();
  }

  buscaMudou() {
    clearTimeout(this.timer);
    this.timer = setTimeout(() => { this.pagina = 0; this.carregar(); }, 350);
  }

  mudarPagina(delta: number) {
    this.pagina = Math.max(0, this.pagina + delta);
    this.carregar();
  }

  async carregar() {
    const seq = ++this.seq;
    this.carregando = true;
    this.erro = '';
    this.cdr.detectChanges();
    try {
      const r = await this.administracao.consultarUsuarios(this.busca.trim(), this.pagina);
      if (seq !== this.seq) return;
      // Só a primeira página traz o gráfico; ao paginar, mantém o que já estava na tela.
      this.dados = this.dados && r.pagina > 0 ? { ...r, cadastrosPorDia: this.dados.cadastrosPorDia } : r;
      this.usuarios = r.usuarios;
    } catch {
      if (seq !== this.seq) return;
      this.erro = 'Não consegui carregar os usuários agora.';
    } finally {
      if (seq === this.seq) {
        this.carregando = false;
        this.cdr.detectChanges();
      }
    }
  }

  alturaBarra(total: number): number {
    const maior = Math.max(1, ...(this.dados?.cadastrosPorDia ?? []).map(d => d.total));
    return Math.max(3, Math.round((total / maior) * 100));
  }

  perfil(u: UsuarioAdmin): string {
    if (u.publico === null) return 'sem perfil';
    return u.publico ? 'público' : 'privado';
  }
}
