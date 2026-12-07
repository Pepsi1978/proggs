'use strict';
/* Android: die Brücke „AndroidHost“ (Kotlin) bekommt dieselbe Schnittstelle wie window.chrome.webview in WebView2.
   In der Windows-App und im Browser tut diese Datei nichts. */
(function () {
  if (!window.AndroidHost || (window.chrome && window.chrome.webview)) return;
  const hoerer = [];
  window.DMZ_ANDROID = true;
  window.chrome = window.chrome || {};
  window.chrome.webview = {
    postMessage: m => window.AndroidHost.post(String(m)),
    addEventListener: (typ, f) => { if (typ === 'message') hoerer.push(f); },
    removeEventListener: (typ, f) => { const i = hoerer.indexOf(f); if (i >= 0) hoerer.splice(i, 1); }
  };
  window.__dmzHost = data => hoerer.slice().forEach(f => { try { f({ data }); } catch (e) { console.error(e); } });
  document.documentElement.classList.add('android');
})();
