'use strict';
/* Lootrouten, Missionsliste, Mechanik. Stationen verweisen per ref auf Marker (exakte Positionen). */
(function (D) {
  const S = D.SRC;
  const st = (ref, label, note) => ({ ref, label, note });
  D.routes = [
    { id: 'safe-run', name: 'Safe Run (alle Compound-Safes)', time: '~11 min', risk: 'mittel', src: [S.gf, S.ath],
      desc: 'Klassiker: von Delta im Osten über alle Compounds nach Westen, Safes ohne Schlüssel, Exfil Tong-il.',
      stations: [st('cp-delta', 'Compound Delta', 'Safe in der Zeltecke.'), st('cp-echo', 'Compound Echo', 'Gangbyeon Apartment B mitnehmen.'),
        st('cp-bravo', 'Compound Bravo', 'Safe im Wachturm-Büro.'), st('cp-alpha', 'Compound Alpha', 'Offene Kisten.'),
        st('cp-charlie', 'Compound Charlie', 'Safe im Büro mit gesprungenem Bildschirm.'), st('cp-foxtrot', 'Compound Foxtrot', 'Safe im Büro mit Funkgerät.'),
        st('exfil-tong-il', 'Exfil Tong-il', 'Ausfliegen.')] },
    { id: 'mirae-east', name: 'Mirae → NuriGO East (ohne Grid)', time: '~12 min', risk: 'niedrig', src: [S.gf],
      desc: 'Ruhige Oststrecke, die The Grid bewusst umgeht.',
      stations: [st('hosp-mirae', 'Mirae Hospital', 'Medizin, Labor im 7. Stock.'), st('loot-nurigo-e', 'NuriGO East', 'Läden plündern.'),
        st('police-H6', 'Polizeiwache H6', 'Waffenkammer mit Police Station Armory.'), st('cache-14', 'Munitionslager H5', 'Auffüllen.'),
        st('exfil-construction', 'Exfil Construction Zone', 'Ausfliegen.')] },
    { id: 'iron-citadel-solo', name: 'Iron Citadel – Solo-Runde West', time: '~33 min', risk: 'hoch', src: [S.gf],
      desc: 'Lange Westrunde für Solospieler mit Bunkern, Dörfern und Compounds.',
      stations: [st('fort-reed', 'Deadtown', 'Re-Education Center.'), st('loot-bunker', 'Bunker Chang-san', 'Nur mit Karte.'),
        st('fire-C5', 'Häuser C5', 'Kleine Häuser durchsuchen.'), st('cp-foxtrot', 'Compound Foxtrot', 'Safe.'),
        st('police-C5', 'Pyonghwa', 'Polizei + Feuerwache.'), st('sec-prison-bunker', 'Waldbunker beim Gefängnis', 'Drucktür ohne Code.'),
        st('fire-C2', 'Hanrim', 'Schwarzmarkt C2.'), st('cp-charlie', 'Compound Charlie', 'Safe.'), st('exfil-suburb', 'Exfil Imjin Suburb', 'Nahe Mujin Pass.')] },
    { id: 'six-bunkers', name: 'Sechs Silo-Bunker', time: '~17 min', risk: 'mittel', src: [S.ccLoot, S.gf],
      desc: 'Alle Raketensilos im Westen, Seiteneingänge immer offen. Achtung: Silo-Felder nur auf ±1 Feld bekannt.',
      stations: [st('silo-B2', 'Silo B2'), st('silo-D3', 'Silo D3'), st('silo-C4', 'Silo C4'), st('silo-A5', 'Silo A5'), st('silo-A7', 'Silo A7'), st('silo-A8', 'Silo A8'),
        st('exfil-deadtown-w', 'Exfil Deadtown West')] },
    { id: 'airbase-sweep', name: 'Air Base Sweep', time: '~15 min', risk: 'kritisch', src: [S.tracker],
      desc: 'Luftwaffenbasis komplett: Karte aufwerten, Bunker plündern.',
      stations: [st('door-fielddepot', 'Field Depot'), st('door-modshop', 'Weapons Mod Workshop'), st('fort-admin', 'Admin Complex – Karte aufwerten'),
        st('door-ab-armory', 'Bunker-Waffenkammer'), st('exfil-changsan-s', 'Exfil Chang-san Süd')] },
    { id: 'echo', name: 'Echo-Stronghold kurz', time: '~4 min', risk: 'mittel', src: [S.tracker],
      desc: 'Schneller Abstecher für guten Loot.',
      stations: [st('cp-echo', 'Compound Echo'), st('door-gangbyeon', 'Gangbyeon Apartment B'), st('exfil-wolves-s', 'Exfil Wolves Süd')] },
    { id: 'ember-silos', name: 'Fallen Ember → Süden → Array', time: '~14 min', risk: 'mittel', src: [S.gf],
      desc: 'Von Delta über den Süden hoch zum Array.',
      stations: [st('cp-delta', 'Compound Delta'), st('cache-22', 'Lager H8'), st('cp-bravo', 'Compound Bravo'), st('cp-alpha', 'Compound Alpha'),
        st('loot-array', 'Array-Safes'), st('exfil-suburb', 'Exfil Imjin Suburb')] },
    { id: 'casino-nord', name: 'Casino & Nordmitte', time: '~12 min', risk: 'hoch', src: [S.ccLoot],
      desc: 'Casino-Tresore, Polizei F4, Bankfiliale Cheongun.',
      stations: [st('door-vaultarmory', 'Vault Armory (Tiefgarage)'), st('door-counting', 'Counting Room'), st('bank-cheongun', 'Hanex-Filiale Cheongun'),
        st('police-F4', 'Polizei F4'), st('exfil-cheongun', 'Exfil Cheongun Village')] },
    { id: 'orange-hunt', name: 'Orange-Schlüssel-Jagd Ost', time: '~25 min', risk: 'hoch', src: [S.ccKeys],
      desc: 'Lieutenants im Osten legen und ihre legendären Räume direkt öffnen.',
      stations: [st('boss-doctor', 'Doctor (Mirae, 7. Stock)'), st('door-doctor', 'Doctor\'s Command Office'), st('boss-jangui', 'Jang-ui (G6)'),
        st('door-jangui', 'Converted Power Room (NuriGO unten)'), st('boss-chemist', 'Chemist (Reaktor H4)'), st('door-chemist', 'Secure Armory (Bootshaus)'),
        st('exfil-rbc-east', 'Exfil Grenzübergang Ost')] }
  ];

  D.missions = [
    { group: 'Story-Missionen', name: 'Critical Extraction', refs: ['ms-critical'], threat: 'low', desc: 'Im Mirae General Hospital.' },
    { group: 'Story-Missionen', name: 'Operation Silent Ledger', refs: ['ms-ledger', 'door-counting'], reward: '12 × 1.500 $', threat: 'high', desc: 'Counting Room im Casino ausräumen (epischer Schlüssel).' },
    { group: 'Story-Missionen', name: 'Shopping Hacks', refs: ['ms-shopping'], threat: 'medium', desc: 'In der NuriGO Mall.' },
    { group: 'Story-Missionen', name: 'Fallen Ember', refs: ['ms-ember', 'door-reactor-drc'], reward: 'Reactor DRC Locker (rot)', threat: 'high', desc: 'Am Reaktor; Schutzanzug nötig.' },
    { group: 'Story-Missionen', name: 'Iron Citadel', refs: ['ms-citadel', 'door-supreme'], reward: 'Supreme Leader\'s Bunker Card (orange)', threat: 'critical', desc: 'Luftwaffenbasis.' },
    { group: 'Story-Missionen', name: 'Grid Assault', refs: ['ms-grid'], threat: 'critical', desc: 'Angriff auf die Innenstadt.' },
    { group: 'Dynamische Einsätze (10–20 k $ + Nachschub)', name: 'Signal Breaker', cat: 'mission', desc: 'Signal stören; Ort wechselt pro Match.' },
    { group: 'Dynamische Einsätze (10–20 k $ + Nachschub)', name: 'Dead Man\'s Cache', cat: 'mission', desc: 'Versteck eines Gefallenen finden.' },
    { group: 'Dynamische Einsätze (10–20 k $ + Nachschub)', name: 'Chemical Denial', cat: 'mission', desc: 'Chemiewaffen sichern.' },
    { group: 'Dynamische Einsätze (10–20 k $ + Nachschub)', name: 'Hunt Operators', cat: 'mission', desc: 'Feindliches Team jagen.' },
    { group: 'Dynamische Einsätze (10–20 k $ + Nachschub)', name: 'Broken Resupply', cat: 'supply', desc: 'Nachschublieferung reparieren und verteidigen.' },
    { group: 'Dynamische Einsätze (10–20 k $ + Nachschub)', name: 'Special Delivery', cat: 'supply', desc: 'Lieferung zustellen.' },
    { group: 'Nebenaufträge', name: 'UAV-Turm aktivieren', cat: 'uav', refs: ['uav-B3-610'], reward: 'ca. 2.000 $', desc: '14 Türme auf der Karte (Ebene „UAV-Türme“).' },
    { group: 'Nebenaufträge', name: 'Lieutenant Hunt Tower', cat: 'tower', refs: ['lt-D3'], desc: 'Markiert einen Lieutenant – Weg zu orangen Schlüsseln.' },
    { group: 'Nebenaufträge', name: 'Lost Supply Drop', cat: 'supply', refs: ['drop-F5', 'drop-C7'], desc: '11 bekannte Felder (Ebene „Nachschubkisten“).' },
    { group: 'Nebenaufträge', name: 'Crashed Drone', cat: 'drone', refs: ['crash-D7'], desc: 'Abgestürzte Drohne bergen.' },
    { group: 'Nebenaufträge', name: 'Crack Safe', cat: 'safe', refs: ['safe-reactor'], desc: 'Safe knacken.' },
    { group: 'Nebenaufträge', name: 'Capture SAM', cat: 'mission', desc: 'SAM-Stellung einnehmen (8 Stellungen; Positionen in den Quellen ohne Koordinaten).' },
    { group: 'Nebenaufträge', name: 'Paid Intel / Loot Radio Tower / Repair Truck', cat: 'mission', desc: 'Kleinere Aufträge ohne festen Ort.' },
    { group: 'Events', name: 'Deathstalker-Event', cat: 'event', refs: ['boss-deathstalker'], desc: '03.–15.12.2026 bei NuriGO und DBN HQ.' },
    { group: 'Events', name: 'X01 Resupply Run', cat: 'portal', refs: ['x01-entrance'], desc: '15.12.2026 – 05.01.2027.' }
  ];

  D.mechanics = [
    { title: 'Gas', text: 'Nach etwa 30 Minuten zieht das Gas zu – rechtzeitig zur Exfil, zuletzt bleibt nur das Flugzeug.' },
    { title: 'Lobbys', text: 'Seit 02.12. gibt es umkämpfte (Contested) und neutrale Lobbys.' },
    { title: 'Schlüssel sichern', text: 'Schlüssel gehören in den Secure-Slot, dann gehen sie beim Tod nicht verloren.' },
    { title: 'Safes', text: 'Safes brauchen keinen Schlüssel: Interaktion halten. Bank-Tresore brauchen Batterie, Karte und Code.' },
    { title: 'Orange & Rot', text: 'Orange (legendär) kommt meist von Lieutenants, Rot (Ultra) aus Missionen, K9-Kernen oder Zufallsloot.' },
    { title: 'FOB', text: 'Händler, 3D-Drucker und Lager sind im FOB, nicht auf der Karte.' },
    { title: 'Zeitleiste', text: 'Release 23.10.2026, Season 1 mit X01 ab 06.11.2026.' }
  ];
})(window.DMZ_DATA);
