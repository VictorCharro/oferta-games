import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { SeoService } from '../../services/seo';
import { EMAIL_CONTATO, RESPONSAVEL_LEGAL, REVISAO_TEXTOS_LEGAIS } from '../../configuracao/contato';
import { TraduzirPipe, Traducao } from '../../i18n/traducao';
import { ConsentimentoService } from '../../services/consentimento';

type TipoPagina = 'privacidade' | 'termos';

/**
 * Politica de Privacidade e Termos de Uso (issue #18).
 *
 * Os textos descrevem o que o sistema FAZ hoje — dados coletados, onde ficam, com quem sao
 * compartilhados. Mudou o tratamento (nova integracao, analytics, novo provedor), o texto precisa
 * mudar junto, e a data em REVISAO_TEXTOS_LEGAIS tambem.
 */
@Component({
  selector: 'app-legal',
  imports: [TraduzirPipe, CommonModule, RouterLink],
  templateUrl: './legal.html',
  styleUrl: './legal.scss',
})
export class Legal implements OnInit {
  private readonly i18n = inject(Traducao);
  tipo: TipoPagina = 'privacidade';
  readonly email = EMAIL_CONTATO;
  readonly responsavel = RESPONSAVEL_LEGAL;
  readonly consentimento = inject(ConsentimentoService);
  // Meio-dia UTC: a data nao pode virar o dia anterior no fuso de quem le.
  readonly revisao = new Date(REVISAO_TEXTOS_LEGAIS + 'T12:00:00Z')
    .toLocaleDateString(this.i18n.locale, { day: 'numeric', month: 'long', year: 'numeric' });

  constructor(private route: ActivatedRoute, private seo: SeoService) {}

  ngOnInit() {
    this.tipo = this.route.snapshot.data['tipo'] === 'termos' ? 'termos' : 'privacidade';
    this.seo.set(this.tipo === 'termos'
      ? { title: this.i18n.t('Termos de Uso'), description: this.i18n.t('Regras de uso do Oferta Games: preços, links para lojas, conta e conteúdo do perfil.'), path: '/termos' }
      : { title: this.i18n.t('Política de Privacidade'), description: this.i18n.t('Quais dados o Oferta Games coleta, para quê, com quem compartilha e como exercer seus direitos (LGPD).'), path: '/privacidade' });
  }
}
