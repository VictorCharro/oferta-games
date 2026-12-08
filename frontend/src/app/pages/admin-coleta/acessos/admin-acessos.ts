import { ChangeDetectorRef, Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { AdministracaoService, ItemTopAcessos, PeriodoAcessos, ResumoAcessos } from '../../../services/administracao';

interface BlocoTop {
  titulo: string;
  itens: Array<ItemTopAcessos & { rotulo: string; fracao: number }>;
}

const NOMES_EVENTOS: Record<string, string> = {
  'foi-para-loja': 'Foi para a loja',
  'monitorou-jogo': 'Monitorou um jogo',
};

const NOMES_APARELHOS: Record<string, string> = {
  desktop: 'Computador', laptop: 'Notebook', mobile: 'Celular', tablet: 'Tablet',
};

/**
 * Aba "Acessos" do admin: resumo do Umami (visitantes, paginas, paises, origem, aparelhos e os
 * cliques que importam). O painel completo continua no proprio Umami, pelo botao do topo.
 */
@Component({
  selector: 'app-admin-acessos',
  imports: [CommonModule],
  templateUrl: './admin-acessos.html',
  styleUrl: './admin-acessos.scss',
})
export class AdminAcessos implements OnInit {
  readonly periodos: Array<{ id: PeriodoAcessos; rotulo: string }> = [
    { id: 'hoje', rotulo: 'Hoje' },
    { id: '7d', rotulo: '7 dias' },
    { id: '30d', rotulo: '30 dias' },
  ];
  periodo: PeriodoAcessos = '7d';
  /** Só Brasil: tira o ruído dos robôs estrangeiros que dominam os números gerais. */
  apenasBrasil = false;
  resumo: ResumoAcessos | null = null;
  carregando = true;
  naoConfigurado = false;
  erro = '';
  blocos: BlocoTop[] = [];

  private readonly nomesPaises = typeof Intl !== 'undefined' && 'DisplayNames' in Intl
    ? new Intl.DisplayNames(['pt-BR'], { type: 'region' }) : null;
  private seq = 0;

  constructor(private administracao: AdministracaoService, private cdr: ChangeDetectorRef) {}

  ngOnInit() {
    this.carregar();
  }

  escolher(periodo: PeriodoAcessos) {
    if (periodo === this.periodo && this.resumo) return;
    this.periodo = periodo;
    this.carregar();
  }

  alternarBrasil() {
    this.apenasBrasil = !this.apenasBrasil;
    this.carregar();
  }

  async carregar() {
    const seq = ++this.seq;
    this.carregando = true;
    this.erro = '';
    this.cdr.detectChanges();
    try {
      const resumo = await this.administracao.consultarAcessos(this.periodo, this.apenasBrasil);
      if (seq !== this.seq) return;
      this.naoConfigurado = resumo === null;
      this.resumo = resumo;
      this.blocos = resumo ? this.montarBlocos(resumo) : [];
    } catch {
      if (seq !== this.seq) return;
      this.erro = 'As estatísticas não responderam agora. O resto do painel segue normal.';
    } finally {
      if (seq === this.seq) {
        this.carregando = false;
        this.cdr.detectChanges();
      }
    }
  }

  /** Variacao contra o periodo anterior de mesmo tamanho; null quando nao ha base pra comparar. */
  variacao(atual: number, anterior: number | undefined): number | null {
    if (!anterior) return null;
    return Math.round(((atual - anterior) / anterior) * 100);
  }

  tempoMedio(r: ResumoAcessos): string {
    if (!r.atual.visitas) return '—';
    const segundos = Math.round(r.atual.tempoTotalSegundos / r.atual.visitas);
    return segundos < 60 ? `${segundos}s` : `${Math.floor(segundos / 60)}min ${segundos % 60}s`;
  }

  rejeicao(r: ResumoAcessos): string {
    return r.atual.visitas ? `${Math.round((r.atual.rejeicoes / r.atual.visitas) * 100)}%` : '—';
  }

  private montarBlocos(r: ResumoAcessos): BlocoTop[] {
    const bloco = (titulo: string, itens: ItemTopAcessos[], rotulo: (nome: string) => string): BlocoTop => {
      const maior = Math.max(1, ...itens.map(i => i.total));
      return { titulo, itens: itens.map(i => ({ ...i, rotulo: rotulo(i.nome), fracao: i.total / maior })) };
    };
    return [
      bloco('Páginas mais vistas', r.paginas, n => n),
      bloco('Países', r.paises, n => this.pais(n)),
      bloco('De onde vieram', r.origens, n => n === '(direto)' ? 'Direto / sem origem' : n),
      bloco('Aparelhos', r.aparelhos, n => NOMES_APARELHOS[n] ?? n),
      bloco('Navegadores', r.navegadores, n => n.charAt(0).toUpperCase() + n.slice(1)),
      bloco('Sistemas', r.sistemas, n => n),
      bloco('Cliques', r.eventos, n => NOMES_EVENTOS[n] ?? n),
    ];
  }

  private pais(codigo: string): string {
    if (!/^[A-Z]{2}$/.test(codigo)) return codigo;
    const bandeira = String.fromCodePoint(...[...codigo].map(c => 0x1f1e6 + c.charCodeAt(0) - 65));
    return `${bandeira} ${this.nomesPaises?.of(codigo) ?? codigo}`;
  }
}
