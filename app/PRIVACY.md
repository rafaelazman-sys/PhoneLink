# KlicLink Privacy Policy / Politika Zasebnosti

[English](#english) | [Slovenščina](#slovenščina)

---

## English

**Last Updated:** December 2026

KlicLink is designed from the ground up with a **privacy-first, local-only architecture**. We believe your personal phone calls, SMS messages, and contact logs belong exclusively to you.

### 1. Data Collection & Storage
* **Zero Cloud Servers:** KlicLink does not operate any backend cloud servers, databases, or analytics services.
* **Local Processing Only:** All call state monitoring, SMS forwarding triggers, and Bluetooth/Wi-Fi communication happen strictly on your local Android device and your paired ESP32-C3 hardware.
* **Call Logs & Contacts:** Call logs and phone numbers are read locally on your Android phone solely to transmit incoming call alerts and caller names to your ESP32-C3 hardware over an encrypted or local connection. They are never uploaded, stored externally, or shared with third parties.

### 2. Permissions Required
The Android application requests only the minimum necessary permissions required for its core functionality:
* **Phone State & Call Log:** To detect incoming, ringing, and active calls in real-time.
* **Contacts:** To resolve phone numbers to contact names locally on your device.
* **SMS:** To forward incoming text message notifications to the ESP32-C3 when enabled.
* **Bluetooth / Wi-Fi / Location (BLE Scan):** To communicate locally with your ESP32-C3 hardware device.

### 3. Third-Party Services
KlicLink integrates with no third-party SDKs, advertisers, or tracking networks. Optional donations via PayPal take place entirely on PayPal's secure external website.

---

## Slovenščina

**Zadnja posodobitev:** December 2026

KlicLink je zasnovan izključno z **arhitekturo v ospredju zasebnosti in lokalnega delovanja**. Verjamemo, da vaši osebni telefonski klici, SMS sporočila in stiki pripadajo izključno vam.

### 1. Zbiranje in Hramba Podatkov
* **Brez Oblačnih Strežnikov:** KlicLink ne upravlja nobenih zalednih oblakov, podatkovnih baz ali analitičnih storitev.
* **Izključno Lokalno Delovanje:** Vse spremljanje statusa klicev, posredovanje SMS sporočil in komunikacija potekajo izključno na vaši lokalni napravi Android in povezani strojni opremi ESP32-C3.
* **Dnevniki Klicev in Stiki:** Dnevniki klicev in telefonske številke se berejo lokalno na vašem telefonu izključno za prikaz obvestil o klicih na vaši napravi ESP32-C3 preko lokalne povezave. Podatki se nikoli ne nalagajo v oblak ali delijo s tretjimi osebami.

### 2. Zahtevana Dovoljenja
Aplikacija za Android zahteva samo nujno potrebna dovoljenja za delovanje:
* **Stanje telefona in dnevnik klicev:** Za zaznavanje dohodnih klicev in zvonjenja v realnem času.
* **Stiki:** Za lokalno razreševanje imena klicatelja na napravi.
* **SMS:** Za posredovanje obvestil o prejetih SMS sporočilih na ESP32-C3 (po želji).
* **Bluetooth / Wi-Fi / Lokacija (BLE Scan):** Za lokalno povezavo z vašo strojno opremo ESP32-C3.

### 3. Storitve Tretjih Oseb
KlicLink ne vključuje nobenih oglasnih ali sledilnih SDK-jev tretjih oseb. Morebitne donacije preko PayPal potekajo izključno na varnem zunanjem spletnem mestu PayPal.
