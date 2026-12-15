<!-- AUTO-COPIED from app/README.md by scripts/postsync-fix.sh - delete this line to write your own README -->
# KlicLink: ESP32-C3 & Android Call/SMS Bridge

KlicLink (repository name: PhoneLink) connects your Android phone to an ESP32-C3 for real-time call and SMS notifications, with BLE/Wi-Fi and USB Web Serial support.

🌐 **Website:** https://rafaelazman-sys.github.io/PhoneLink/


[English](#english) | [Slovenščina](#slovenščina) | [Deutsch](#deutsch) | [Hrvatski](#hrvatski)

---

## English

### Overview & Key Features
**KlicLink** is a privacy-first, open-source hardware and Android bridge that connects your smartphone to an ESP32-C3 microcontroller via Bluetooth Low Energy (BLE), Wi-Fi, or USB Serial. It displays incoming calls, caller ID, ringing alerts, and missed calls on an external OLED screen or web dashboard, enables one-touch callbacks/hang-ups, and forwards SMS notifications.

* **Real-Time Ringing Alert & Dynamic Controls:** Instantaneous ring notification (`state: ringing`) with animated notification badges. All call/hang-up buttons dynamically toggle between "Call" and "Hang up" (`✕ Prekini`).
* **Wi-Fi & USB Web Serial Offline Mode:** Access the ESP32-C3 built-in web dashboard via Wi-Fi (`kliclink.local` or IP) or directly via USB Web Serial (`115200` baud USB CDC) without requiring Wi-Fi.
* **Onboard Status LED (`GPIO 8`):** Non-blocking status indicator (fast blink = connecting/scanning, solid ON = link disconnected, heartbeat flash every 15s = healthy).
* **Always-Awake / No-Sleep Mode:** Prevents ESP32 modem sleep and Android background throttling for instantaneous responsiveness.
* **100% Local & Private:** Zero cloud servers, zero external telemetry. All logs stay on your device and ESP32.
* **Multilingual:** Full 4-language support (**EN, SL, DE, HR**).

### Hardware Requirements
* **Microcontroller:** ESP32-C3 SuperMini (or ESP32-C3 DevKit).
* **Optional Display:** 0.42" I2C OLED (SSD1306, 72x40) connected to GPIO 4 (SDA) and GPIO 5 (SCL).
* **Status LED:** Onboard blue LED on GPIO 8 (active LOW by default).

#### GPIO Pinout Table
| Function | ESP32-C3 Pin | Notes |
| :--- | :--- | :--- |
| Status LED | GPIO 8 | Active LOW onboard LED |
| OLED SDA | GPIO 4 | Optional 0.42" SSD1306 |
| OLED SCL | GPIO 5 | Optional 0.42" SSD1306 |
| USB CDC | USB-C / GPIO 18/19 | Serial console & USB Web Serial mode |

### Installation Guide
#### Option A: 1-Click Web Flasher (Browser)
Connect your ESP32-C3 via USB, open our [GitHub Pages Flasher](https://rafaelazman-sys.github.io/PhoneLink/), select **KlicLink v3.0**, and click **Install**.

#### Option B: Arduino IDE
1. Install ESP32 board package (`2.0.14+` or `3.x`).
2. Select board: **ESP32C3 Dev Module** (Partition Scheme: *Default 4MB with SPIFFS*).
3. Open `esp32_c3_kliclink.ino`, select your port, and upload.

#### Android App Installation
1. Install `KlicLink.apk` on your Android phone (Android 8.0+).
2. Grant required permissions (Call Log, Phone State, Contacts, Notifications, Battery Optimization exemption for Always-Awake).
3. Connect to your ESP32 via BLE in the app settings.

### LED Status Legend
* **Fast Blink (120ms ON/OFF):** Connecting to Wi-Fi / scanning networks.
* **Solid ON:** BLE or Wi-Fi link dropped / offline.
* **Heartbeat Flash (80ms ON every 15s):** All connections healthy (BLE + Wi-Fi / USB active).

### Support Development / Buy Me a Coffee
If KlicLink has been useful to you, consider supporting further open-source development:

[![PayPal Donate](https://img.shields.io/badge/Donate-PayPal-blue.svg?logo=paypal)](https://paypal.me/rafaelazman)

---

## Slovenščina

### Pregled in Ključne Funkcije
**KlicLink** je odprtokodni sistem in most med pametnim telefonom Android in mikrokontrolerjem ESP32-C3 preko Bluetooth LE, Wi-Fi ali USB serijske povezave. Prikazuje dohodne klice, klicatelja, zvonjenje in neodmrnjene klice na OLED zaslonu ali spletni nadzorni plošči ter omogoča klicanje in prekinjanje klicev z enim dotikom.

* **Takojšnje Opozorilo o Zvonjenju:** Prikaz stanja zvonjenja in dinamični gumbi za klic ali prekinitev (`✕ Prekini`).
* **Wi-Fi in USB Spletni Vmesnik (Brez Wi-Fi omrežja):** Dostop preko brskalnika prek Wi-Fi ali neposredno preko USB kabla (Web Serial API pri `115200` baudih).
* **Vgrajena LED Dioda (`GPIO 8`):** Stanje povezave (hitro utripanje = povezovanje, stalno sveti = prekinjeno, utrip vsakih 15s = deluje).
* **Način Brez Spanja (No-Sleep):** Zagotavlja nemoteno odzivnost naprave ESP32-C3 in ozadja aplikacije Android.
* **100% Zasebno:** Brez oblačnih strežnikov; vsi podatki ostanejo izključno na vaši napravi.
* **Večjezičnost:** Celotna podpora za **slovenščino, angleščino, nemščino in hrvaščino**.

### Strojna Oprema
* **Mikrokontroler:** ESP32-C3 SuperMini.
* **Zaslon (opcijsko):** 0.42" I2C OLED (SSD1306, 72x40) na GPIO 4 (SDA) in GPIO 5 (SCL).
* **LED Status:** Vgrajena modra LED na GPIO 8.

#### Tabela Pinov (GPIO Pinout)
| Funkcija | ESP32-C3 Pin | Opombe |
| :--- | :--- | :--- |
| Status LED | GPIO 8 | Aktivno nizko (Active LOW) |
| OLED SDA | GPIO 4 | Opcijski OLED zaslon |
| OLED SCL | GPIO 5 | Opcijski OLED zaslon |
| USB CDC | USB-C | Serijska konzola in USB Web Serial |

### Navodila za Namestitev
#### Možnost A: 1-Klik Namestitev preko Spletnega Brskalnika
Povežite ESP32-C3 preko USB, odprite našo [GitHub Pages stran](https://rafaelazman-sys.github.io/PhoneLink/), izberite vdelano programsko opremo in kliknite **Install**.

#### Možnost B: Arduino IDE
1. Namestite ESP32 paket v Arduino IDE.
2. Izberite tablico **ESP32C3 Dev Module** (Partition Scheme: *Default 4MB with SPIFFS*).
3. Odprite `esp32_c3_kliclink.ino` in naložite na napravo.

#### Namestitev Aplikacije za Android
1. Namestite `KlicLink.apk` na telefon.
2. Dovolite potrebna dovoljenja (dnevnik klicov, stanje telefona, obvestila, izenačitev optimizacije baterije).
3. V nastavitvah aplikacije povežite svojo ESP32 napravo preko BLE.

### Legenda Stanja LED
* **Hitro utripanje (120ms):** Povezovanje z Wi-Fi.
* **Stalno sveti:** Povezava preklicana / brez povezave.
* **Utrip vsakih 15s:** Vse povezave delujejo brezhibno.

### Podprite Razvoj
Če vam KlicLink olajšuje vsakdan, lahko podprete nadaljnji razvoj:

[![PayPal Donate](https://img.shields.io/badge/Donate-PayPal-blue.svg?logo=paypal)](https://paypal.me/rafaelazman)

---

## Deutsch

### Überblick & Hauptfunktionen
**KlicLink** ist eine datenschutzfreundliche Open-Source-Hardware- und Android-Brücke, die Ihr Smartphone über Bluetooth LE (BLE), WLAN oder USB-Seriell mit einem ESP32-C3-Mikrocontroller verbindet. Sie zeigt Anrufe, Anrufer-IDs und Benachrichtigungen auf einem OLED-Bildschirm oder Web-Dashboard an.

* **Echtzeit-Klingelstatus & Dynamische Tasten:** Sofortige Erkennung eingehender Anrufe und dynamisches Umschalten aller Tasten auf "Auflegen" (`✕ Prekini`).
* **WLAN & USB Web Serial (Offline-Modus):** Zugriff auf das Web-Dashboard über WLAN oder direkt per USB-Kabel im Browser (`115200` Baud).
* **Onboard-Status-LED (`GPIO 8`):** Schnelles Blinken (Verbindung läuft), Dauerlicht (Verbindung getrennt), Herzschlagblinken alle 15s (verbunden).
* **Immer-Wach-Modus (No-Sleep):** Verhindert den Ruhezustand des ESP32 und sorgt für sofortige Reaktionsfähigkeit.
* **100% Lokal & Privat:** Keine Cloud-Server, keine Telemetrie. Alle Anrufprotokolle bleiben auf Ihrem Gerät.
* **Mehrsprachig:** Volle Unterstützung für **EN, SL, DE, HR**.

### Hardware-Anforderungen
* **Mikrocontroller:** ESP32-C3 SuperMini.
* **Display (optional):** 0.42" I2C OLED (SSD1306, 72x40) an GPIO 4 (SDA) & GPIO 5 (SCL).
* **Status-LED:** Interne blaue LED an GPIO 8.

### Installationsanleitung
#### Option A: 1-Klick Web-Flasher (Browser)
ESP32-C3 per USB anschließen, unsere [GitHub Pages](https://rafaelazman-sys.github.io/PhoneLink/) öffnen und auf **Install** klicken.

#### Option B: Arduino IDE
1. ESP32-Board-Paket installieren.
2. Board **ESP32C3 Dev Module** auswählen.
3. `esp32_c3_kliclink.ino` kompilieren und flashen.

#### Android App Installation
1. `KlicLink.apk` installieren und Berechtigungen erteilen.
2. In den App-Einstellungen mit dem ESP32 koppeln.

### LED-Statuslegende
* **Schnelles Blinken:** Verbindungsaufbau / WLAN-Suche.
* **Dauerlicht:** Verbindung getrennt / Offline.
* **Herzschlag (alle 15s):** Verbindung stabil.

### Entwicklung Unterstützen
Wenn Ihnen KlicLink gefällt, unterstützen Sie uns gerne per Spende:

[![PayPal Donate](https://img.shields.io/badge/Donate-PayPal-blue.svg?logo=paypal)](https://paypal.me/rafaelazman)

---

## Hrvatski

### Pregled i Ključne Značajke
**KlicLink** je open-source hardverski i Android sustav koji povezuje vaš pametni telefon s ESP32-C3 mikroračunalom putem Bluetooth LE, Wi-Fi ili USB serijske veze. Prikazuje dolazne pozive, zvonjenje i propuštene pozive na OLED zaslonu ili web sučelju.

* **Praćenje Zvonjenja u Stvarnom Vremenu:** Prikaz ikone zvonjenja i dinamički gumbi za poziv ili prekid (`✕ Prekini`).
* **Wi-Fi i USB Web Serial Izvanmrežni Način:** Pristup web sučelju preko Wi-Fi mreže ili direktno putem USB kabela bez potrebe za internetom.
* **Ugrađena Statusna LED Dioda (`GPIO 8`):** Brzo treperenje (povezivanje), stalno uključeno (prekinuto), puls svakih 15s (stabilna veza).
* **Način rada bez spavanja (No-Sleep):** Trenutna reakcija uređaja bez kašnjenja.
* **100% Privatno i Lokalno:** Nema oblaka (cloud), svi podaci ostaju na vašem telefonu i ESP32 uređaju.
* **Višejezičnost:** Potpuna podrška za **engleski, slovenski, njemački i hrvatski jezik**.

### Hardverski Zahtjevi
* **Mikrokontroler:** ESP32-C3 SuperMini.
* **Zaslon (opcionalno):** 0.42" I2C OLED (SSD1306, 72x40) na GPIO 4 (SDA) og GPIO 5 (SCL).
* **Statusna LED:** Ugrađena plava LED dioda na GPIO 8.

### Vodič za Instalaciju
#### Opcija A: 1-Klik Web Flešer (Preglednik)
Spojite ESP32-C3 putem USB-a, otvorite našu [GitHub Pages stranicu](https://rafaelazman-sys.github.io/PhoneLink/) i kliknite **Install**.

#### Opcija B: Arduino IDE
1. Instalirajte ESP32 paket u Arduino IDE.
2. Odaberite pločicu **ESP32C3 Dev Module**.
3. Otvorite `esp32_c3_kliclink.ino` i učitajte na uređaj.

#### Instalacija Android Aplikacije
1. Instalirajte `KlicLink.apk` i odobrite potrebna dozvoljenja.
2. U postavkama aplikacije povežite se s ESP32 uređajem preko BLE-a.

### Legenda Statusnih LED Signala
* **Brzo treperenje:** Povezivanje na Wi-Fi.
* **Stalno uključeno:** Veza prekinuta / izvan mreže.
* **Puls svake 15s:** Sve veze su uredne i stabilne.

### Podržite Razvoj
Ako vam KlicLink koristi, slobodno podržite daljnji razvoj donacijom:

[![PayPal Donate](https://img.shields.io/badge/Donate-PayPal-blue.svg?logo=paypal)](https://paypal.me/rafaelazman)
👤 **Author:** [azman.art](https://www.azman.art)
