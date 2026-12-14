/*
 * Filtro do Umami (13/12/2026): robo nao entra na aba "Acessos". Roda antes do script do Umami (os dois
 * com "defer", na ordem do index.html), que chama window.filtrarAcesso antes de cada envio
 * (data-before-send); devolver false cancela. Se este arquivo nao carregar, o Umami conta como antes.
 *
 * - Automacao declarada (navigator.webdriver ou user-agent de robo/headless): nunca conta.
 * - Perfil que ja vimos ser de robo disfarcado: so conta depois de uma acao da pessoa (mouse, toque,
 *   roda ou tecla). Gente de verdade com o mesmo aparelho continua contando ao mexer na pagina.
 * - (14/12/2026) Windows 1920x1080 en-US que chega direto numa pagina /en, sem origem (sem referrer e sem
 *   utm_source), tambem espera a acao. Vindo do ChatGPT, Google etc., conta na hora.
 * - Todo o resto conta na hora, como antes.
 */
(function () {
  var agente = (navigator.userAgent || '').replace(/cubot/gi, '');
  var robo =
    navigator.webdriver === true ||
    /bot\b|crawler|spider|headless|lighthouse|externalagent|externalhit|webindexer|slurp|phantomjs/i.test(agente);

  var idioma = navigator.language;
  var tela = screen.width + 'x' + screen.height;
  // Vale a pagina de chegada: o script roda antes de o site navegar.
  var diretoNoIngles =
    /^\/en(\/|$)/.test(location.pathname) && !document.referrer && !/[?&]utm_source=[^&]/.test(location.search);
  var suspeito =
    (idioma === 'en-US' && tela === '1920x1080' && /Windows/.test(agente) && diretoNoIngles) ||
    (idioma === 'en-US' && tela === '1920x1080' && /X11; Linux x86_64/.test(agente)) ||
    (idioma === 'en-US' && tela === '1280x1200' && /Windows/.test(agente)) ||
    (idioma === 'zh-CN' && tela === '1600x1600');

  var humano = !suspeito;
  var retido = false;

  if (suspeito && !robo) {
    var sinais = ['pointermove', 'pointerdown', 'touchstart', 'wheel', 'keydown'];
    var liberar = function (evento) {
      // Evento criado por script (isTrusted false) nao vale.
      if (humano || !evento.isTrusted) return;
      humano = true;
      sinais.forEach(function (nome) {
        window.removeEventListener(nome, liberar, true);
      });
      // Manda a visita que ficou retida (pagina atual, com a mesma origem e utm_source).
      if (retido && window.umami) window.umami.track();
    };
    sinais.forEach(function (nome) {
      window.addEventListener(nome, liberar, true);
    });
  }

  window.filtrarAcesso = function (tipo, dados) {
    if (robo) return false;
    if (!humano) {
      retido = true;
      return false;
    }
    return dados;
  };
})();
