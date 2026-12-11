import { describe, expect, it } from 'vitest';
import { semTraducao } from '../../i18n/traducao';
import { linkTelegram, linkWhatsApp, textoDeCompartilhamento, urlDeCompartilhamento } from './compartilhar';

describe('compartilhar', () => {
  it('poe utm_source e utm_medium sem tocar no endereco canonical', () => {
    const limpo = 'https://ofertagames.com/jogo/hades';
    expect(urlDeCompartilhamento(limpo, 'whatsapp'))
      .toBe(`${limpo}?utm_source=whatsapp&utm_medium=compartilhar`);
    expect(urlDeCompartilhamento(`${limpo}?x=1`, 'copiar'))
      .toBe(`${limpo}?x=1&utm_source=copiar&utm_medium=compartilhar`);
  });

  it('texto leva o nome do jogo e o preco so quando existe', () => {
    expect(textoDeCompartilhamento('Hades', 'R$ 18,49', semTraducao))
      .toBe('Confira Hades por R$ 18,49 no Oferta Games.');
    expect(textoDeCompartilhamento('Hades', null, semTraducao))
      .toBe('Confira Hades no Oferta Games.');
  });

  it('monta os links de WhatsApp e Telegram com o texto e a URL codificados', () => {
    const url = 'https://ofertagames.com/jogo/hades?utm_source=whatsapp&utm_medium=compartilhar';
    const texto = 'Confira Hades no Oferta Games.';
    expect(linkWhatsApp(texto, url))
      .toBe(`https://wa.me/?text=${encodeURIComponent(`${texto} ${url}`)}`);
    expect(linkTelegram(texto, url))
      .toBe(`https://t.me/share/url?url=${encodeURIComponent(url)}&text=${encodeURIComponent(texto)}`);
  });
});
