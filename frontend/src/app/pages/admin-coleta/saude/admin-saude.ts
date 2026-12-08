import { ChangeDetectorRef, Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { AdministracaoService, AmostraSaude, MinutoTrafego, RespostaSaude } from '../../../services/administracao';

/**
 * Aba "Saúde" do admin: carga e memória da VM (últimas 24h), tráfego e robôs da última hora
 * (429, 5xx, quem mais pede, rotas lentas) e as consultas que mais pesam no banco. Atualiza sozinha
 * a cada 30s enquanto a aba está aberta. Os números de tráfego e o histórico vivem em memória do
 * servidor: zeram a cada deploy.
 */
@Component({
  selector: 'app-admin-saude',
  imports: [CommonModule],
  templateUrl: './admin-saude.html',
  styleUrls: ['../admin-comum.scss'],
})
export class AdminSaude implements OnInit, OnDestroy {
  dados: RespostaSaude | null = null;
  carregando = true;
  erro = '';
  private timer?: ReturnType<typeof setInterval>;
  private destruido = false;

  constructor(private administracao: AdministracaoService, private cdr: ChangeDetectorRef) {}

  ngOnInit() {
    this.carregar();
    this.timer = setInterval(() => this.carregar(true), 30_000);
  }

  ngOnDestroy() {
    this.destruido = true;
    clearInterval(this.timer);
  }

  async carregar(silencioso = false) {
    if (!silencioso) { this.carregando = true; this.cdr.detectChanges(); }
    try {
      this.dados = await this.administracao.consultarSaude();
      this.erro = '';
    } catch {
      this.erro = 'Não consegui ler a saúde do servidor agora.';
    } finally {
      this.carregando = false;
      if (!this.destruido) this.cdr.detectChanges();
    }
  }

  /** Carga por CPU: 1,0 = CPU cheia. Acima de 2 a fila já está atrasando as respostas. */
  nivelCarga(a: AmostraSaude): 'bom' | 'neutro' | 'ruim' {
    return a.cargaPorCpu >= 2 ? 'ruim' : a.cargaPorCpu >= 1 ? 'neutro' : 'bom';
  }

  pct(usado: number, total: number): string {
    return total ? `${Math.round((usado / total) * 100)}%` : '—';
  }

  alturaCarga(a: AmostraSaude): number {
    const maior = Math.max(1, ...(this.dados?.historico ?? []).map(h => h.cargaPorCpu));
    return Math.max(3, Math.round((a.cargaPorCpu / maior) * 100));
  }

  alturaMinuto(m: MinutoTrafego): number {
    const maior = Math.max(1, ...(this.dados?.trafego.porMinuto ?? []).map(x => x.requisicoes));
    return Math.max(m.requisicoes ? 3 : 2, Math.round((m.requisicoes / maior) * 100));
  }

  uptime(inicio: string): string {
    const min = Math.floor((Date.now() - new Date(inicio).getTime()) / 60_000);
    if (min < 60) return `${min} min`;
    const h = Math.floor(min / 60);
    return h < 48 ? `${h} h` : `${Math.floor(h / 24)} dias`;
  }

  minutoParaData(m: MinutoTrafego): Date {
    return new Date(m.epochMinuto * 60_000);
  }
}
