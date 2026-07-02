# 🛂 e-Passport NFC Reader

<div align="center">

```
 ██████╗  █████╗ ███████╗███████╗██████╗  ██████╗ ██████╗ ████████╗
 ██╔══██╗██╔══██╗██╔════╝██╔════╝██╔══██╗██╔═══██╗██╔══██╗╚══██╔══╝
 ██████╔╝███████║███████╗███████╗██████╔╝██║   ██║██████╔╝   ██║
 ██╔═══╝ ██╔══██║╚════██║╚════██║██╔═══╝ ██║   ██║██╔══██╗   ██║
 ██║     ██║  ██║███████║███████║██║     ╚██████╔╝██║  ██║   ██║
 ╚═╝     ╚═╝  ╚═╝╚══════╝╚══════╝╚═╝      ╚═════╝ ╚═╝  ╚═╝   ╚═╝
          N F C   R E A D E R   ·   I C A O   9 3 0 3
```

**An Android app that taps into an e-Passport's NFC chip, authenticates it cryptographically, and extracts identity data — entirely on-device.**

[![Get it on Google Play](http://www.tananaev.com/badges/google-play.svg)](https://play.google.com/store/apps/details?id=com.tananaev.passportreader)
[![Get it on F-Droid](http://www.tananaev.com/badges/f-droid.svg)](https://f-droid.org/packages/com.tananaev.passportreader)

![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-23-blue)
![Target SDK](https://img.shields.io/badge/targetSdk-36-blue)
![Kotlin](https://img.shields.io/badge/kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/license-Apache%202.0-green)
![No Network](https://img.shields.io/badge/network%20calls-zero-critical)

</div>

---

## 📖 Overview

Modern passports embed an RFID/NFC chip that stores the same data printed on the identity page — name, dates, photo — digitally signed by the issuing country. This app reads that chip directly with the phone's NFC radio, verifies the cryptographic signature chain, and never sends a single byte over the network.

| Capability | Detail |
|---|---|
| 🔡 Input | Manual entry **or** camera-based MRZ scan (ML Kit OCR) |
| 📡 Transport | ISO 7816-4 over NFC (`IsoDep`) |
| 🔐 Session security | **PACE** (preferred) with **BAC** fallback |
| 🧬 Chip data | DG1 (MRZ), DG2 (face photo), DG14 (CA keys), SOD (signatures) |
| ✅ Trust checks | Chip Authentication (EAC-CA) + Passive Authentication (PKI) |
| 💾 Output | JSON + face photo saved to `Downloads/` — nothing leaves the device |

---

## 🗺️ Architecture at a Glance

```mermaid
flowchart TB
    subgraph UI["📱 UI Layer"]
        MA["MainActivity\n(entry point)"]
        MRZ["MrzScannerActivity\nCameraX + ML Kit OCR"]
        RA["ResultActivity\ndisplay + export"]
    end

    subgraph CORE["⚙️ NFC Core — ReadTask (background thread)"]
        CAF["CardAccessFile\nPACE params"]
        SESS["PassportService\nBAC / PACE session"]
        JMRTD["JMRTD library\nDG1 · DG2 · DG14 · SOD parsing"]
    end

    subgraph TRUST["🔒 Trust Verification"]
        CA["doChipAuth()\nEAC-CA via DG14 key"]
        PA["doPassiveAuth()\nhash + signature + cert chain"]
        IMG["ImageUtil\nJPEG / JP2 / WSQ decode"]
    end

    MA -- "scan tap" --> MRZ
    MRZ -- "MRZ data" --> MA
    MA -- "NFC tag detected" --> CORE
    CAF --> SESS --> JMRTD
    JMRTD --> CA
    JMRTD --> PA
    JMRTD --> IMG
    CA --> RA
    PA --> RA
    IMG --> RA

    style UI fill:#1f2937,color:#fff
    style CORE fill:#0f4c81,color:#fff
    style TRUST fill:#5b2c6f,color:#fff
```

**Design notes:**
- NFC I/O runs on a background `AsyncTask` (`ReadTask`) so the UI thread never blocks on the chip.
- All passport cryptography (BAC/PACE/EAC-CA/PA) is delegated to **JMRTD**, backed by **BouncyCastle/Spongy Castle**.
- The `regular` and `google` build flavors differ only in a thin launcher subclass — every real code path lives in `MainActivity`.

---

## 🔄 Full Pipeline Flow

```mermaid
flowchart TD
    START(["🚀 App Launch"]) --> PREF["Load saved prefs\n(last passport #, DOB, expiry)"]
    PREF --> CHOICE{"How does the\nuser provide data?"}

    CHOICE -->|"⌨️ Manual entry"| TYPED["Passport #, DOB, expiry\ntyped directly"]
    CHOICE -->|"📷 Camera scan"| SCAN

    subgraph SCAN["MRZ Scanner"]
        direction TB
        CAP["CameraX captures frames"] --> OCR["ML Kit OCR\n(throttled ≤ 1 / 800ms)"]
        OCR --> FILTER["extractMrzLines()\nfilter lines containing '<'"]
        FILTER --> PARSE["parseMrz()\nslice fixed character positions"]
        PARSE --> CLEAN["cleanDigits()\nO→0, I→1, l→1"]
        CLEAN --> CONFIRM{"Same result in\n3 consecutive frames?"}
        CONFIRM -->|"no"| CAP
        CONFIRM -->|"yes ✅"| SCANNED["MrzData"]
    end

    TYPED --> TAP
    SCANNED --> TAP

    TAP(["📲 User taps phone\nto passport chip"]) --> DETECT["IsoDep tag detected\n→ onNewIntent()"]
    DETECT --> READTASK["ReadTask.doInBackground()"]

    READTASK --> CONNECT["IsoDep.connect()\nwrap in PassportService"]
    CONNECT --> CARDACCESS{"EF.CardAccess\npresent?"}

    CARDACCESS -->|"yes"| PACE["🔐 Try PACE\nECDH/DH keyed by MRZ data"]
    CARDACCESS -->|"no"| BAC
    PACE -->|"fails"| BAC["🔑 Fallback: BAC\n3DES session from Kseed = SHA1(MRZ)"]
    PACE -->|"success"| SECURECHANNEL
    BAC --> SECURECHANNEL(["🛡️ Secure channel established\n(KSenc / KSmac)"])

    SECURECHANNEL --> DG1["Read DG1 → MRZ text"]
    DG1 --> DG2["Read DG2 → face image"]
    DG2 --> SOD["Read EF.SOD → hashes + signature"]
    SOD --> DG14{"Read DG14?\n(optional)"}

    DG14 -->|"present"| CHIPAUTH["doChipAuth()\nEAC-CA: EC/RSA-DH with chip's\nstatic key vs terminal ephemeral key"]
    DG14 -->|"absent"| SKIP_CA["skip — chipAuth = false"]

    CHIPAUTH --> PASSIVEAUTH
    SKIP_CA --> PASSIVEAUTH

    subgraph PASSIVEAUTH["Passive Authentication"]
        direction TB
        HASH["Hash DG1 / DG2 / DG14\nwith SOD's declared algorithm"] --> CMP{"Hashes match\nSOD.dataGroupHashes?"}
        CMP -->|"no"| FAIL_PA["❌ passiveAuth = Failed"]
        CMP -->|"yes"| CHAIN["Validate cert chain\nagainst assets/masterList (ICAO PKD)"]
        CHAIN --> SIG{"SOD signature\nverifies?"}
        SIG -->|"no"| FAIL_PA
        SIG -->|"yes"| PASS_PA["✅ passiveAuth = Pass"]
    end

    FAIL_PA --> DECODE
    PASS_PA --> DECODE["ImageUtil.decodeImage()\nJPEG / JP2 / WSQ → Bitmap"]

    DECODE --> INTENT["Build Intent with\nall fields + bitmap"]
    INTENT --> RESULT(["📄 ResultActivity"])

    RESULT --> DISPLAY["Display fields, photo,\nauth pass/fail badges"]
    RESULT --> SAVE["Save to Downloads/\npassport_data.json + passport_photo.png"]

    DISPLAY --> DONE(["🏁 Done — 100% on-device"])
    SAVE --> DONE

    style START fill:#0f4c81,color:#fff
    style TAP fill:#0f4c81,color:#fff
    style SECURECHANNEL fill:#1e8449,color:#fff
    style RESULT fill:#5b2c6f,color:#fff
    style DONE fill:#1e8449,color:#fff
    style FAIL_PA fill:#922b21,color:#fff
    style PASS_PA fill:#1e8449,color:#fff
```

---

## 🤝 NFC Handshake Sequence (BAC / PACE + Chip Auth)

```mermaid
sequenceDiagram
    autonumber
    participant T as 📱 Terminal (app)
    participant C as 💳 Passport Chip

    T->>C: SELECT eMRTD application
    T->>C: Read EF.CardAccess

    alt PACE supported
        C-->>T: Encrypted nonce (keyed by MRZ password)
        T->>T: Derive key, decrypt nonce
        T<<->>C: Ephemeral ECDH/DH key exchange
        T<<->>C: Mutual authentication tokens
        Note over T,C: 🔐 Secure session (PACE)
    else PACE unavailable
        T->>C: GET CHALLENGE
        C-->>T: RND.IC
        T->>C: EXTERNAL AUTHENTICATE (Kenc/Kmac derived from MRZ)
        C-->>T: Encrypted response + session seed
        Note over T,C: 🔑 Secure session (BAC)
    end

    T->>C: READ BINARY — DG1, DG2, SOD, DG14
    C-->>T: Encrypted data groups

    opt DG14 present
        T->>C: Ephemeral public key (Chip Auth)
        C->>C: Z = privChip · pubTerminal
        T->>T: Z = privTerminal · pubChip
        Note over T,C: ✅ Chip Authentication (proves genuine chip)
    end

    T->>T: Hash DG1/DG2/DG14, compare to SOD
    T->>T: Validate cert chain against masterList
    T->>T: Verify SOD signature
    Note over T: ✅ Passive Authentication (proves data integrity)
```

---

## 🧬 NFC Passport Data Structure (ICAO 9303)

| File | Name | Content | Read by app |
|---|---|---|---|
| `EF.CardAccess` | Card Access File | PACE security parameters | ✅ |
| `DG1` | Data Group 1 | MRZ text — names, numbers, dates | ✅ |
| `DG2` | Data Group 2 | Face image (JPEG / JP2 / WSQ) | ✅ |
| `DG14` | Data Group 14 | Chip Authentication public keys | ⚙️ optional |
| `EF.SOD` | Security Object Document | SHA hashes + digital signature | ✅ |

<details>
<summary><strong>MRZ strip layout (TD3 format)</strong></summary>

```
Line 1 (44 chars):  P<GBRSMITH<<JOHN<<<<<<<<<<<<<<<<<<<<<<<<<<<<
Line 2 (44 chars):  1234567890GBR7512015M3101015<<<<<<<<<<<<<<06
                    ^-------^   ^-----^  ^-----^
                    Passport#   DOB      Expiry
```

</details>

---

## 📦 Build Variants

```mermaid
flowchart LR
    SRC["Shared source\nMainActivity + core logic"] --> REG["regular flavor\nRegularActivity\n(no ads/analytics)"]
    SRC --> GOOG["google flavor\nGoogleActivity\n(Ads + Firebase + In-App Review)"]
    REG --> FD["📦 F-Droid APK"]
    GOOG --> GP["📦 Google Play APK"]
```

```bash
./gradlew assembleRegularDebug     # F-Droid-style build, no third-party SDKs
./gradlew assembleGoogleRelease    # Play Store build, with Ads + Firebase
```

---

## 🚀 Getting Started

```bash
git clone <this-repo-url>
cd passport-reader-master

# Build & install the regular (no ads/analytics) debug variant
./gradlew :app:assembleRegularDebug
adb install app/build/outputs/apk/regular/debug/app-regular-debug.apk
```

> Requires an NFC-capable Android device (min SDK 23 / Android 6.0) and a physical e-Passport to test against — NFC cannot be emulated.

---

## 🗂️ Project Structure

```
passport-reader-master/
├── app/src/main/java/com/bhuvan/passportreader/
│   ├── MainApplication.kt      # Registers Spongy Castle crypto provider
│   ├── MainActivity.kt         # NFC session, BAC/PACE, chip/passive auth
│   ├── MrzScannerActivity.kt   # CameraX + ML Kit MRZ OCR
│   ├── ResultActivity.kt       # Display results, export JSON + photo
│   └── ImageUtil.kt            # JPEG / JP2 / WSQ → Bitmap decoding
├── app/src/main/assets/masterList   # ICAO PKD trusted CA certificates
├── app/src/google/  → GoogleActivity.kt   (Play flavor)
├── app/src/regular/ → RegularActivity.kt  (F-Droid flavor)
├── legacy/Passport.java         # Legacy reference, not built
├── DOCUMENTATION.md             # Full developer documentation
└── PRIVACY.md
```

---

## 🔐 Privacy & Security

- 🌐 **Zero network calls** — the app has no HTTP client; nothing is ever transmitted.
- 🧑‍💻 **100% on-device processing** — OCR, cryptography, and file export all run locally.
- 📂 **Output location** — `passport_data.json` and `passport_photo.png` are saved to the public Downloads folder via `MediaStore` and are readable by other apps.
- 🧾 See [`PRIVACY.md`](PRIVACY.md) and [`DOCUMENTATION.md`](DOCUMENTATION.md) for full detail.

---

## 📚 Third-Party Dependencies

| Library | Purpose | License |
|---|---|---|
| [JMRTD](https://jmrtd.org/) | BAC / PACE / EAC-CA / DG parsing | LGPL 3.0 |
| [SCUBA](https://github.com/tananaev/scuba) | Smart card utilities under JMRTD | LGPL 3.0 |
| Spongy Castle / BouncyCastle | Cryptography | Bouncy Castle License |
| [JNBIS](https://github.com/mhshams/jnbis) | WSQ image decoding | Apache 2.0 |
| ML Kit Text Recognition | On-device MRZ OCR | Apache 2.0 |
| Material DateTimepicker | Date picker UI | Apache 2.0 |

---

## 👤 Contacts

**Author:** Bhuvan Shrivastava

## 📄 License

```
Apache License, Version 2.0

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
