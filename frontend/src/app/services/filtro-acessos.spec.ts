import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it, vi } from 'vitest';

const CODIGO = readFileSync(join(process.cwd(), 'public/filtro-acessos.js'), 'utf-8');
const CHROME = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/150 Safari/537.36';
const LINUX = 'Mozilla/5.0 (X11; Linux x86_64) Chrome/150 Safari/537.36';

function carregar(nav: { userAgent?: string; language?: string; webdriver?: boolean }, tela = '1920x1080') {
  const [width, height] = tela.split('x').map(Number);
  const ouvintes: Record<string, (e: { isTrusted: boolean }) => void> = {};
  const track = vi.fn();
  const janela = {
    umami: { track },
    addEventListener: (nome: string, f: (e: { isTrusted: boolean }) => void) => (ouvintes[nome] = f),
    removeEventListener: (nome: string) => delete ouvintes[nome],
  } as Record<string, unknown>;
  new Function('window', 'navigator', 'screen', CODIGO)(
    janela,
    { userAgent: CHROME, language: 'pt-BR', webdriver: false, ...nav },
    { width, height },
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
