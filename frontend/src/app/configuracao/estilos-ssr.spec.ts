import { describe, expect, it } from 'vitest';
import { extrairEstilosDoHtml, lerEstiloSsr } from './estilos-ssr';

describe('extrairEstilosDoHtml', () => {
  it('tira o CSS de componente do HTML e aponta pra um arquivo na raiz do site', () => {
    const html = '<head><title>Hades</title><style ng-app-id="ng">.a{color:red}</style>'
      + '<link rel="canonical" href="https://ofertagames.com/jogo/hades"></head><body></body>';
    const novo = extrairEstilosDoHtml(html);
    expect(novo).not.toContain('<style');
    expect(novo).toContain('<title>Hades</title>');
    expect(novo).toContain('rel="canonical"');
    const href = novo.match(/href="(\/estilos-ssr\/[^"]+)"/)?.[1] ?? '';
    expect(href.startsWith('/estilos-ssr/')).toBe(true);
    expect(href.endsWith('.css')).toBe(true);
    const hash = href.slice('/estilos-ssr/'.length, -'.css'.length);
    expect(lerEstiloSsr(hash)).toBe('.a{color:red}');
    expect(novo.indexOf('<title>')).toBeLessThan(novo.indexOf('rel="canonical"'));
    expect(novo.indexOf('rel="canonical"')).toBeLessThan(novo.indexOf('data-estilos-ssr'));
  });

  it('junta os blocos na ordem e reaproveita o hash quando o CSS e o mesmo', () => {
    const html = '<head><style ng-app-id="ng">.a{}</style><style ng-app-id="ng">.b{}</style></head>';
    const um = extrairEstilosDoHtml(html);
    const dois = extrairEstilosDoHtml(html);
    expect(um).toBe(dois);
    const hash = um.match(/estilos-ssr\/([A-Za-z0-9_-]+)\.css/)?.[1] ?? '';
    expect(lerEstiloSsr(hash)).toBe('.a{}.b{}');
  });

  it('deixa quieto HTML sem estilo de componente, inclusive <style> de outra origem', () => {
    const html = '<head><style>.critico{}</style><title>X</title></head>';
    expect(extrairEstilosDoHtml(html)).toBe(html);
  });
});
