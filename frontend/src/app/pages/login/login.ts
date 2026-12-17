import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AuthService, ProvedorLogin } from '../../services/auth';
import { SeoService } from '../../services/seo';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';

/**
 * Caminho interno pra onde voltar depois de entrar. So aceita caminho relativo ao proprio site
 * ("/jogo/x"): "//outro.com" ou "https://..." viraria redirecionamento aberto pra phishing.
 */
export function destinoSeguro(valor: string | null | undefined): string {
  if (!valor || !valor.startsWith('/') || valor.startsWith('//') || valor.startsWith('/\\')) return '/';
  if (valor.startsWith('/login')) return '/';
  return valor;
}

@Component({
  selector: 'app-login',
  imports: [TraduzirPipe, CommonModule, RouterLink],
  templateUrl: './login.html',
  styleUrl: './login.scss',
})
export class Login implements OnInit {
  private readonly i18n = inject(Traducao);
  /** Pra onde voltar depois de entrar (ex.: o jogo que a pessoa tentou favoritar). */
  destino = '/';
  /** Motivo de ter caido no login, vindo da acao que exigiu conta ("favoritar este jogo"). */
  motivo = '';
  /** Provedor cujo botao foi clicado: trava os dois enquanto o navegador vai pro Google/Discord. */
  entrandoCom: ProvedorLogin | null = null;

  constructor(
    private auth: AuthService,
    private router: Router,
    private route: ActivatedRoute,
    private seo: SeoService
  ) {}

  ngOnInit() {
    this.route.queryParamMap.subscribe(p => {
      this.destino = destinoSeguro(p.get('returnUrl'));
      this.motivo = (p.get('motivo') ?? '').slice(0, 80);
      if (this.auth.isLoggedIn) { this.router.navigateByUrl(this.destino); return; }
      this.seo.set({
        title: this.i18n.t('Entrar'),
        description: this.i18n.t('Entre ou crie sua conta no Oferta Games para monitorar preços e montar seu perfil gamer.'),
        noindex: true,
      });
    });
  }

  /**
   * Login so por Google ou Discord (17/12/2026): o site nao guarda senha, e a conta nasce no
   * primeiro acesso. Se o redirecionamento falhar, destrava os botoes pra pessoa tentar de novo.
   */
  async entrar(provedor: ProvedorLogin) {
    if (this.entrandoCom) return;
    this.entrandoCom = provedor;
    try {
      await this.auth.entrarCom(provedor, this.destino);
    } catch {
      this.entrandoCom = null;
    }
  }
}
