'use strict';
/* DMZ-Karte – Grunddaten. Positionen: Weltmaß 400 je Rasterfeld (Spalte A = 0…400, Zeile r = (r−1)·400 … r·400).
   Exakte Positionen (w) stammen aus den Koordinaten der Fan-Karten metaradar.gg, dmzmap.com und dmzcodex.com,
   umgerechnet mit einer Kalibrierung, die alle 138 von 138 Rasterangaben trifft (X = 39·x%, Y = 680 + 28,5·y%). */
window.DMZ_DATA = window.DMZ_DATA || {};
(function (D) {
  const gr = ([x, y]) => 'ABCDEFGHIJ'[Math.floor(x / 400)] + (Math.floor(y / 400) + 1);
  D.gr = gr;
  D.SRC = {
    mr: 'https://metaradar.gg/modernwarfare4/dmz/hajin',
    dm: 'https://dmzmap.com/',
    ccMap: 'https://codcentral.net/blog/mw4-dmz-map/',
    ccKeys: 'https://codcentral.net/blog/mw4-dmz-keys/',
    ccLoot: 'https://codcentral.net/blog/mw4-dmz-loot-strategies/',
    ccOrders: 'https://codcentral.net/blog/mw4-dmz-orders/',
    codex: 'https://dmzcodex.com/map/',
    tracker: 'https://dmztracker.gg/guides/best-loot-locations/',
    ath: 'https://allthings.how/',
    gf: 'https://gamerfuzion.com/',
    gpm: 'https://gamingpromax.com/',
    gr: 'https://gamerant.com/'
  };
  D.meta = {
    name: 'Hajin', full: 'Hajin Exclusion Zone', game: 'Call of Duty: Modern Warfare 4 · DMZ',
    stand: '07.12.2026', season: 'Season 1', cols: 'ABCDEFGHIJ', rows: 9,
    hint: 'Inoffizielles Fan-Werkzeug. Hintergrund ist nur die Originalkarte, die du selbst lädst. ' +
      'Marker mit Sicherheit „hoch“ sitzen auf den Koordinaten der Fan-Karten, „mittel“ = Feld belegt, Stelle im Ort geschätzt, ' +
      '„niedrig“ = nur Rasterfeld bekannt.',
    // Standard-Rahmen eines Tac-Map-Screenshots (Kartenrand bis Kartenrand, wie dmzmap.com)
    imgFrame: { x: 0, y: 680, w: 3900, h: 2850 },
    // Bekannte Kartenbilder, erkannt am Seitenverhältnis (Breite/Höhe) → Rahmen ohne Ausrichten
    imgFrames: [
      { name: 'dmzcodex 4096/2048 (quadratisch)', aspect: 1, widths: [4096, 2048], frame: { x: -1176.03, y: -1647.04, w: 6356.02, h: 6480.43 } },
      { name: 'dmzmap 1600×1147', aspect: 1600 / 1147, widths: [1600, 800], frame: { x: 0, y: 680, w: 3900, h: 2850 } }
    ],
    fullMapUrl: 'https://dmzcodex.com/images/map/hajin-4096.webp',
    fullMapLabel: '4096 × 4096'
  };

  // 13 Hauptorte + benannte Gebiete (w = exakt, metaradar.gg)
  const P = (id, name, w, o = {}) => ({ id, name, w, g: gr(w), ...o });
  D.pois = [
    P('prison', '14th Political Prison', [760, 919], { major: true, threat: 'high', alt: 'Gefängnis Zitadelle Citadel' }),
    P('changsan', 'Chang-san Air Base', [413, 2017], { major: true, threat: 'critical', alt: 'Luftwaffenbasis Flughafen' }),
    P('deadtown', 'Deadtown', [748, 2668], { major: true, threat: 'low' }),
    P('imjin', 'Imjin Farmland', [1299, 2781], { major: true, threat: 'low', alt: 'Reismühle Felder' }),
    P('cheongun', 'Cheongun Village', [2092, 1541], { major: true, threat: 'low', alt: 'Casino Heavenly Luck' }),
    P('reactor', 'Haneul Nuclear Reactor', [3290, 1392], { major: true, threat: 'high', alt: 'Reaktor Atomkraftwerk' }),
    P('mirae', 'Mirae General Hospital', [2362, 1808], { major: true, threat: 'low', alt: 'Krankenhaus' }),
    P('nurigo', 'NuriGO Mall', [2915, 2118], { major: true, threat: 'medium', alt: 'Einkaufszentrum' }),
    P('array', 'Cheonwang Peak Array', [1988, 2394], { major: true, threat: 'medium', alt: 'Antennen Peak' }),
    P('grid', 'The Grid', [2662, 2395], { major: true, threat: 'critical', alt: 'Netshin Hanex Innenstadt' }),
    P('songdo', 'Songdo Wharf', [3275, 2611], { major: true, threat: 'low', alt: 'Hafen' }),
    P('wolves', 'Wolves Stadium', [2474, 2750], { major: true, threat: 'medium', alt: 'Stadion' }),
    P('riverheights', 'Hajin River Heights', [2764, 2992], { major: true, threat: 'medium' }),
    P('jayon', 'Jayon Warehouses', [450, 205]),
    P('rbc-w', 'Russischer Grenzübergang (West)', [874, 318]),
    P('rbc', 'Russischer Grenzübergang', [1842, 1210]),
    P('rbc-e', 'Russischer Grenzübergang (Ost)', [2834, 1373]),
    P('hanrim', 'Hanrim Village', [1034, 545]),
    P('dam', 'Revolution Dam', [1411, 675]),
    P('tongil', 'Tong-il Village', [1456, 1167]),
    P('pyonghwa', 'Pyonghwa Village', [1175, 1617]),
    P('namjin', 'Namjin Riverside', [1625, 3414]),
    P('southisland', 'South Island', [2989, 3218]),
    P('outskirts', 'Cheongun Outskirts', [1813, 1373]),
    P('suburb', 'Imjin Suburb', [1505, 2123]),
    P('mujin', 'Mujin Pass', [1965, 2068]),
    P('daesong', 'Daesong Ridge', [1957, 2660]),
    P('turtle', 'Oamsik Turtle Islands', [3486, 1995]),
    P('nurigo-w', 'NuriGO West', [2666, 2107]),
    P('shoreline', 'Shoreline Station', [3306, 2134]),
    P('nurigo-e', 'NuriGO East', [3095, 2215]),
    P('dbn', 'DBN Headquarters', [2775, 2291]),
    P('hanex', 'Hanex Bank (Zentrale)', [2825, 2383]),
    P('construction', 'Construction Zone', [3062, 2552]),
    P('songdo-pier', 'Songdo Pier', [3624, 2709])
  ];

  // Gefahrenzonen (Kreise in Rasterfeldern; Mittelpunkt = exakte Ortsposition)
  const Z = (name, w, r, threat) => ({ name, c: [w[0] / 400, w[1] / 400], r, threat });
  D.zones = [
    Z('14th Political Prison', [760, 919], .62, 'high'),
    Z('The Citadel', [686, 996], .24, 'critical'),
    Z('Chang-san Air Base', [413, 2017], .62, 'critical'),
    Z('Supreme Leader\'s Bunker', [430, 2160], .16, 'extreme'),
    Z('Deadtown', [748, 2668], .55, 'low'),
    Z('Re-Education Center', [622, 2623], .2, 'medium'),
    Z('Imjin Farmland', [1299, 2781], .7, 'low'),
    Z('Rice Mill', [1431, 3009], .2, 'medium'),
    Z('Cheongun Village', [2092, 1541], .6, 'low'),
    Z('Heavenly Luck Casino', [2270, 1397], .2, 'high'),
    Z('Mirae General Hospital', [2370, 1917], .35, 'low'),
    Z('Cheonwang Peak Array', [1988, 2394], .42, 'medium'),
    Z('Haneul Nuclear Reactor', [3290, 1392], .62, 'high'),
    Z('NuriGO East', [3095, 2215], .3, 'medium'),
    Z('NuriGO West', [2666, 2107], .3, 'high'),
    Z('The Grid', [2662, 2395], .4, 'critical'),
    Z('Netshin Tower', [2700, 2300], .12, 'extreme'),
    Z('Songdo Wharf', [3275, 2611], .45, 'low'),
    Z('Wolves Stadium', [2474, 2750], .35, 'medium'),
    Z('Hajin River Heights', [2764, 2992], .4, 'medium')
  ];
})(window.DMZ_DATA);
