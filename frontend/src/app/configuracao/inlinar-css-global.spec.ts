import { inlinarCssGlobal } from './inlinar-css-global';

describe('inlinarCssGlobal', () => {
  const html = '<head><link rel="icon" href="/f.ico"><link rel="stylesheet" href="styles-KO4B4TK4.css"></head><body></body>';

  it('troca o link da folha global pelo conteudo', () => {
    const r = inlinarCssGlobal(html, nome => (nome === 'styles-KO4B4TK4.css' ? 'body{color:red}' : null));
    expect(r).toContain('<style>body{color:red}</style>');
    expect(r).not.toContain('styles-KO4B4TK4.css');
    expect(r).toContain('<link rel="icon" href="/f.ico">');
  });

  it('mantem o link se o arquivo nao puder ser lido', () => {
    expect(inlinarCssGlobal(html, () => null)).toBe(html);
  });

  it('mantem o link se o CSS trouxer </style', () => {
    expect(inlinarCssGlobal(html, () => 'a{}</style><script>x</script>')).toBe(html);
  });

  it('nao mexe em HTML sem a folha global e preserva $ do CSS', () => {
    expect(inlinarCssGlobal('<p>oi</p>', () => 'x')).toBe('<p>oi</p>');
    expect(inlinarCssGlobal(html, () => 'a::after{content:"$&"}')).toContain('content:"$&"');
  });
});
