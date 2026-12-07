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

  // Gefahrenzonen wie auf der Tac-Map im Spiel (Weltkoordinaten). Reaktor: aus den offiziellen Activision-Kartenkacheln
  // (callofduty.com, 4096er-Pixel) ausgemessen; Chang-san und The Grid: aus der Tac-Map auf dmzmap.com.
  // rot = Hochrisikozone bzw. Strahlungskern (Schutzanzug), gelb = Strahlungsbereich (Gasmaske)
  D.origZones = [
    { name: 'Chang-san Air Base – rote Zone', farbe: 'rot', pw: [[701, 1967], [698, 2013], [651, 2048], [602, 2072], [583, 2102], [560, 2128], [530, 2147], [506, 2168], [474, 2178], [446, 2192], [418, 2207], [387, 2219], [355, 2221], [325, 2199], [304, 2159], [287, 2133], [267, 2122], [242, 2117], [206, 2119], [170, 2060], [160, 1970], [175, 1880], [217, 1827], [236, 1810], [257, 1795], [273, 1765], [294, 1737], [323, 1726], [355, 1724], [390, 1696], [425, 1699], [461, 1706], [494, 1722], [518, 1751], [544, 1774], [571, 1798], [595, 1826], [629, 1851], [651, 1886], [688, 1923]] },
    { name: 'The Grid – rote Zone', farbe: 'rot', pw: [[2944, 2475], [2932, 2502], [2927, 2529], [2918, 2555], [2911, 2582], [2907, 2614], [2888, 2636], [2842, 2625], [2809, 2617], [2787, 2617], [2761, 2595], [2745, 2598], [2729, 2594], [2714, 2588], [2705, 2566], [2695, 2557], [2685, 2552], [2676, 2546], [2664, 2542], [2656, 2532], [2645, 2524], [2612, 2524], [2588, 2513], [2565, 2497], [2558, 2475], [2526, 2448], [2527, 2419], [2526, 2389], [2539, 2363], [2555, 2339], [2608, 2352], [2637, 2353], [2653, 2341], [2679, 2351], [2696, 2350], [2713, 2352], [2729, 2370], [2742, 2371], [2753, 2384], [2763, 2392], [2773, 2397], [2782, 2404], [2801, 2401], [2822, 2402], [2851, 2403], [2882, 2410], [2932, 2419], [2942, 2446]] },
    { name: 'Haneul Nuclear Reactor – Strahlungsbereich (Gasmaske)', farbe: 'gelb', pw: [[3631, 1383], [3642, 1446], [3625, 1506], [3596, 1560], [3568, 1617], [3537, 1679], [3501, 1751], [3441, 1794], [3368, 1812], [3293, 1794], [3229, 1751], [3170, 1726], [3113, 1701], [3063, 1661], [3039, 1599], [3020, 1544], [3011, 1487], [2995, 1436], [2981, 1383], [2989, 1327], [3015, 1280], [3051, 1240], [3084, 1202], [3119, 1171], [3160, 1148], [3202, 1126], [3245, 1109], [3293, 1109], [3340, 1112], [3386, 1123], [3431, 1139], [3475, 1161], [3523, 1186], [3557, 1228], [3580, 1277], [3605, 1327]] },
    { name: 'Haneul Nuclear Reactor – Strahlungskern (Schutzanzug)', farbe: 'rot', pw: [[3470, 1383], [3472, 1414], [3467, 1448], [3453, 1476], [3434, 1503], [3411, 1525], [3385, 1546], [3358, 1565], [3329, 1585], [3293, 1598], [3259, 1576], [3233, 1554], [3203, 1541], [3178, 1522], [3157, 1500], [3143, 1471], [3130, 1443], [3121, 1414], [3102, 1383], [3102, 1348], [3110, 1315], [3124, 1283], [3145, 1255], [3169, 1232], [3198, 1215], [3229, 1204], [3260, 1196], [3293, 1188], [3327, 1185], [3357, 1202], [3385, 1221], [3409, 1240], [3431, 1264], [3448, 1291], [3454, 1323], [3465, 1351]] }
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
