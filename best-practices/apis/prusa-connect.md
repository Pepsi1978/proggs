# Prusa Connect API (gelernt 18.12.2026, CAD-Skill 1.3)

- Token (Windows: generische Anmeldeinformation mit „PrusaAccount/tokens“ im Ziel, per CredEnumerate): PrusaSlicer-Anmeldung im macOS-Schlüsselbund, `security find-generic-password -s "PrusaSlicer/PrusaAccount/tokens" -w` → `access|refresh|exp|…`. Nie selbst erneuern (rotiert, loggt PrusaSlicer aus).
- REST `https://connect.prusa3d.com/app/printers` (Düse, high_flow, hardened, geladenes Material), Bearer-Token.
- Lager nur per GraphQL `https://connect-api.prusa3d.com/graphql` (`warehouse.materials`, `warehouse.items`, Org-ID aus `authorization.me.organizations`). Ohne User-Agent/Origin: 403 Cloudflare 1010.
- Fertige Umsetzung: `skills/cad-skill/scripts/lib/connect.mjs`. Nicht neu erkunden (Bundles laden kostete 60 s).
