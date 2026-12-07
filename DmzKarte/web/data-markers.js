'use strict';
/* Marker. w = Weltposition. conf: hoch = Koordinate der Fan-Karten, mittel = Ort/Feld belegt, Stelle geschätzt, niedrig = nur Feld bekannt. */
(function (D) {
  const S = D.SRC, gr = D.gr;
  const out = [];
  const M = (cat, id, name, w, o = {}) => out.push({ cat, id, name, w, conf: 'hoch', src: [S.mr, S.dm], ...o });
  const near = (w, dx, dy) => [w[0] + dx, w[1] + dy];

  /* ---------- Festungen (exakt) ---------- */
  const fort = {
    citadel: [686, 996], casino: [2270, 1397], mirae: [2370, 1917], admin: [444, 2025],
    reed: [622, 2623], ricemill: [1431, 3009], nurigo: [2942, 2169]
  };
  M('fortress', 'fort-citadel', 'The Citadel', fort.citadel, { poi: '14th Political Prison', threat: 'critical', value: 5, risk: 5,
    desc: 'Festung im Zentrum des Gefängnisses, schwerstes Gegneraufkommen im Nordwesten. Mehrere Flügel mit eigenen Schlüsselräumen, Boss: Warden.',
    how: 'Von Süden über die Zufahrtsstraße an die Mauer, Wachtürme zuerst ausschalten. Zu dritt kommen, Platten und Munition auffüllen.' });
  M('fortress', 'fort-casino', 'Heavenly Luck Casino', fort.casino, { poi: 'Cheongun Village', threat: 'high', value: 5, risk: 4,
    desc: 'Mehrstöckiges Casino mit Tiefgarage. Hier liegen Counting Room Vault, Vault Armory und Jin-Tae\'s Private Lounge.',
    how: 'Über die Tiefgarage rein, dort ist es ruhiger als am Haupteingang. Penthouse nur mit Lounge-Schlüssel.' });
  M('fortress', 'fort-mirae', 'Mirae General Hospital', fort.mirae, { poi: 'Mirae General Hospital', threat: 'low', value: 4, risk: 2,
    desc: 'Krankenhaus mit mehreren Etagen. Doctor (Lieutenant) und Chemielabor im 7. Stock.',
    how: 'Treppenhaus statt Aufzug, oben warten Gegner in den Fluren.' });
  M('fortress', 'fort-admin', 'Admin Complex No. 2', fort.admin, { poi: 'Chang-san Air Base', threat: 'critical', value: 5, risk: 5,
    desc: 'Verwaltungsbau der Luftwaffenbasis. Hier wird die Zugangskarte für die Basis-Waffenkammer aufgewertet (6-stelliger Code aus drei Notizen).',
    how: 'Notizen in der Basis einsammeln, dann im Admin Complex die Karte aufwerten. Drohnenschwarm über der Basis beachten.' });
  M('fortress', 'fort-reed', 'Re-Education Center', fort.reed, { poi: 'Deadtown', threat: 'medium', value: 3, risk: 3,
    desc: 'Umerziehungslager am Westrand von Deadtown mit Annex-Schlüsselraum.', how: 'Von Norden über die Gärten, das Tor ist bewacht.' });
  M('fortress', 'fort-ricemill', 'Rice Mill', fort.ricemill, { poi: 'Imjin Farmland', threat: 'medium', value: 4, risk: 3,
    desc: 'Reismühle mit Silos. Oben liegt Gorani\'s Scout Overlook, dazu Hoesik Supply Room, Foreman\'s Office und Mill Explosives Lab.',
    how: 'Über die Felder im Süden anschleichen, Scharfschützen auf den Silos zuerst.' });
  M('fortress', 'fort-nurigo', 'NuriGO Mall', fort.nurigo, { poi: 'NuriGO Mall', threat: 'medium', value: 4, risk: 4,
    desc: 'Einkaufszentrum mit Untergeschoss (Jang-ui\'s Converted Power Room, dunkel) und Shopping DRC Locker.',
    how: 'Lampe oder Nachtsicht mitnehmen, das unterste Geschoss ist stockdunkel.' });

  /* ---------- Militär: Compounds + Basis (exakt) ---------- */
  const cp = { foxtrot: [542, 1516], alpha: [1789, 2886], bravo: [2114, 3134], charlie: [1429, 1685], delta: [3147, 1792], echo: [2772, 2870] };
  const cpText = {
    foxtrot: 'Kleines Militärlager im Westen, Safe im Büro mit dem alten Funkgerät.',
    alpha: 'Lager am Daesong Ridge, offene Kisten, gut für einen schnellen Halt.',
    bravo: 'Lager im Süden, Safe im Büro des Wachturms.',
    charlie: 'Lager am Ostufer des Hajin-Flusses, Safe im Büro mit dem gesprungenen Bildschirm.',
    delta: 'Lager nördlich der Stadt, Safe in der Zeltecke. Startpunkt des Safe Run.',
    echo: 'Lager bei Gangbyeon Apartment B, gilt als Stronghold mit gutem Loot.'
  };
  for (const [k, w] of Object.entries(cp)) M('military', 'cp-' + k, 'Compound ' + k[0].toUpperCase() + k.slice(1), w, { desc: cpText[k], value: 3, risk: 2,
    how: 'Lager räumen (meist 4–8 Gegner), dann Safe halten bis er offen ist – kein Schlüssel nötig.' });
  M('military', 'mil-changsan', 'Chang-san Air Base', [413, 2017], { poi: 'Chang-san Air Base', threat: 'critical', value: 5, risk: 5,
    desc: 'Luftwaffenbasis mit Bunker (Supreme Leader\'s Bunker, Armory, DRC Locker), Field Depot und Weapons Mod Workshop.',
    how: 'Nur mit Team. Drohnenschwarm und Türme aktiv. Von Süden über die Tankstelle einsteigen.' });

  /* ---------- Krankenhaus + Kliniken (exakt) ---------- */
  M('hospital', 'hosp-mirae', 'Mirae General Hospital', near(fort.mirae, 0, -45), { desc: 'Großes Krankenhaus: Medizin, Platten, Labor-Schlüssel im 7. Stock.', value: 4, risk: 2 });
  [[1384, 1134], [1120, 1509], [492, 1925], [2063, 1579], [1564, 1789], [1712, 2595], [2328, 2770]]
    .forEach((w, i) => M('hospital', 'clinic-' + i, 'Klinik ' + gr(w), w, { desc: 'Kleine Klinik: Medikits, manchmal Selbstwiederbelebung.', value: 2, risk: 1 }));

  /* ---------- Polizei + Feuerwehr (exakt) ---------- */
  [[1373, 762], [1037, 1609], [2061, 1384], [2978, 2027], [2617, 2793]].forEach((w, i) => M('police', 'police-' + gr(w), 'Polizeiwache ' + gr(w), w, {
    desc: 'Polizeiwache. Die Waffenkammer öffnet der Schlüssel „Police Station Armory“ (eine Karte passt an allen Wachen).', value: 3, risk: 2 }));
  [[846, 489], [995, 1671], [833, 2255], [1973, 1573], [3077, 2228], [1310, 3242]].forEach(w => M('fire', 'fire-' + gr(w), 'Feuerwache ' + gr(w), w, {
    desc: 'Feuerwache. Die Lagerräume in drei Wachen öffnet „Fire Station Storage“.', value: 2, risk: 1 }));

  /* ---------- UAV-Türme, Lieutenant-Türme (exakt) ---------- */
  [[610, 998], [326, 1824], [712, 2481], [1380, 2503], [1420, 3161], [1986, 1427], [2505, 1422], [3015, 1408], [2450, 1951], [2992, 2008],
    [1974, 2383], [2404, 2916], [2927, 2986], [3354, 2666]].forEach(w => M('uav', 'uav-' + gr(w) + '-' + w[0], 'UAV-Turm ' + gr(w), w, {
    desc: 'UAV-Turm: hochfahren, Laptop aktivieren – Nebenauftrag, ca. 2.000 $ und Gegneranzeige auf der Minikarte.', value: 2, risk: 1 }));
  [[1470, 1019], [557, 2837], [2778, 1563], [2328, 2588], [3141, 2975], [2735, 3298], [3296, 1946]].forEach(w => M('tower', 'lt-' + gr(w), 'Lieutenant-Turm ' + gr(w), w, {
    desc: 'Lieutenant Hunt Tower: Auftrag annehmen, der Turm markiert einen Lieutenant. Lieutenants droppen legendäre (orange) Schlüssel.', value: 4, risk: 3 }));

  /* ---------- Munitions-/Westenlager (exakt) ---------- */
  [[698, 1055], [523, 1517], [548, 1865], [329, 2156], [656, 2626], [1456, 1663], [1535, 1938], [2073, 1476], [2176, 1416], [2239, 1395], [2260, 1590],
    [2295, 1878], [3399, 1278], [3248, 1338], [3167, 1773], [2939, 2095], [2960, 2381], [2766, 2479], [2632, 2573], [3025, 2715], [3405, 2656],
    [2492, 2821], [2807, 3084], [1336, 2547], [1820, 2848], [2134, 3109], [1193, 2963], [1473, 2978]]
    .forEach((w, i) => M('cache', 'cache-' + i, 'Munitions-/Westenlager ' + gr(w), w, { desc: 'Kiste mit Munition und Platten – zum Auffüllen zwischendurch.', value: 1, risk: 1 }));

  /* ---------- Tankstellen (exakt) ---------- */
  [[1257, 693], [1271, 1443], [1020, 1731], [726, 2370], [470, 2761], [1377, 3256], [1830, 3489], [1865, 1561], [2568, 1498], [2902, 1666],
    [1508, 2155], [2210, 2217], [2627, 2096], [3046, 2022], [2045, 2826], [2407, 2900], [3037, 2641], [3430, 2416]]
    .forEach(w => M('gas', 'gas-' + gr(w) + '-' + w[0], 'Tankstelle ' + gr(w), w, { desc: 'Fahrzeug auftanken.' }));
  [[916, 416], [2283, 1167], [3602, 1508], [3641, 2626], [2584, 3195], [2686, 3584]]
    .forEach(w => M('gas', 'mgas-' + gr(w), 'Boots-Tankstelle ' + gr(w), w, { desc: 'Tankstelle für Boote am Wasser.' }));

  /* ---------- Exfils (exakt, dmzmap.com) ---------- */
  const ex = [['revolution-dam', 'Revolution Dam', [1373, 848]], ['tong-il', 'Tong-il Village', [1474, 1216]], ['tong-il-sw', 'Tong-il Village Südwest', [1330, 1307]],
    ['rbc-east', 'Grenzübergang Ost', [2609, 1484]], ['pyonghwa', 'Pyonghwa Village', [1119, 1555]], ['outskirts', 'Cheongun Outskirts', [1825, 1589]],
    ['cheongun', 'Cheongun Village', [1856, 1726]], ['changsan-n', 'Chang-san Nord', [472, 1666]], ['changsan-e', 'Chang-san Ost', [866, 1980]],
    ['changsan-se', 'Chang-san Südost', [659, 2042]], ['changsan-s', 'Chang-san Süd', [386, 2128]], ['suburb', 'Imjin Suburb', [1486, 2085]],
    ['suburb-w', 'Imjin Suburb West', [998, 2162]], ['construction', 'Construction Zone', [3003, 2381]], ['deadtown-w', 'Deadtown West', [437, 2572]],
    ['wolves-ne', 'Wolves Stadium Nordost', [2558, 2595]], ['wolves', 'Wolves Stadium', [2480, 2715]], ['wolves-s', 'Wolves Stadium Süd', [2512, 2832]],
    ['wolves-sw', 'Wolves Stadium Südwest', [2336, 3068]], ['songdo-pier', 'Songdo Pier', [3584, 2678]], ['songdo-pier-e', 'Songdo Pier Ost', [3697, 2638]],
    ['riverheights', 'Hajin River Heights', [2348, 3254]]];
  for (const [id, n, w] of ex) M('exfil', 'exfil-' + id, 'Exfil ' + n, w, { src: [S.dm],
    desc: 'Exfil-Punkt: Heli rufen, Zone halten bis er landet. Spät im Match fliegt nur noch das Flugzeug (finale Exfil).',
    how: 'Vorher Umgebung räumen; Wertsachen ins gesicherte Fach, Schlüssel in den Secure-Slot.' });

  /* ---------- Banken + Tresore ---------- */
  const B = (id, name, w, conf, o) => M('bank', id, name, w, { conf, src: [S.ccMap, S.ath], value: 4, risk: 3, ...o });
  const bankHow = 'Autobatterie besorgen → in den Sicherungskasten → Schlüsselkarte „Bank Branch Vault Access“ an der Tresortür → Notiz mit 3 Ziffern finden, die 4. raten. Codes wechseln jedes Match.';
  B('bank-hq', 'Hanex-Zentrale (The Grid)', [2825, 2383], 'hoch', { poi: 'The Grid', threat: 'critical', value: 5, risk: 5,
    desc: 'Hauptgebäude der Hanex Bank: 2 Tastenfelder mit 6-stelligen Codes, 5 Safes, Goldbarren im Wert von 25.000 $.',
    how: 'Codes liegen im Director\'s Office des Design Center und im Netshin Security Office. Beide holen, dann die zwei Tastenfelder.' });
  B('bank-cheongun', 'Hanex-Filiale Cheongun', [2169, 1567], 'hoch', { poi: 'Cheongun Village', desc: 'Bankfiliale im Dorf, Tresorraum hinter Karten-Tür.', how: bankHow });
  B('bank-nurigo', 'Hanex Downtown Branch', [2668, 2190], 'hoch', { poi: 'NuriGO West', threat: 'high', desc: 'Bankfiliale in der Innenstadt (G6), Lobby mit Tresorraum.', how: bankHow });
  B('bank-g7', 'Hanex-Filiale G7', [2455, 2620], 'hoch', { poi: 'Wolves Stadium Nord', desc: 'Bankfiliale nördlich des Stadions.', how: bankHow });
  B('bank-wolves', 'Hanex-Filiale Wolves Stadium', [2428, 2936], 'hoch', { poi: 'Wolves Stadium', desc: 'Bankfiliale am Stadion.', how: bankHow });
  B('bank-songdo', 'Hanex-Filiale Songdo (Nord)', [3360, 2491], 'hoch', { poi: 'Songdo Wharf', desc: 'Bankfiliale im Norden der Wharf.', how: bankHow });
  B('vault-casino', 'Casino-Tresor (Counting Room)', [2268, 1410], 'hoch', { poi: 'Heavenly Luck Casino', value: 5, risk: 4,
    desc: 'Tresorraum im Hauptgeschoss des Casinos, Teil der Story-Mission Silent Ledger (12 Geldsäcke à 1.500 $).',
    how: 'Epischer Schlüssel „Counting Room Vault“; der Schlüssel kann in der Haksan School Armory (Deadtown) liegen.' });

  /* ---------- Safes (kein Schlüssel – halten zum Öffnen) ---------- */
  const SF = (id, name, w, conf, o) => M('safe', id, name, w, { conf, src: [S.ath, S.gpm], how: 'Am Safe die Interaktionstaste halten, bis er aufspringt – kein Schlüssel nötig. Laut, also vorher sichern.', value: 3, risk: 2, ...o });
  SF('safe-bravo', 'Safe Compound Bravo', near(cp.bravo, 30, -25), 'mittel', { desc: 'Im Büro des Wachturms.' });
  SF('safe-charlie', 'Safe Compound Charlie', near(cp.charlie, 30, -25), 'mittel', { desc: 'Im Büro mit dem gesprungenen Bildschirm.' });
  SF('safe-delta', 'Safe Compound Delta', near(cp.delta, 30, -25), 'mittel', { desc: 'In der Ecke des Zelts.' });
  SF('safe-foxtrot', 'Safe Compound Foxtrot', near(cp.foxtrot, 30, -25), 'mittel', { desc: 'Im Büro mit dem alten Funkgerät.' });
  SF('safe-reactor', 'Crack-Safe am Reaktor', [3385, 1400], 'mittel', { poi: 'Haneul Nuclear Reactor', desc: 'Östlich der Reaktorkuppel, auch Ziel des Nebenauftrags „Crack Safe“.', value: 4, risk: 4 });
  SF('safe-array-1', 'Array-Safe 1', [1955, 2365], 'mittel', { poi: 'Cheonwang Peak Array', desc: 'Einer von drei Safe-Räumen am Array, Chance auf Goldbarren.', value: 5, risk: 3 });
  SF('safe-array-2', 'Array-Safe 2', [2025, 2370], 'mittel', { poi: 'Cheonwang Peak Array', desc: 'Einer von drei Safe-Räumen am Array, Chance auf Goldbarren.', value: 5, risk: 3 });
  SF('safe-array-3', 'Array-Safe 3', [1990, 2430], 'mittel', { poi: 'Cheonwang Peak Array', desc: 'Einer von drei Safe-Räumen am Array, Chance auf Goldbarren.', value: 5, risk: 3 });
  SF('safe-hanex', '5 Safes Hanex-Zentrale', [2850, 2405], 'mittel', { poi: 'The Grid', desc: 'Hinter den beiden Tastenfeldern der Hanex-Zentrale.', value: 5, risk: 5 });

  /* ---------- Bosse + Lieutenants ---------- */
  const L = (id, name, w, poi, desc, o = {}) => M('boss', id, name, w, { poi, desc, conf: 'mittel', src: [S.ccMap, S.ccKeys], value: 5, risk: 4, ...o });
  L('boss-warden', 'Warden (Lieutenant)', [660, 960], '14th Political Prison', 'Wärter der Zitadelle.');
  L('boss-bale', 'Bale (Lieutenant)', [790, 2690], 'Deadtown', 'Lieutenant in Deadtown.');
  L('boss-chemist', 'Chemist (Lieutenant)', [3160, 1360], 'Haneul Nuclear Reactor', 'Lieutenant im Westteil des Reaktors (H4). Droppt den Schlüssel zu Chemist\'s Secure Armory.');
  L('boss-doctor', 'Doctor (Lieutenant)', [2385, 1890], 'Mirae General Hospital', 'Im 7. Stock des Krankenhauses. Droppt den Schlüssel zum Doctor\'s Command Office.', { floor: '7. Stock' });
  L('boss-gorani', 'Gorani (Lieutenant)', [2000, 2470], 'Daesong Ridge / Array', 'Streift zwischen E6 und F7. Droppt den Schlüssel zu Gorani\'s Scout Overlook.', { conf: 'niedrig' });
  L('boss-iskra', 'Iskra (Lieutenant)', [2060, 2300], 'Cheonwang Peak Array', 'Lieutenant am Array (F6). Droppt den Schlüssel zu Iskra\'s Control Room.');
  L('boss-jangui', 'Jang-ui (Lieutenant)', [2700, 2150], 'NuriGO West', 'Lieutenant in G6. Droppt den Schlüssel zu Jang-ui\'s Converted Power Room.');
  L('boss-jintae', 'Jin-Tae (Lieutenant)', [2290, 1375], 'Heavenly Luck Casino', 'Casino-Boss. Droppt den Schlüssel zu Jin-Tae\'s Private Lounge.');
  L('boss-roze', 'Roze (Lieutenant)', [2720, 2320], 'The Grid', 'Im Netshin-Hochhaus. Droppt den Schlüssel zu Roze\'s Highrise Armory.');
  L('boss-scavenger', 'Scavenger (Lieutenant)', [2540, 2690], 'Wolves Stadium', 'Lieutenant rund ums Stadion.');
  L('boss-colossus', 'Colossus (Commander)', [2010, 2350], 'Array / Cheongun / Songdo', 'Schwer gepanzerter Commander, taucht am Array, in Cheongun oder Songdo auf. Droppt den Boathouse Key.', { conf: 'niedrig' });
  L('boss-deathstalker', 'Deathstalker (Commander)', [2800, 2260], 'NuriGO / DBN', 'Drohnen-Commander bei NuriGO und DBN HQ. Event 03.–15.12.2026.', { conf: 'niedrig' });

  /* ---------- Weltereignisse ---------- */
  const tankDesc = 'Nordkoreanischer Kampfpanzer auf Patrouille (Imjin, Cheongun, Songdo, The Grid). Panzerabwehr mitnehmen.';
  M('event', 'tank-cheongun', 'Kampfpanzer – Cheongun', [2266, 1492], { src: [S.dm], desc: tankDesc });
  M('event', 'tank-grid', 'Kampfpanzer – The Grid', [2621, 2430], { src: [S.dm], desc: tankDesc });
  M('event', 'tank-songdo', 'Kampfpanzer – Songdo', [3409, 2655], { src: [S.dm], desc: tankDesc });
  M('event', 'tank-imjin', 'Kampfpanzer – Imjin', [1340, 2830], { conf: 'mittel', src: [S.ccMap], desc: tankDesc });
  M('drone', 'swarm-citadel', 'Drohnenschwarm Zitadelle', [720, 900], { conf: 'mittel', src: [S.ccMap], desc: 'Kampfdrohnen kreisen über der Zitadelle.' });
  M('drone', 'swarm-changsan', 'Drohnenschwarm Chang-san', [480, 2000], { conf: 'mittel', src: [S.ccMap], desc: 'Kampfdrohnen über der Luftwaffenbasis.' });
  M('drone', 'swarm-grid', 'Drohnenschwarm The Grid', [2620, 2360], { conf: 'mittel', src: [S.ccMap], desc: 'Kampfdrohnen über der Innenstadt.' });

  /* ---------- Abgestürzte Drohnen (exakt, dmzcodex.com) ---------- */
  {
    const seen = {};
    [[915, 2820], [932, 2978], [1216, 3246], [1542, 2880], [1500, 2829], [1550, 2664], [1323, 2728], [2318, 2727], [2504, 2723], [2516, 2612],
      [2820, 2958], [3397, 2806], [3503, 2522], [3005, 2461], [1916, 2188], [2188, 1758], [1591, 1430], [3600, 2739]].forEach(w => {
      const g = gr(w); seen[g] = (seen[g] || 0) + 1;
      M('drone', 'crash-' + g + (seen[g] > 1 ? '-' + seen[g] : ''), 'Abgestürzte Drohne ' + g, w, { src: [S.codex, S.ccOrders],
        desc: 'Mögliche Absturzstelle für den Nebenauftrag „Crashed Drone“: Drohne bergen, Belohnung und Loot. Pro Match ist nur ein Teil davon aktiv.' });
    });
  }

  /* ---------- Nachschub (Lost Supply Drop, exakt, dmzcodex.com) ---------- */
  const SD = (id, w, where) => M('supply', 'drop-' + id, 'Verlorener Nachschub ' + gr(w), w, { src: [S.codex, S.ccOrders],
    desc: 'Nebenauftrag „Lost Supply Drop“ – mögliche Absturzstelle' + (where ? ': ' + where : '.'), how: 'Kiste öffnen und plündern; manche hängen fest und müssen heruntergeholt werden.', value: 3, risk: 2 });
  SD('B6', [427, 2267], 'südlich des Flugfelds.');
  SD('C7', [1006, 2523], 'unter der blauen Brücke über den Hajin-Fluss.');
  SD('D4', [1468, 1500]);
  SD('E4', [1622, 1492], 'neben dem Panzerwrack.');
  SD('E7', [1819, 2666]);
  SD('E8', [1738, 3197], 'an der Waldstraße.');
  SD('F4', [2132, 1323], 'nordwestlich des Casinos.');
  SD('F5', [2325, 1815], 'hängt im Atrium des Krankenhauses – mit einer Granate herunterholen.');
  SD('F6', [2156, 2277]);
  SD('H5', [3080, 1824]);
  SD('H5b', [3184, 1680]);
  SD('I6', [3491, 2045], 'bei den Turtle Islands.');
  SD('C5', [756, 1863]);
  SD('H4', [2875, 1523]);
  SD('H6', [2856, 2330]);
  SD('C6', [962, 2086]);

  /* ---------- Story-Missionen ---------- */
  const MI = (id, name, w, poi, desc) => M('mission', id, name, w, { poi, desc, conf: 'mittel', src: [S.ccOrders] });
  MI('ms-critical', 'Critical Extraction', near(fort.mirae, -45, 10), 'Mirae General Hospital', 'Story-Mission im Krankenhaus.');
  MI('ms-ledger', 'Operation Silent Ledger', near(fort.casino, -45, 10), 'Heavenly Luck Casino', 'Counting Room ausräumen: 12 Geldsäcke à 1.500 $.');
  MI('ms-shopping', 'Shopping Hacks', near(fort.nurigo, -45, 10), 'NuriGO Mall', 'Story-Mission in der Mall.');
  MI('ms-ember', 'Fallen Ember', [3240, 1440], 'Haneul Nuclear Reactor', 'Belohnung: Reactor DRC Locker (Ultra-Schlüssel).');
  MI('ms-citadel', 'Iron Citadel', near([413, 2017], -45, 10), 'Chang-san Air Base', 'Belohnung: Supreme Leader\'s Bunker Access Card.');
  MI('ms-grid', 'Grid Assault', near([2662, 2395], -45, 10), 'The Grid', 'Angriff auf die Innenstadt.');

  /* ---------- Bunker & Silos (exakt, dmzcodex.com) ---------- */
  for (const w of [[715, 612], [1235, 896], [1057, 1232], [101, 1859], [237, 2558], [161, 2891]])
    M('silo', 'silo-' + gr(w), 'Silo-Bunker ' + gr(w), w, { src: [S.codex, S.ccLoot, S.gf], value: 4, risk: 2,
      desc: 'Raketensilo-Bunker mit Kontrollraum und gutem Loot.', how: 'Der Seiteneingang ist immer offen – kein Schlüssel nötig.' });
  M('silo', 'bunker-supreme', 'Bunker-Eingang Supreme Leader', [438, 2061], { src: [S.codex], poi: 'Chang-san Air Base', threat: 'extreme', value: 5, risk: 5,
    desc: 'Eingang zum Supreme Leader\'s Bunker unter der Luftwaffenbasis; drinnen Air Base Armory und DRC Locker.', how: 'Supreme Leader\'s Bunker Access Card (Belohnung Iron Citadel) bzw. Air Base Armory Card.' });
  M('silo', 'bunker-crawl', 'Bunker-Kriechgang', [447, 1786], { src: [S.codex], poi: 'Chang-san Air Base', value: 3, risk: 4,
    desc: 'Enger Kriechgang in den Bunkerbereich am Nordrand der Basis.', how: 'Ducken und durchkriechen – leiser Weg an den Wachen vorbei.' });
  M('silo', 'bunker-ricemill', 'Bunker an der Reismühle', [1438, 3011], { src: [S.codex], poi: 'Rice Mill', value: 4, risk: 3,
    desc: 'Bunkerbereich unter der Reismühle mit Schlüsselräumen (Foreman\'s Office, Explosives Lab).' });

  /* ---------- SAM-Stellungen (exakt, dmzcodex.com) ---------- */
  [[428, 2713], [1068, 2902], [3447, 2597], [2460, 2634], [2642, 2467], [2625, 2286], [2801, 2885], [2269, 2902], [2887, 2450], [3159, 3219],
    [2746, 2020], [3168, 1437], [2117, 1708], [1965, 1232], [318, 1887], [661, 2012], [315, 2076]].forEach((w, i) =>
    M('sam', 'sam-' + gr(w) + '-' + i, 'SAM-Stellung ' + gr(w), w, { src: [S.codex, S.ccOrders], value: 3, risk: 3,
      desc: 'Flugabwehrstellung, Ziel des Nebenauftrags „Capture SAM“. Solange sie feindlich ist, sind Luftfahrzeuge in der Nähe gefährdet.',
      how: 'Stellung räumen und am Terminal übernehmen.' }));

  /* ---------- Geheime Spots ---------- */
  M('secret', 'sec-prison-bunker', 'Geheimer Bunker beim Gefängnis', [900, 820], { conf: 'niedrig', src: [S.ath], value: 4, risk: 3,
    desc: 'Bunker mit Drucktür ohne Code; der Schlüssel liegt zufällig darin verteilt.', how: 'Tür öffnet ohne Code, drinnen nach dem Zufallsschlüssel suchen.' });
  M('secret', 'sec-deadtown-roof', 'Raum mit Dachloch (Deadtown)', [720, 2700], { conf: 'niedrig', src: [S.ath], value: 3, risk: 2,
    desc: 'Verschlossener Raum, in den man durch ein Loch im Dach hineinkommt.', how: 'Aufs Nachbardach und durchs Loch springen.' });
  M('secret', 'sec-hazmat', 'Schutzanzüge (Reaktor)', [3240, 1380], { conf: 'mittel', src: [S.codex, S.ath], value: 3, risk: 4,
    desc: 'Rund um Reaktor 01 und 02 gibt es 16 mögliche Fundstellen für Schutzanzüge – nötig für den Reactor DRC Locker unter Wasser.' });
  M('secret', 'sec-container', 'Irradiated Container verarbeiten', [3180, 1395], { conf: 'mittel', src: [S.ccKeys], value: 5, risk: 4,
    desc: 'Den Irradiated Container (Ultra-Gegenstand) im Reactor 02 verarbeiten.' });
  [[586, 2709, 'Eundeok-Restaurant'], [1858, 1317], [1716, 2577], [3372, 1266], [3367, 2500], [2443, 2936], [2655, 2192], [2163, 1569], [3421, 1398],
    [2775, 2028], [2687, 2627], [2332, 1856], [1978, 1360, 'Schießstand'], [2292, 1402, 'Casino']].forEach(([x, y, n]) => {
    const w = [x, y];
    M('secret', 'keypad-' + gr(w) + '-' + x, 'Tastenfeld-Tür ' + (n ? n + ' ' : '') + gr(w), w, { src: [S.codex], value: 4, risk: 3,
      desc: 'Tür mit Zahlenschloss. Der Code steht auf einer Notiz in der Nähe und wechselt jedes Match.', how: 'Umgebung nach der Code-Notiz absuchen, dann eintippen.' });
  });
  const HE = (id, name, w, desc) => M('secret', 'hidden-' + id, name, w, { src: [S.codex], value: 3, risk: 2, desc });
  HE('b3n', 'Versteckter Zugang Zitadelle Nord', [671, 846], 'Versteckter Weg an der Nordseite des Gefängnisses.');
  HE('b3w', 'Versteckter Zugang Gefängnis West', [549, 1131], 'Versteckter Weg an der Westseite des Gefängnisses.');
  HE('c5', 'Wartungstunnel unter der Schnellstraße', [963, 1766], 'Servicetunnel unter der Schnellstraße bei Pyonghwa.');
  HE('f4-police', 'Unterirdischer Zugang Polizei Cheongun', [2092, 1292], 'Unterirdischer Weg zur Polizeiwache Cheongun.');
  HE('f4-casino', 'Unterirdischer Durchbruch Casino', [2157, 1292], 'Unterirdischer Weg ins Casino – an den Wachen am Haupteingang vorbei.');
  HE('f4-escape', 'Geheimer Fluchtweg Casino', [2360, 1390], 'Fluchtweg aus dem Casino nach Osten.');
  HE('f6', 'Versteckter Zugang Array', [2075, 2432], 'Versteckter Weg zum Array-Gebäude.');
  HE('e6', 'Versteckter Zugang Mujin', [1925, 2332], 'Versteckter Weg am Hang des Cheonwang Peak.');
  HE('b7a', 'Versteckter Zugang Deadtown Nord', [658, 2598], 'Versteckter Weg in Deadtown.');
  HE('b7b', 'Versteckter Zugang Deadtown West', [571, 2605], 'Versteckter Weg in Deadtown.');
  HE('d8', 'Versteckter Zugang Reismühle', [1413, 3053], 'Versteckter Weg zum Bunker unter der Reismühle.');
  [[455, 2173], [343, 2202], [525, 2153], [577, 2077], [227, 2116], [150, 1956], [279, 1785], [430, 1709], [513, 1749]].forEach((w, i) =>
    HE('cs' + i, 'Mauerdurchbruch Chang-san ' + gr(w), w, 'Lücke in der Mauer der Luftwaffenbasis – Einstieg abseits der Tore.'));
  [[2828, 3080, 'Hajin River Heights'], [3113, 2144, 'NuriGO Mall'], [823, 479, 'Hanrim Village'], [692, 2397, 'Deadtown'], [2697, 2125, 'NuriGO West'], [2021, 1448, 'Cheongun Village']]
    .forEach(([x, y, n]) => M('secret', 'deaddrop-' + gr([x, y]), 'Dead Drop ' + n, [x, y], { src: [S.codex], value: 2, risk: 1,
      desc: 'Toter Briefkasten: Gegenstände einlagern oder abholen.' }));
  M('portal', 'x01-entrance', 'Zugang X01 Black Site', [703, -398], { src: [S.codex, S.ccMap, S.ath], value: 5, risk: 5,
    desc: 'Eingang zur Zone X01 (eigene Karte) am Nordrand, Feld B0.',
    how: 'Osttor per Wandschalter öffnen, Lastenaufzug nehmen – der ganze Trupp muss mitfahren.' });

  /* ---------- Top-Lootspots ---------- */
  const T = (id, name, w, value, risk, desc, o = {}) => M('loot', id, name, w, { value, risk, desc, conf: 'mittel', src: [S.tracker, S.ccLoot], ...o });
  T('loot-bunker', 'Bunker-Waffenkammer Chang-san', [470, 2165], 5, 5, 'Die stärkste Waffenkammer der Karte im Bunker der Luftwaffenbasis.', { how: 'Zugangskarte im Admin Complex aufwerten, dann in den Bunker.' });
  T('loot-grid', 'The Grid (Netshin + Hanex)', [2700, 2420], 5, 5, 'Viele Schlüsselräume, Hanex-Zentrale mit Goldbarren.');
  T('loot-prison', 'Zitadelle', [730, 1040], 5, 5, 'Mehrere Flügel mit Waffenkammern.');
  T('loot-casino', 'Casino-Tresore', [2300, 1440], 5, 4, 'Counting Room, Vault Armory und Lounge.');
  T('loot-haksan', 'Haksan School Armory', [800, 2620], 4, 3, 'Waffenkammer der Schule in Deadtown – kann den Counting-Room-Schlüssel enthalten.');
  T('loot-array', 'Array-Safes', [1990, 2340], 5, 3, 'Drei Safe-Räume mit Chance auf Goldbarren.');
  T('loot-reactor', 'Reaktor', [3330, 1440], 4, 4, 'Labore, Kontrollräume, Crack-Safe.');
  T('loot-echo', 'Gangbyeon Apartment B (Echo)', [2800, 2830], 4, 3, 'Stronghold mit gutem Loot.');
  T('loot-daesong', 'Daesong Ridge – offene Lager', [1930, 2700], 3, 2, 'Offene Kisten, wenig Gegner.');
  T('loot-mirae', 'Mirae Hospital', [2330, 1880], 3, 2, 'Medizin und Laborräume.');
  T('loot-nurigo-e', 'NuriGO East', [3120, 2240], 3, 3, 'Läden und Lager.');
  T('loot-imjin', 'Imjin Farmland', [1270, 2810], 2, 1, 'Ruhige Felder, Scheunen.');
  T('loot-songdo', 'Songdo Wharf', [3300, 2640], 2, 1, 'Container am Hafen.');

  D.markers = out;
})(window.DMZ_DATA);
