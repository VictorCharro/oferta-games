import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';

const CODIGO = readFileSync(join(process.cwd(), 'public/filtro-acessos.js'), 'utf-8');
const CHROME = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/150 Safari/537.36';
const LINUX = 'Mozilla/5.0 (X11; Linux x86_64) Chrome/150 Safari/537.36';

function carregar(
  nav: { userAgent?: string; language?: string; webdriver?: boolean },
  tela = '1920x1080',
  chegada: { caminho?: string; busca?: string; referrer?: string } = {},
) {
  const [width, height] = tela.split('x').map(Number);
  const ouvintes: Record<string, (e: { isTrusted: boolean }) => void> = {};
  const track = vi.fn();
  const janela = {
    umami: { track },
    addEventListener: (nome: string, f: (e: { isTrusted: boolean }) => void) => (ouvintes[nome] = f),
    removeEventListener: (nome: string) => delete ouvintes[nome],
  } as Record<string, unknown>;
  new Function('window', 'navigator', 'screen', 'location', 'document', CODIGO)(
    janela,
    { userAgent: CHROME, language: 'pt-BR', webdriver: false, ...nav },
    { width, height },
    { pathname: chegada.caminho ?? '/', search: chegada.busca ?? '' },
    { referrer: chegada.referrer ?? '' },
  );
  const filtrar = janela['filtrarAcesso'] as (tipo: string, dados: object) => object | false;
  return { envia: () => filtrar('event', { url: '/' }) !== false, ouvintes, track };
}

describe('filtro de acessos do Umami', () => {
  it('conta na hora a visita comum, mesmo sem nenhuma acao', () => {
    expect(carregar({}).envia()).toBe(true);
    expect(carregar({ userAgent: LINUX, language: 'pt-BR' }).envia()).toBe(true);
    expect(carregar({ language: 'en-US' }).envia()).toBe(true);
    expect(carregar({ userAgent: 'Mozilla/5.0 (Linux; Android 10; CUBOT P40)' }).envia()).toBe(true);
  });

  it('nunca conta automacao nem robo declarado', () => {
    expect(carregar({ webdriver: true }).envia()).toBe(false);
    expect(carregar({ userAgent: 'Mozilla/5.0 compatible; Claude-SearchBot/1.0' }).envia()).toBe(false);
    expect(carregar({ userAgent: 'Mozilla/5.0 HeadlessChrome/150' }).envia()).toBe(false);
  });

  it('Windows en-US 1920x1080 direto em /en, sem origem, so conta depois de acao', () => {
    for (const caminho of ['/en', '/en/jogo/hades']) {
      const { envia, ouvintes, track } = carregar({ language: 'en-US' }, '1920x1080', { caminho });
      expect(envia()).toBe(false);
      ouvintes['wheel']({ isTrusted: true });
      expect(track).toHaveBeenCalledTimes(1);
      expect(envia()).toBe(true);
    }
  });

  it('o mesmo aparelho conta na hora com origem, fora do /en ou em outra tela', () => {
    const en = { language: 'en-US' };
    const caminho = '/en/jogo/hades';
    expect(carregar(en, '1920x1080', { caminho, referrer: 'https://chatgpt.com/' }).envia()).toBe(true);
    expect(carregar(en, '1920x1080', { caminho, busca: '?utm_source=chatgpt.com' }).envia()).toBe(true);
    expect(carregar(en, '1920x1080', { caminho: '/jogo/hades' }).envia()).toBe(true);
    expect(carregar(en, '1920x1080', { caminho: '/entrar' }).envia()).toBe(true);
    expect(carregar(en, '1366x768', { caminho }).envia()).toBe(true);
    expect(carregar({ language: 'pt-BR' }, '1920x1080', { caminho }).envia()).toBe(true);
  });

  it('perfil suspeito so conta depois de acao de verdade, e manda a visita retida', () => {
    for (const [userAgent, language, tela] of [
      [LINUX, 'en-US', '1920x1080'],
      [CHROME, 'en-US', '1280x1200'],
      [CHROME, 'zh-CN', '1600x1600'],
    ]) {
      const { envia, ouvintes, track } = carregar({ userAgent, language }, tela);
      expect(envia()).toBe(false);
      ouvintes['pointermove']({ isTrusted: false });
      expect(envia()).toBe(false);
      ouvintes['pointerdown']({ isTrusted: true });
      expect(track).toHaveBeenCalledTimes(1);
      expect(envia()).toBe(true);
    }
  });
});
