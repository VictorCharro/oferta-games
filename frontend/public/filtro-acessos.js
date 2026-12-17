/*
 * Filtro do Umami (13/12/2026, regra geral em 15/12/2026): robo nao entra na aba "Acessos". Roda antes do
 * script do Umami (os dois com "defer", na ordem do index.html), que chama window.filtrarAcesso antes de
 * cada envio (data-before-send); devolver false cancela. Se este arquivo nao carregar, o Umami conta como
 * antes. Mudou aqui? Aumentar o "?v=" no index.html (o Cloudflare e o navegador guardam o .js por horas).
 *
 * - Automacao declarada (navigator.webdriver ou user-agent de robo/headless): nunca conta.
 * - Espera a pessoa: visita sem origem (sem referrer e sem utm_source) com navegador que nao esta em
 *   portugues, e os perfis que ja vimos ser de robo disfarcado. Conta ao clicar, tocar ou usar o teclado;
 *   so mexer o mouse ou rolar vale depois de 15 s na pagina (o robo faz isso nos primeiros segundos).
 * - Todo o resto (vindo do ChatGPT, Google, redes, ou em portugues) conta na hora.
 * - Consentimento (17/12/2026, LGPD): nada vai pro Umami antes de a pessoa aceitar as
 *   estatisticas no aviso de cookies ("Aceitar todos", ou ligar em "Personalizar"). A escolha fica em localStorage (ver
 *   src/app/services/consentimento.ts: mesma chave, versao e evento). Aceitou agora? A visita retida
 *   da pagina atual e enviada. Recusou? Nada e enviado.
 */
(function () {
  var CHAVE_CONSENTIMENTO = 'oferta-games-consentimento';
  var VERSAO_CONSENTIMENTO = 1;
  var consentiu = function () {
    try {
      var salvo = JSON.parse(window.localStorage.getItem(CHAVE_CONSENTIMENTO) || 'null');
      return !!salvo && salvo.versao === VERSAO_CONSENTIMENTO && salvo.escolha === 'todos';
    } catch (e) {
      return false;
    }
  };
  var semConsentimentoRetido = false;

  var agente = (navigator.userAgent || '').replace(/cubot/gi, '');
  var robo =
    navigator.webdriver === true ||
    /bot\b|crawler|spider|headless|lighthouse|externalagent|externalhit|webindexer|slurp|phantomjs/i.test(agente);

  var idioma = navigator.language;
  var tela = screen.width + 'x' + screen.height;
  // Vale a chegada: o script roda antes de o site navegar.
  var semOrigem = !document.referrer && !/[?&]utm_source=[^&]/.test(location.search);
  var suspeito =
    (semOrigem && !/^pt\b/i.test(idioma || '')) ||
    (idioma === 'en-US' && tela === '1920x1080' && /X11; Linux x86_64/.test(agente)) ||
    (idioma === 'en-US' && tela === '1280x1200' && /Windows/.test(agente)) ||
    (idioma === 'zh-CN' && tela === '1600x1600');

  var humano = !suspeito;
  var retido = false;

  if (suspeito && !robo) {
    var fortes = ['pointerdown', 'touchstart', 'keydown'];
    var fracos = ['pointermove', 'wheel'];
    var mexeu = false;
    var esperou = false;
    var liberar = function () {
      if (humano) return;
      humano = true;
      fortes.concat(fracos).forEach(function (nome) {
        window.removeEventListener(nome, ouvir, true);
      });
      // Manda a visita que ficou retida (pagina atual, com a mesma origem).
      if (retido && window.umami) window.umami.track();
    };
    var ouvir = function (evento) {
      // Evento criado por script (isTrusted false) nao vale.
      if (!evento.isTrusted) return;
      mexeu = true;
      if (esperou || fortes.indexOf(evento.type) >= 0) liberar();
    };
    fortes.concat(fracos).forEach(function (nome) {
      window.addEventListener(nome, ouvir, true);
    });
    setTimeout(function () {
      esperou = true;
      if (mexeu && document.visibilityState === 'visible') liberar();
    }, 15000);
  }

  window.addEventListener('oferta-games:consentimento', function (evento) {
    if (!evento.detail || evento.detail !== 'todos' || !semConsentimentoRetido) return;
    semConsentimentoRetido = false;
    if (window.umami) window.umami.track();
  });

  window.filtrarAcesso = function (tipo, dados) {
    if (robo) return false;
    if (!consentiu()) {
      semConsentimentoRetido = true;
      return false;
    }
    if (!humano) {
      retido = true;
      return false;
    }
    return dados;
  };
})();
