# Play Console – podklady pre lech-map (`online.virivky.amap`)

## 1. Hlavný záznam v obchode (Rast → Prezentácia v obchode → Hlavný záznam v obchode)

| Pole | Hodnota | Limit |
|------|---------|-------|
| Názov aplikácie | `lech-map` | 8 / 30 |
| Krátky popis | `Navigácia s pruhmi, dopravou a mapou bez internetu, aj v Android Auto` | 69 / 80 |
| Úplný popis | text nižšie | 333 / 4000 |
| Ikona aplikácie | `store/icon-512.png` (512×512, 32-bit PNG s alfa kanálom) | max 1 MB |
| Hlavná grafika | `store/feature-1024x500.png` (1024×500, 24-bit PNG bez alfa kanála) | max 15 MB |
| Snímky telefónu | 2–8 snímok, pomer najviac 2:1 → `python3 store/crop_screenshots.py …` | – |

Úplný popis:

```
lech-map je navigácia do auta aj na chôdzu.
• trasa v pravom pruhu a zobrazenie pruhov pred križovatkou
• doprava a uzávierky naživo
• všetky čerpacie stanice na mape
• letecká mapa a reliéf
• mapa bez internetu – trasa aj celé kraje Slovenska
• chôdza s kompasom
• funguje v Android Auto
Mapové údaje © prispievatelia OpenStreetMap.
```

Potom **Uložiť**.

## 2. Nastavenia obchodu (Rast → Prezentácia v obchode → Nastavenia obchodu)

- Typ: Aplikácia, kategória: **Mapy a navigácia**
- Kontaktný e-mail: povinný (zobrazí sa verejne v obchode)

## 3. Obsah aplikácie – NÁVRH, vyplniť až po schválení

### Zásady ochrany súkromia
Verejná URL so stránkou z `PRIVACY.md` (repozitár je súkromný, odkaz na GitHub nestačí).

### Prístup k aplikácii
- **Všetky funkcie sú dostupné bez osobitného prístupu.**
- Prihlásenie ani účet nie sú potrebné. Kľúč TomTom je voliteľný (živá doprava), bez neho apka funguje.

### Reklamy
- **Nie, aplikácia neobsahuje reklamy.**

### Hodnotenie obsahu (dotazník IARC)
- Kategória: **Všetky ostatné typy aplikácií**
- Násilie, strach, sexualita, hazard, vulgárne výrazy, drogy, alkohol, tabak, hrubý humor: **Nie**
- Používatelia medzi sebou komunikujú alebo si posielajú obsah: **Nie**
- Zdieľa aktuálnu polohu s inými používateľmi: **Áno** (zdieľanie príchodu pošle odkaz s polohou
  cez SMS/WhatsApp; len pridá štítok „Zdieľa polohu“, vekové hodnotenie sa nemení)
- Nákup digitálneho tovaru: **Nie**
- Neobmedzený prístup na internet (prehliadač, vyhľadávač webu): **Nie**
- Očakávané hodnotenie: PEGI 3 / pre všetkých

### Cieľové publikum a obsah
- Vekové skupiny: **18 a viac**
- Môže aplikácia neúmyselne lákať deti: **Nie**

### Bezpečnosť údajov
- Zhromažďuje alebo zdieľa aplikácia požadované typy údajov: **Áno**
- Všetky údaje sú šifrované pri prenose: **Áno** (všetky adresy sú HTTPS)
- Účty: **Aplikácia neumožňuje vytvoriť účet**
- Spôsob, ako požiadať o odstránenie údajov: **Nie** (aplikácia nemá server, nič neukladá mimo telefónu)

| Typ údajov | Zhromažďované | Zdieľané | Dočasné spracovanie | Povinné? | Účel |
|------------|---------------|----------|---------------------|----------|------|
| Poloha → Presná poloha | Áno | Nie | Nie | Povinné | Funkčnosť aplikácie |
| Poloha → Približná poloha | Áno | Nie | Nie | Povinné | Funkčnosť aplikácie |
| Aktivita v aplikácii → História vyhľadávania v aplikácii | Áno | Nie | Nie | Voliteľné | Funkčnosť aplikácie |

Prečo „Zdieľané: Nie“: súradnice a hľadaný text idú len službám, ktoré vypočítajú trasu, nájdu miesto,
premávku alebo počasie (TomTom, OSRM, Nominatim, Photon, Overpass, Open-Meteo, mapové dlaždice).
Google to považuje za poskytovateľov služieb, resp. za prenos, ktorý spustil používateľ.
„Dočasné spracovanie: Nie“ je opatrná odpoveď, lebo tieto služby si môžu viesť vlastné záznamy.

Nedeklaruje sa: zvuk (hlas rozpozná systémová služba, apka dostane len text), kontakty, správy,
identifikátory zariadenia, diagnostika (apka nemá analytiku ani hlásenie pádov).

### Ďalšie vyhlásenia, ak ich Console zobrazí
- Reklamné ID: **Nie** (apka ho nepoužíva, v manifeste nie je `AD_ID`)
- Vládna aplikácia: **Nie**
- Finančné funkcie: **Aplikácia neposkytuje finančné funkcie**
- Zdravie: **Aplikácia nemá zdravotné funkcie**
- Spravodajská aplikácia: **Nie**
- Oprávnenia pre služby v popredí: typ **Poloha → Navigácia** (navigácia odbočka po odbočke so zhasnutým
  displejom). Console môže pýtať odkaz na krátke video (napr. nezaradené video na YouTube).
