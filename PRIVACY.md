# KlicLink Privacy Policy / Politika Zasebnosti

[English](#english) | [Slovenščina](#slovenščina)

---

## English

**Last Updated:** December 2026

KlicLink is designed with a **privacy-first, local-only architecture**. We believe your personal phone calls, SMS messages, and contact logs belong exclusively to you.

### 1. Data Collection & Transmission
* **Zero Cloud Servers:** KlicLink does not operate any backend cloud servers, databases, or analytics services.
* **Local Processing Only:** All call state monitoring, SMS handling, and communication occur strictly between your local Android device and your paired ESP32-C3 hardware.
* **Local Network Communication (Unencrypted):** Data is transmitted to your ESP32-C3 hardware over **local Bluetooth LE (BLE)** and **local Wi-Fi HTTP**. Please note that these local connections are **not encrypted**.
* **Call Logs & Contacts:** Call logs and phone numbers are read locally on your Android phone solely to transmit incoming call alerts and caller names to your ESP32-C3 hardware over the local network. They are never uploaded to the cloud, stored externally, or shared with third parties.

### 2. Android Permissions Required & Purpose
KlicLink requests the following permissions to provide its core features:
* `READ_PHONE_STATE` (`READ_PHONE_STATE`): To detect incoming call states (ringing, active, idle) in real-time.
* `READ_CALL_LOG` (`READ_CALL_LOG`): To read recent call history and display missed or incoming calls.
* `READ_CONTACTS` (`READ_CONTACTS`): To match phone numbers with your local contact book to display caller names.
* `CALL_PHONE` (`CALL_PHONE`): To initiate outgoing phone calls when triggered from the ESP32 device or web interface.
* `ANSWER_PHONE_CALLS` (`ANSWER_PHONE_CALLS`): To allow hanging up or managing calls directly from the bridge.
* `READ_SMS` & `RECEIVE_SMS` (`READ_SMS`, `RECEIVE_SMS`): To intercept incoming text messages for SMS forwarding features.
* `SEND_SMS` (`SEND_SMS`): To transmit SMS messages from your SIM card to the number you configure. **Note:** SMS forwarding sends an SMS message using your mobile carrier SIM to the number you configure, so mobile carrier charges may apply depending on your phone plan.

### 3. Third-Party Services
KlicLink integrates with no third-party SDKs, advertisers, or tracking networks. Optional donations via PayPal take place entirely on PayPal's secure external website.

---

## Slovenščina

**Zadnja posodobitev:** December 2026

KlicLink je zasnovan z **arhitekturo v ospredju zasebnosti in lokalnega delovanja**. Verjamemo, da vaši osebni telefonski klici, SMS sporočila in stiki pripadajo izključno vam.

### 1. Zbiranje in Prenos Podatkov
* **Brez Oblačnih Strežnikov:** KlicLink ne upravlja nobenih zalednih oblakov, podatkovnih baz ali analitičnih storitev.
* **Izključno Lokalno Delovanje:** Vse spremljanje statusa klicev, obdelava SMS sporočil in komunikacija potekajo izključno med vašo lokalno napravo Android in povezano strojno opremo ESP32-C3.
* **Komunikacija v Lokalnem Omrežju (Nešifrirano):** Podatki se na vašo napravo ESP32-C3 prenašajo preko **lokalnega Bluetooth LE (BLE)** in **lokalnega Wi-Fi HTTP**. Upoštevajte, da te lokalne povezave **niso šifrirane**.
* **Dnevniki Klicev in Stiki:** Dnevniki klicev in telefonske številke se berejo lokalno na vašem telefonu izključno za prenos obvestil o klicih in imen klicateljev na vašo napravo ESP32-C3 prek lokalnega omrežja. Podatki se nikoli ne nalagajo v oblak ali delijo s tretjimi osebami.

### 2. Zahtevana Dovoljenja v Androidu in Njihov Namen
Aplikacija KlicLink zahteva naslednja dovoljenja za zagotavljanje njenih osnovnih funkcij:
* `READ_PHONE_STATE` (`READ_PHONE_STATE`): Za zaznavanje stanja dohodnih klicev (zvonjenje, aktiven, mirovanje) v realnem času.
* `READ_CALL_LOG` (`READ_CALL_LOG`): Za branje nedavne zgodovine klicev in prikaz neodmrnjenih ali dohodnih klicev.
* `READ_CONTACTS` (`READ_CONTACTS`): Za ujemanje telefonskih številk z vašim lokalnim imenikom za prikaz imena klicatelja.
* `CALL_PHONE` (`CALL_PHONE`): Za sprožitev odhodnih klicev, ko to ukazete preko naprave ESP32 ali spletnega vmesnika.
* `ANSWER_PHONE_CALLS` (`ANSWER_PHONE_CALLS`): Za omogočanje prekinitve ali upravljanja klicev neposredno prek mostu.
* `READ_SMS` & `RECEIVE_SMS` (`READ_SMS`, `RECEIVE_SMS`): Za zaznavanje prejetih besedilnih sporočil za funkcije posredovanja SMS.
* `SEND_SMS` (`SEND_SMS`): Za pošiljanje SMS sporočil iz vaše SIM kartice na številko, ki jo sami nastavite. **Opomba:** Posredovanje SMS sporočil pošilja SMS preko vaše mobilne SIM kartice na nastavljeno številko, zato se lahko glede na vaš mobilni paket obračunajo stroški operaterja.

### 3. Storitve Tretjih Oseb
KlicLink ne vključuje nobenih oglasnih ali sledilnih SDK-jev tretjih oseb. Morebitne donacije preko PayPal potekajo izključno na varnem zunanjem spletnem mestu PayPal.
