declare global {
  interface Window {
    umami?: { track: (nome: string, dados?: Record<string, string | number>) => void };
  }
}

/*
 * Cliques que importam pras estatisticas (Umami, aba "Acessos" do admin). As visitas em si o
 * script do index.html ja conta sozinho. Funcoes soltas (sem DI) pra servico criado em teste
 * tambem poder chamar. Sem script (SSR, bloqueador, localhost) vira no-op.
 */

export function registrarLojaClicada(loja: string | null | undefined) {
  registrar('foi-para-loja', loja ? { loja } : undefined);
}

export function registrarJogoMonitorado() {
  registrar('monitorou-jogo');
}

function registrar(nome: string, dados?: Record<string, string | number>) {
  try {
    if (typeof window !== 'undefined') window.umami?.track(nome, dados);
  } catch {
    // Estatistica nunca pode quebrar o clique de quem esta usando o site.
  }
}
