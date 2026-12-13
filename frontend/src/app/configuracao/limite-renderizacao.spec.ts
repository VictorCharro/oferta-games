import { LimiteRenderizacao, RenderizacaoRecusada, classificarVisitante, OPCOES_PADRAO } from './limite-renderizacao';

const CHROME = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36';
const GOOGLE = 'Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)';
const YANDEX = 'Mozilla/5.0 (compatible; YandexBot/3.0; +http://yandex.com/bots)';

/** Renderização que só termina quando o teste manda. */
function pendente() {
  let terminar!: () => void;
  const promessa = new Promise<string>((resolve) => (terminar = () => resolve('html')));
  return { tarefa: () => promessa, terminar };
}

const pronta = async () => 'html';

const recusada = async (promessa: Promise<unknown>) => {
  const erro = await promessa.then(
    () => null,
    (e: unknown) => e,
  );
  expect(erro).toBeInstanceOf(RenderizacaoRecusada);
  return erro as RenderizacaoRecusada;
};

describe('classificarVisitante', () => {
  it('separa pessoa, buscador e outros robôs', () => {
    expect(classificarVisitante(CHROME)).toBe('pessoa');
    expect(classificarVisitante(undefined)).toBe('pessoa');
    expect(classificarVisitante('curl/8.5.0')).toBe('pessoa');
    expect(classificarVisitante(GOOGLE)).toBe('buscador');
    expect(classificarVisitante('Mozilla/5.0 (compatible; bingbot/2.0)')).toBe('buscador');
    expect(classificarVisitante('facebookexternalhit/1.1')).toBe('buscador');
    for (const robo of [
      YANDEX,
      'Mozilla/5.0 (compatible; ClaudeBot/1.0; +claudebot@anthropic.com)',
      'meta-externalagent/1.1',
      'Mozilla/5.0 (compatible; Baiduspider-render/2.0)',
      'Mozilla/5.0 (compatible; Reflectionbot/1.0)',
      'OAI-SearchBot/1.0',
      'RealCyber-enricher/0.2',
    ]) {
      expect(classificarVisitante(robo)).toBe('robo');
    }
  });

  it('não confunde o celular Cubot com robô', () => {
    expect(classificarVisitante('Mozilla/5.0 (Linux; Android 10; CUBOT NOTE 7) Chrome/120.0 Mobile Safari/537.36')).toBe('pessoa');
  });
});

