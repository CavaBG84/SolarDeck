# ☀️ SolarDeck 3.0

**Dashboard solare in tempo reale, 100% locale e senza cloud, per Android, Android TV e Fire TV Stick.**  
*Real-time, 100% local, cloud-free solar dashboard for Android, Android TV, and Fire TV Stick.*

[![GitHub Release](https://img.shields.io/badge/Release-3.0-brightgreen.svg)](https://github.com/CavaBG84/Huawei-SUN-TV/releases)
[![Total Downloads](https://img.shields.io/github/downloads/CavaBG84/Huawei-SUN-TV/total.svg?label=Total%20Downloads&color=blue)](https://github.com/CavaBG84/Huawei-SUN-TV/releases)
[![Release 3.0 Downloads](https://img.shields.io/github/downloads/CavaBG84/Huawei-SUN-TV/3.0.svg?label=3.0%20Downloads&color=informational)](https://github.com/CavaBG84/Huawei-SUN-TV/releases/tag/3.0)
[![Local Only](https://img.shields.io/badge/Architecture-100%25%20Local%20%2F%20No%20Cloud-blue.svg)](#)
[![Android](https://img.shields.io/badge/Android-4.4%2B%20%2F%20Modern-orange.svg)](#)
[![Telegram Support](https://img.shields.io/badge/Telegram-@SolarDeck%20Support-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/SolarDeck)

---

## 🇮🇹 Italiano

### 🚀 Novità della Release 3.0
* **Supporto completo Huawei EMMA, SmartGuard & Wallbox:** Integrazione nativa locale via Modbus TCP per gli impianti Huawei di nuova generazione con unità **EMMA**, modulo di backup **SmartGuard** (stato rete/off-grid e carichi protetti) e colonnina di ricarica **Huawei Wallbox (SCharger)** con potenza erogata e stato sessione in tempo reale.
* **Estensione Multi-Inverter (12 Brand Supportati):** Aggiunto il supporto nativo 100% locale per **Sungrow, SMA, SolarEdge, ZCS Azzurro, Enphase, Solis, GoodWe, Growatt, Solplanet e Viessmann**, che si affiancano a **Huawei** e **Fronius**.
* **Ottimizzazione Interfaccia e Compatibilità:** Migliorata la resa grafica dei flussi energetici su schermi TV e pannelli dedicati sempre accesi, mantenendo la doppia build APK per dispositivi moderni e Android legacy (KitKat 4.4.4).

### ✨ Caratteristiche Principali
* **Zero Cloud, Zero Abbonamenti:** Comunica direttamente con l'inverter o l'energy manager sulla rete locale (LAN/Wi-Fi). Nessun dato inviato a server esterni, nessun ritardo di aggiornamento da cloud.
* **Inverter & Sistemi Supportati:**
  * **Huawei FusionSolar:** SUN2000 (via Smart Dongle / Inverter Modbus TCP) e sistemi completi con **EMMA + SmartGuard + Wallbox**.
  * **Fronius:** Supporto locale tramite Fronius Solar API v1.
  * **Sungrow, SMA, SolarEdge, ZCS Azzurro, Enphase, Solis, GoodWe, Growatt, Solplanet, Viessmann:** Integrazione diretta su rete locale (Modbus TCP / API locali).
* **Gestione Carichi Automatica (Load Shedding):** Controllo diretto in LAN dei relè **Shelly** per distaccare automaticamente carichi non prioritari al superamento della soglia di prelievo da rete.
* **Allarmi Soglia Rete:** Avvisi visivi e acustici configurabili per evitare il distacco del contatore per supero potenza.
* **Resa Fotovoltaica Reale:** Calcolo giornaliero della produzione effettiva dell'impianto indipendentemente da autoconsumo, accumulo o immissione in rete.
* **Interfaccia Multilingua:** Selettore lingua integrato direttamente nelle impostazioni dell'app.

### 🔌 Porte e Unit/Slave ID Standard per Marchio
Tabella dei parametri di connessione predefiniti da impostare in SolarDeck in base al marchio dell'inverter o gateway (assicurarsi di aver prima abilitato il protocollo locale dall'app o interfaccia web installatore del dispositivo):

| Marchio | Protocollo | Porta Standard | Unit / Slave ID | Note di configurazione |
| :--- | :--- | :---: | :---: | :--- |
| **Huawei (SDongle / SUN2000)** | Modbus TCP | `502` *(alt. `6607`)* | `1` *(diretto `0`)* | Abilitare *Modbus-TCP (Unrestricted)* da app FusionSolar/SUN2000. |
| **Huawei (EMMA + SmartGuard)** | Modbus TCP | `502` | `0` *(inverter `1`–`3`)* | Abilitare *Modbus TCP* su EMMA (consigliato collegamento LAN). |
| **Fronius** | Solar API v1 (HTTP) | `80` | — *(N/A)* | Abilitare *Solar API* nell'interfaccia web locale dell'inverter. |
| **Sungrow** | Modbus TCP | `502` | `1` | Supportato tramite porta Ethernet integrata o dongle WiNet-S/S2. |
| **SMA** | Modbus TCP | `502` | `3` *(SunSpec `126`)* | Abilitare *Modbus TCP Server* tramite Sunny Explorer o WebUI. |
| **SolarEdge** | Modbus TCP | `1502` *(alt. `502`)* | `1` | Abilitare *Modbus TCP* da SetApp (porta di fabbrica `1502`). |
| **ZCS Azzurro** | Modbus TCP | `8899` / `502` | `1` *(Hub `254`)* | `8899` su adattatore ZSM-ETH-USB; `502` su Azzurro Hub / Power Magic. |
| **Enphase (IQ Gateway / Envoy)** | Local API (HTTPS/HTTP) | `443` / `80` | — *(N/A)* | Richiede token di accesso locale per firmware D7/D8+. |
| **Solis** | Modbus TCP | `502` | `1` | Tramite datalogger LAN/Wi-Fi S2-WL-ST (abilitare Modbus TCP). |
| **GoodWe** | Modbus TCP | `502` | `247` *(alt. `1`)* | Di fabbrica usa l'ID `247` (`0xF7`); richiede modulo LAN o Wi-Fi+LAN. |
| **Growatt** | Modbus TCP | `502` | `1` | Tramite datalogger ShineWiLan-X2 o ShineMaster4G-X. |
| **Solplanet** | Modbus TCP | `502` *(Ai-Logger `9999`)* | `1` *(Ai-Logger `239`)* | Porta `502` / ID `1` su modelli ibridi con Ethernet integrata. |
| **Viessmann (Vitocharge VX3)** | Modbus TCP | `502` | `1` | Abilitare l'interfaccia Modbus TCP locale tramite ViGuide. |

### 📦 Download & Installazione (APK)
Nella sezione [Releases](https://github.com/CavaBG84/SolarDeck/releases) sono disponibili due pacchetti distinti per garantire la massima compatibilità hardware:
1. **`SolarDeck-3.0-modern.apk`** — Per smartphone, tablet, box Android TV recenti e Amazon Fire TV Stick (Android 5.0+).
2. **`SolarDeck-3.0-kitkat.apk`** — Build dedicata per dispositivi legacy con **Android 4.4.4 KitKat** (es. Smart TV datate riutilizzate come monitor da parete sempre acceso).

#### 📺 Installazione rapida su Amazon Fire TV Stick (tramite app *Downloader*)
1. Abilita **Installa app sconosciute** per l'app *Downloader* in `Impostazioni > La mia Fire TV > Opzioni sviluppatore`.
2. Apri **Downloader** sulla Fire TV Stick e inserisci l'URL diretto dell'APK (oppure il codice numerico rapido):
* **Link diretto APK 3.0 (Modern):** `https://github.com/CavaBG84/SolarDeck/releases/download/v3.0/SolarDeck-3.0-modern.apk`
  * **Pagina Releases (selezionabile da telecomando):** `https://github.com/CavaBG84/SolarDeck/releases`
   * **Codice Downloader:** `6154611`

### ⚙️ Requisiti di Rete
* **Inverter / Energy Manager:** Il dispositivo Android su cui gira SolarDeck deve trovarsi sulla stessa sottorete LAN/Wi-Fi dell'inverter o del datalogger. Si consiglia di assegnare un **IP statico** (o prenotazione DHCP sul router) all'inverter.
* **Shelly (opzionale):** Indirizzo IP statico o riservato su router per i relè associati al distacco carichi.

---

## 🇬🇧 English

### 🚀 What's New in Release 3.0
* **Full Huawei EMMA, SmartGuard & Wallbox Support:** Native local Modbus TCP integration for next-gen Huawei setups equipped with **EMMA**, **SmartGuard** backup box (grid/off-grid status and protected loads), and **Huawei Wallbox (SCharger)** with real-time charging power and session status.
* **Expanded Multi-Inverter Support (12 Brands):** Added 100% local support for **Sungrow, SMA, SolarEdge, ZCS Azzurro, Enphase, Solis, GoodWe, Growatt, Solplanet, and Viessmann**, alongside **Huawei** and **Fronius**.
* **UI & Compatibility Enhancements:** Refined energy-flow layout for TVs and always-on wall displays, maintaining dual APK builds for modern Android and legacy Android 4.4.4 KitKat devices.

### ✨ Key Features
* **100% Local & Cloud-Free:** Talks directly to your inverter or energy manager over your local network (LAN/Wi-Fi). No external servers, no cloud polling delays.
* **Supported Inverters & Systems:**
  * **Huawei FusionSolar:** SUN2000 series (via Smart Dongle / Inverter Modbus TCP) and full setups with **EMMA + SmartGuard + Wallbox**.
  * **Fronius:** Local polling via Fronius Solar API v1.
  * **Sungrow, SMA, SolarEdge, ZCS Azzurro, Enphase, Solis, GoodWe, Growatt, Solplanet, Viessmann:** Direct local network integration (Modbus TCP / local APIs).
* **Automatic Load Shedding:** Direct local control of **Shelly** smart relays to automatically disconnect non-essential loads when grid import exceeds your configured threshold.
* **Grid Power Threshold Alerts:** Configurable visual and audio warnings to prevent utility meter tripping.
* **True PV Yield Tracking:** Tracks total daily roof solar generation regardless of self-consumption, battery charging, or grid export.
* **Multi-Language UI:** Built-in language selector inside the settings menu.

### 🔌 Default Ports & Unit/Slave IDs by Brand
Reference table of default connection parameters to select in SolarDeck (make sure local Modbus TCP / local API access is enabled first in your inverter or gateway installer settings):

| Brand | Protocol | Default Port | Unit / Slave ID | Setup Notes |
| :--- | :--- | :---: | :---: | :--- |
| **Huawei (SDongle / SUN2000)** | Modbus TCP | `502` *(alt. `6607`)* | `1` *(direct `0`)* | Enable *Modbus-TCP (Unrestricted)* in FusionSolar/SUN2000 app. |
| **Huawei (EMMA + SmartGuard)** | Modbus TCP | `502` | `0` *(inverters `1`–`3`)* | Enable *Modbus TCP* on EMMA (wired LAN connection recommended). |
| **Fronius** | Solar API v1 (HTTP) | `80` | — *(N/A)* | Enable *Solar API* in the inverter's local web interface. |
| **Sungrow** | Modbus TCP | `502` | `1` | Supported via built-in Ethernet or WiNet-S/S2 dongle. |
| **SMA** | Modbus TCP | `502` | `3` *(SunSpec `126`)* | Enable *Modbus TCP Server* via Sunny Explorer or WebUI. |
| **SolarEdge** | Modbus TCP | `1502` *(alt. `502`)* | `1` | Enable *Modbus TCP* in SetApp (factory default port is `1502`). |
| **ZCS Azzurro** | Modbus TCP | `8899` / `502` | `1` *(Hub `254`)* | `8899` on ZSM-ETH-USB adapter; `502` on Azzurro Hub / Power Magic. |
| **Enphase (IQ Gateway / Envoy)** | Local API (HTTPS/HTTP) | `443` / `80` | — *(N/A)* | Requires a local access token on D7/D8+ gateway firmware. |
| **Solis** | Modbus TCP | `502` | `1` | Via S2-WL-ST LAN/Wi-Fi logger (enable Modbus TCP). |
| **GoodWe** | Modbus TCP | `502` | `247` *(alt. `1`)* | Factory default ID is `247` (`0xF7`); requires LAN or Wi-Fi+LAN module. |
| **Growatt** | Modbus TCP | `502` | `1` | Via ShineWiLan-X2 or ShineMaster4G-X datalogger. |
| **Solplanet** | Modbus TCP | `502` *(Ai-Logger `9999`)* | `1` *(Ai-Logger `239`)* | Port `502` / ID `1` on hybrid inverters with built-in Ethernet. |
| **Viessmann (Vitocharge VX3)** | Modbus TCP | `502` | `1` | Enable local Modbus TCP interface via ViGuide. |

### 📦 Download & Installation (APK)
Two separate APK builds are available on the [Releases](https://github.com/CavaBG84/SolarDeck/releases) page:
1. **`SolarDeck-3.0-modern.apk`** — For modern Android smartphones, tablets, Android TV boxes, and Amazon Fire TV Stick (Android 5.0+).
2. **`SolarDeck-3.0-kitkat.apk`** — Dedicated build for legacy **Android 4.4.4 KitKat** devices repurposed as always-on local energy monitors.

#### 📺 Quick Install on Amazon Fire TV Stick (via *Downloader* app)
1. Enable **Install unknown apps** for the *Downloader* app under `Settings > My Fire TV > Developer Options`.
2. Open **Downloader** on your Fire TV Stick and enter the direct APK URL (or short numeric code):
   * **Direct APK 3.0 Link (Modern):** `https://github.com/CavaBG84/SolarDeck/releases/download/v3.0/SolarDeck-3.0-modern.apk`
   * **Releases Page (remote-friendly):** `https://github.com/CavaBG84/SolarDeck/releases`
   * **Downloader Code:** `6154611`

### ⚙️ Network Requirements
* **Inverter / Energy Manager:** The Android device running SolarDeck must be on the same local LAN/Wi-Fi subnet as the inverter or datalogger. Assigning a **static IP** (or DHCP reservation on your router) to the inverter is strongly recommended.
* **Shelly (optional):** Static or DHCP-reserved local IP addresses for load-shedding relays.

---

## 💬 Supporto Telegram / Telegram Support
Hai domande sulla configurazione o vuoi condividere feedback? Unisciti al canale/gruppo ufficiale Telegram:  
*Need setup help or want to share feedback? Join the official Telegram support channel:*

👉 **[@SolarDeck](https://t.me/SolarDeck)** (`https://t.me/SolarDeck`)

---

## ☕ Supporta il progetto / Support the Project
SolarDeck è completamente gratuito e open-source. Se ti è utile per monitorare il tuo impianto, puoi offrirmi un caffè:  
*SolarDeck is completely free and open-source. If it helps you monitor your solar setup, consider buying me a coffee:*

👉 **[paypal.me/cavalleridaniele](https://paypal.me/cavalleridaniele)**
---

## 📄 Licenza & Disclaimer / License & Disclaimer

**Italiano:**
Questo progetto è distribuito sotto licenza **MIT** – consulta il file [LICENSE](LICENSE) per i dettagli.
Copyright © 2026 **Daniele Cavalleri (CavaBG84)**.
*Tutti i marchi e i nomi di prodotti citati (Huawei, Fronius, Sungrow, SMA, SolarEdge, ZCS Azzurro, Enphase, Solis, GoodWe, Growatt, Solplanet, Viessmann, Shelly) appartengono ai rispettivi proprietari e sono utilizzati esclusivamente a scopo descrittivo di compatibilità. SolarDeck è un progetto indipendente e non è affiliato, sponsorizzato o approvato da alcuno dei produttori sopra indicati.*

**English:**
This project is licensed under the **MIT License** – see the [LICENSE](LICENSE) file for details.
Copyright © 2026 **Daniele Cavalleri (CavaBG84)**.
*All trademarks and product names mentioned (Huawei, Fronius, Sungrow, SMA, SolarEdge, ZCS Azzurro, Enphase, Solis, GoodWe, Growatt, Solplanet, Viessmann, Shelly) are the property of their respective owners and are used strictly for compatibility identification purposes. SolarDeck is an independent project and is not affiliated with, endorsed, or sponsored by any of the manufacturers listed above.*