describe('LimiteRenderizacao', () => {
  let agora: number;
  let limite: LimiteRenderizacao;

  beforeEach(() => {
    vi.useFakeTimers();
    agora = 1_000_000;
    limite = new LimiteRenderizacao(
      {
        simultaneas: 3,
        simultaneasRobos: 2,
        fila: 2,
        esperaMs: 8_000,
        tetoOcupacaoMs: 30_000,
        robo: { porSegundo: 0.5, rajada: 3 },
        buscador: { porSegundo: 1, rajada: 3 },
        pessoaPorIp: { porSegundo: 1, rajada: 3 },
        maxIps: 2, teste: { porSegundo: 0.5, rajada: 2 },
      },
      () => agora,
    );
  });

  afterEach(() => vi.useRealTimers());

  it('pessoa renderiza na hora quando há vaga', async () => {
    await expect(limite.executar(CHROME, pronta)).resolves.toBe('html');
  });

  it('robô acima do ritmo recebe 429 e volta a passar depois de esperar', async () => {
    for (let i = 0; i < 3; i++) await limite.executar(YANDEX, pronta);

    const erro = await recusada(limite.executar(YANDEX, pronta));
    expect(erro.status).toBe(429);
    expect(erro.segundos).toBeGreaterThan(0);

    agora += 2_000;
    await expect(limite.executar(YANDEX, pronta)).resolves.toBe('html');
  });

  it('o ritmo gasto pelos robôs não tira a vez do buscador nem da pessoa', async () => {
    for (let i = 0; i < 3; i++) await limite.executar(YANDEX, pronta);

    await expect(limite.executar(GOOGLE, pronta)).resolves.toBe('html');
    await expect(limite.executar(CHROME, pronta)).resolves.toBe('html');
  });

  it('robôs nunca ocupam a vaga reservada para pessoas', async () => {
    const um = pendente();
    const dois = pendente();
    const a = limite.executar(YANDEX, um.tarefa);
    const b = limite.executar(GOOGLE, dois.tarefa);

    expect((await recusada(limite.executar(YANDEX, pronta))).status).toBe(429);
    await expect(limite.executar(CHROME, pronta)).resolves.toBe('html');

    um.terminar();
    dois.terminar();
    await Promise.all([a, b]);
  });

  it('com tudo ocupado a pessoa espera a vez em vez de ser recusada', async () => {
    const ocupadas = [pendente(), pendente(), pendente()];
    const andamento = ocupadas.map((o) => limite.executar(CHROME, o.tarefa));
    let atendida = false;
    const espera = limite.executar(CHROME, pronta).then(() => (atendida = true));

    await vi.advanceTimersByTimeAsync(1_000);
    expect(atendida).toBe(false);

    ocupadas[0].terminar();
    await espera;
    expect(atendida).toBe(true);

    ocupadas[1].terminar();
    ocupadas[2].terminar();
    await Promise.all(andamento);
  });

  it('fila cheia ou espera longa demais viram 503', async () => {
    const ocupadas = [pendente(), pendente(), pendente()];
    ocupadas.forEach((o) => void limite.executar(CHROME, o.tarefa));
    const primeira = recusada(limite.executar(CHROME, pronta));
    const segunda = recusada(limite.executar(CHROME, pronta));

    expect((await recusada(limite.executar(CHROME, pronta))).status).toBe(503);

    await vi.advanceTimersByTimeAsync(8_000);
    expect((await primeira).status).toBe(503);
    expect((await segunda).status).toBe(503);
  });

  it('renderização que falha devolve a vaga', async () => {
    for (let i = 0; i < 5; i++) {
      await expect(limite.executar(CHROME, () => Promise.reject(new Error('falhou')))).rejects.toThrow('falhou');
    }
    await expect(limite.executar(CHROME, pronta)).resolves.toBe('html');
  });

  it('renderização travada libera a vaga no teto, uma vez só', async () => {
    const travadas = [pendente(), pendente(), pendente()];
    const andamento = travadas.map((t) => limite.executar(CHROME, t.tarefa));

    await vi.advanceTimersByTimeAsync(30_000);
    travadas.forEach((t) => t.terminar());
    await Promise.all(andamento);

    // Se a vaga fosse devolvida duas vezes, caberiam mais de 3 ao mesmo tempo.
    const novas = [pendente(), pendente(), pendente()];
    novas.forEach((n) => void limite.executar(CHROME, n.tarefa));
    const quarta = recusada(limite.executar(CHROME, pronta));
    await vi.advanceTimersByTimeAsync(8_000);
    expect((await quarta).status).toBe(503);
  });

  describe('limite por IP', () => {
    it('um IP acima do ritmo recebe 429 com Retry-After e volta depois de esperar; outro IP não é afetado', async () => {
      for (let i = 0; i < 3; i++) await limite.executar(CHROME, pronta, '203.0.113.7');

      const erro = await recusada(limite.executar(CHROME, pronta, '203.0.113.7'));
      expect(erro.status).toBe(429);
      expect(erro.segundos).toBeGreaterThanOrEqual(5);

      await expect(limite.executar(CHROME, pronta, '203.0.113.8')).resolves.toBe('html');

      agora += 1_000;
      await expect(limite.executar(CHROME, pronta, '203.0.113.7')).resolves.toBe('html');
    });

    it('o 429 do IP não ocupa vaga', async () => {
      for (let i = 0; i < 3; i++) await limite.executar(CHROME, pronta, '203.0.113.7');
      await recusada(limite.executar(CHROME, pronta, '203.0.113.7'));
      const tres = [pendente(), pendente(), pendente()];
      tres.forEach((t, i) => void limite.executar(CHROME, t.tarefa, `198.51.100.${i}`));
      tres.forEach((t) => t.terminar());
    });

    it('sem IP conhecido não limita por endereço, e buscador e robô seguem só o ritmo próprio', async () => {
      for (let i = 0; i < 6; i++) await limite.executar(CHROME, pronta);
      for (let i = 0; i < 3; i++) await limite.executar(GOOGLE, pronta, '203.0.113.7');
      await expect(limite.executar(GOOGLE, pronta, '203.0.113.7')).rejects.toBeInstanceOf(RenderizacaoRecusada);
      await expect(limite.executar(CHROME, pronta, '203.0.113.7')).resolves.toBe('html');
    });

    it('lembra no máximo maxIps endereços: o mais parado é esquecido e ganha ficha cheia de novo', async () => {
      for (let i = 0; i < 3; i++) await limite.executar(CHROME, pronta, '203.0.113.1');
      await limite.executar(CHROME, pronta, '203.0.113.2');
      await limite.executar(CHROME, pronta, '203.0.113.3'); // empurra o .1 pra fora
      await expect(limite.executar(CHROME, pronta, '203.0.113.1')).resolves.toBe('html');
    });
  });
});

describe('robo em teste (Claude-SearchBot)', () => {
  const CLAUDE = 'Mozilla/5.0 compatible; Claude-SearchBot/1.0';

  it('tem ritmo proprio em toda pagina pedida, sem gastar o dos outros robos', async () => {
    let agora = 0;
    const limite = new LimiteRenderizacao(OPCOES_PADRAO, () => agora);
    expect(classificarVisitante(CLAUDE)).toBe('teste');
    for (let i = 0; i < 3; i++) limite.admitir(CLAUDE);
    expect(() => limite.admitir(CLAUDE)).toThrow(RenderizacaoRecusada);
    agora += 5_000;
    limite.admitir(CLAUDE);
    expect(() => limite.admitir(CLAUDE)).toThrow(RenderizacaoRecusada);
    await expect(limite.executar('OAI-SearchBot/1.0', async () => 'ok')).resolves.toBe('ok');
  });

  it('nao passa de 1 pagina por segundo nem pedindo sem parar', () => {
    let agora = 0;
    const limite = new LimiteRenderizacao(OPCOES_PADRAO, () => agora);
    let aceitas = 0;
    for (; agora < 600_000; agora += 100) {
      try {
        limite.admitir(CLAUDE);
        aceitas++;
      } catch { /* recusada */ }
    }
    expect(aceitas).toBeLessThanOrEqual(3 + 600 * 0.2);
  });

  it('so renderiza com o servidor parado', async () => {
    const limite = new LimiteRenderizacao(OPCOES_PADRAO);
    let soltar = () => {};
    const pessoa = limite.executar('Mozilla/5.0', () => new Promise<void>((r) => (soltar = r)));
    await expect(limite.executar(CLAUDE, async () => 'x')).rejects.toMatchObject({ status: 429 });
    soltar();
    await pessoa;
    await expect(limite.executar(CLAUDE, async () => 'x')).resolves.toBe('x');
  });
});
