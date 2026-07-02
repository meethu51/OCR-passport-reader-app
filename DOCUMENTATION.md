# e-Passport NFC Reader — Developer Documentation

**Project:** e-Passport NFC Reader  
**Author:** Bhuvan Shrivastava  
**License:** Apache 2.0  
**Version:** 3.3 (Build 22)  
**Platform:** Android (min SDK 23 / Android 6.0, target SDK 36 / Android 15)  

---

## Table of Contents

1. [Project Overview](#1-project-overview)
2. [Architecture Overview](#2-architecture-overview)
3. [File & Directory Structure](#3-file--directory-structure)
4. [Source Files Explained](#4-source-files-explained)
   - 4.1 [MainApplication.kt](#41-mainapplicationkt)
   - 4.2 [MainActivity.kt](#42-mainactivitykt)
   - 4.3 [MrzScannerActivity.kt](#43-mrzscanneractivitykt)
   - 4.4 [ResultActivity.kt](#44-resultactivitykt)
   - 4.5 [ImageUtil.kt](#45-imageutilkt)
   - 4.6 [GoogleActivity.kt & RegularActivity.kt](#46-googleactivitykt--regularactivitykt)
5. [Mathematical Equations & Algorithms](#5-mathematical-equations--algorithms)
   - 5.1 [BAC Key Derivation](#51-bac-basic-access-control-key-derivation)
   - 5.2 [PACE Protocol](#52-pace-password-authenticated-connection-establishment)
   - 5.3 [Passive Authentication](#53-passive-authentication)
   - 5.4 [Chip Authentication (EAC-CA)](#54-chip-authentication-eac-ca)
   - 5.5 [Date Format Conversion](#55-date-format-conversion)
   - 5.6 [OCR Character Correction](#56-ocr-character-correction)
   - 5.7 [WSQ to RGB Bitmap Conversion](#57-wsq-to-rgb-bitmap-conversion)
6. [NFC Passport Data Structure](#6-nfc-passport-data-structure)
7. [Data Flow Walkthrough](#7-data-flow-walkthrough)
8. [Build Variants](#8-build-variants)
9. [Dependencies](#9-dependencies)
10. [Permissions & Hardware Requirements](#10-permissions--hardware-requirements)
11. [Output Files](#11-output-files)
12. [Privacy & Security Policy](#12-privacy--security-policy)
13. [How to Make Changes](#13-how-to-make-changes)
    - 13.1 [Adding a new passport data field](#131-adding-a-new-passport-data-field)
    - 13.2 [Changing authentication behaviour](#132-changing-authentication-behaviour)
    - 13.3 [Adding a new image format](#133-adding-a-new-image-format)
    - 13.4 [Modifying the date cutoff logic](#134-modifying-the-date-cutoff-logic)
    - 13.5 [Adding a new build variant](#135-adding-a-new-build-variant)
    - 13.6 [Updating the master CA certificate list](#136-updating-the-master-ca-certificate-list)
    - 13.7 [Updating dependencies](#137-updating-dependencies)

---

## 1. Project Overview

This is an **Android application** that reads electronic passports (e-Passports) over NFC (Near Field Communication). Modern passports contain an embedded NFC chip that stores the same data as is printed on the passport's identity page, digitally signed by the issuing country's certificate authority.

**What the app does:**

1. Accepts the user's passport credentials (passport number, date of birth, expiry date) either typed manually or scanned from the Machine-Readable Zone (MRZ) strip using the device camera.
2. Connects to the passport chip over NFC.
3. Negotiates a secure, encrypted session using either **PACE** or **BAC**.
4. Reads the chip's data groups: MRZ text (DG1), face photo (DG2), security keys (DG14), and the cryptographic signature file (SOD).
5. Optionally performs **Chip Authentication** (proves the chip is genuine) and **Passive Authentication** (proves the data hasn't been tampered with).
6. Displays the extracted data and saves a JSON export and face image to the device's Downloads folder.

All processing happens entirely on-device — no data is ever sent to any server.

---

## 2. Architecture Overview

```
┌──────────────────────────────────────────────────────────────────┐
│                          User Interface                          │
│                                                                  │
│  MainActivity ──────────────────────────────── ResultActivity    │
│       │                                              ▲           │
│       │  launches                        intent with │           │
│       ▼                                  all data    │           │
│  MrzScannerActivity                                  │           │
│  (camera + ML Kit OCR)                               │           │
└────────────────────────────────────────────────────────────────┘
                               │
                         NFC tag tap
                               │
                        ReadTask (async)
                               │
            ┌──────────────────┼─────────────────────┐
            ▼                  ▼                      ▼
      CardAccessFile      PassportService         JMRTD library
      (PACE params)       BAC / PACE session      DG1, DG2, DG14,
                          management              SOD file parsing
                               │
            ┌──────────────────┼─────────────────────┐
            ▼                  ▼                      ▼
       doChipAuth()      doPassiveAuth()         ImageUtil
       EAC-CA via        SHA hash check +        JPEG / JP2 /
       DG14 public key   PKIXValidator           WSQ decode
```

**Key design decisions:**
- NFC reading runs on a background `AsyncTask` (`ReadTask`) to avoid blocking the main thread.
- Cryptography is delegated to the **JMRTD** library, which wraps **BouncyCastle**.
- The two product flavours (`regular` / `google`) only differ in a single activity subclass — all real logic lives in `MainActivity`.

---

## 3. File & Directory Structure

```
passport-reader-master/
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── AndroidManifest.xml          # Permissions, activities, NFC filter
│   │   │   ├── assets/
│   │   │   │   └── masterList               # Binary ASN.1 CA certificate store
│   │   │   ├── java/com/tananaev/passportreader/
│   │   │   │   ├── ImageUtil.kt             # JPEG / JP2 / WSQ image decoding
│   │   │   │   ├── MainActivity.kt          # NFC reading core logic
│   │   │   │   ├── MainApplication.kt       # BouncyCastle initialisation
│   │   │   │   ├── MrzScannerActivity.kt    # Camera OCR for MRZ strip
│   │   │   │   └── ResultActivity.kt        # Display results, save files
│   │   │   └── res/
│   │   │       ├── layout/
│   │   │       │   ├── activity_main.xml
│   │   │       │   ├── activity_mrz_scanner.xml
│   │   │       │   └── activity_result.xml
│   │   │       ├── values/
│   │   │       │   ├── strings.xml
│   │   │       │   ├── colors.xml
│   │   │       │   └── styles.xml
│   │   │       └── xml/
│   │   │           ├── file_paths.xml       # FileProvider paths
│   │   │           └── nfc_tech_filter.xml  # NFC IsoDep filter
│   │   ├── google/                          # Google Play flavour
│   │   │   └── java/…/GoogleActivity.kt     # Ads + Firebase subclass
│   │   └── regular/                         # F-Droid flavour
│   │       └── java/…/RegularActivity.kt    # Empty subclass
│   └── build.gradle                         # App-level dependencies
├── legacy/
│   └── Passport.java                        # Legacy reference — not used in build
├── build.gradle                             # Root build config
├── settings.gradle
├── gradle.properties
├── gradlew / gradlew.bat
├── PRIVACY.md
└── README.md
```

---

## 4. Source Files Explained

### 4.1 MainApplication.kt

**Purpose:** Android `Application` subclass — runs before any activity.

**What it does:**

```kotlin
Security.insertProviderAt(BouncyCastleProvider(), 1)
```

Registers the **Spongy Castle** (BouncyCastle for Android) cryptography provider at priority 1 (highest). This is required because Android ships a limited version of BouncyCastle that does not support all the algorithms needed for passport authentication (RSA-PSS, EC Diffie–Hellman, etc.).

Without this, signature verification in `doPassiveAuth()` would fail with `NoSuchAlgorithmException`.

---

### 4.2 MainActivity.kt

**Purpose:** The central activity. Handles all user input, NFC communication, and data extraction.

**Important inner class: `ReadTask`**

`ReadTask` extends `AsyncTask` and runs the entire NFC session off the main thread.

#### `doInBackground()` — step by step

```
1.  Connect to the IsoDep tag (NFC ISO 7816-4 interface)
2.  Wrap in PassportService (JMRTD)
3.  Open PassportService session
4.  Try to read CardAccessFile
        → If present: try PACE (modern passport)
        → If PACE fails or absent: fall back to BAC
5.  Read DG1 (MRZ text)
6.  Read DG2 (face image)
7.  Read SOD (signature file)
8.  Try to read DG14 (Chip Authentication keys)
9.  Call doChipAuth()     — optional, uses DG14
10. Call doPassiveAuth()  — verifies data integrity
11. Decode face image from DG2
12. Package all results into Intent and start ResultActivity
```

#### `doChipAuth()`

Finds `ChipAuthenticationInfo` (contains the protocol OID) and `ChipAuthenticationPublicKeyInfo` (contains the chip's EC/RSA public key) inside the DG14 file, then calls `service.doEACCA()` from JMRTD.

#### `doPassiveAuth()`

See [Section 5.3](#53-passive-authentication) for the full algorithm.

#### Saved preferences

| Key | Content |
|---|---|
| `KEY_PASSPORT_NUMBER` | Last entered passport number |
| `KEY_EXPIRATION_DATE` | Last entered expiry date |
| `KEY_BIRTH_DATE` | Last entered date of birth |

These are loaded on launch so the user doesn't need to re-enter them.

---

### 4.3 MrzScannerActivity.kt

**Purpose:** Uses the device camera and Google ML Kit OCR to read the passport's MRZ strip, then returns the data to `MainActivity`.

**MRZ strip layout (ICAO 9303 TD3 format):**

```
Line 1 (44 chars):  P<GBRSMITH<<JOHN<<<<<<<<<<<<<<<<<<<<<<<<<<<<
Line 2 (44 chars):  1234567890GBR7512015M3101015<<<<<<<<<<<<<<06
                    ^-------^   ^-----^  ^-----^
                    Passport#   DOB      Expiry
```

**Field positions in Line 2:**

| Field | Characters | Notes |
|---|---|---|
| Passport number | 0–8 (9 chars) | Includes check digit at [9] |
| Nationality | 10–12 (3 chars) | ISO 3166-1 alpha-3 |
| Date of birth | 13–18 (6 chars) | YYMMDD |
| Gender | 20 | M / F / < |
| Expiry date | 21–26 (6 chars) | YYMMDD |

**Confirmation requirement:** The same passport number must be detected in **3 consecutive frames** before the result is accepted. This prevents false positives from a partially-read frame.

**`analyzeFrame()` throttling:** ML Kit is called at most once every 800 ms to conserve CPU.

---

### 4.4 ResultActivity.kt

**Purpose:** Displays all extracted passport data and saves output files.

**Displayed fields:**

| Field | Source |
|---|---|
| First name | DG1 `secondaryIdentifier` (NFC) or MRZ line 1 (OCR) |
| Last name | DG1 `primaryIdentifier` |
| Gender | DG1 |
| Issuing state | DG1 (NFC only) |
| Nationality | DG1 |
| Passport number | DG1 |
| Date of birth | DG1 |
| Expiry date | DG1 |
| Passive auth | "Pass" / "Failed" |
| Chip auth | "Pass" / "Failed" |
| Data source | "nfc" / "ocr" |

**Saved to Downloads:**
- `passport_data.json` — all fields as a JSON object
- `passport_photo.png` — face image decoded from DG2

---

### 4.5 ImageUtil.kt

**Purpose:** Decodes the face image from DG2 into an Android `Bitmap`.

Three formats are possible in passports:

| MIME type | Format | Decoder |
|---|---|---|
| `image/jpeg` | JPEG | `BitmapFactory.decodeStream()` |
| `image/jp2` / `image/jpeg2000` | JPEG 2000 | `BitmapFactory` (often fails on Android — returns `null`) |
| `image/x-wsq` | WSQ (Wavelet Scalar Quantization) | JNBIS `WsqDecoder` + manual ARGB conversion |

When JP2 decoding returns `null`, `ResultActivity` displays a text message explaining that the format is unsupported.

---

### 4.6 GoogleActivity.kt & RegularActivity.kt

Both extend `MainActivity`. The app's `AndroidManifest` launcher activity points to whichever flavour is compiled.

**`RegularActivity`** — a completely empty subclass. It exists only so the F-Droid product flavour has its own launcher class name.

**`GoogleActivity`** adds:
- Google Mobile Ads banner at the bottom of the screen
- Firebase Analytics initialisation
- Firebase Crashlytics
- Google Play in-app review prompt (shown after 5 app opens)

---

## 5. Mathematical Equations & Algorithms

### 5.1 BAC (Basic Access Control) Key Derivation

BAC is the entry-level security protocol defined in ICAO 9303. It prevents the chip from being read by anyone who doesn't have physical access to the passport (i.e., someone who can see the printed data).

**Inputs:**
- Passport number (9 characters, uppercase, padded with `<` to 9 chars)
- Date of birth (YYMMDD)
- Expiry date (YYMMDD)

**Key derivation (inside JMRTD's `BACKeySpec`):**

```
MRZInfo = passportNumber + checkDigit(passportNumber)
        + dateOfBirth   + checkDigit(dateOfBirth)
        + expiryDate    + checkDigit(expiryDate)

Kseed = SHA-1(MRZInfo)[0:16]   (first 16 bytes of SHA-1 hash)

Kenc = KDF(Kseed, c=1)         (3DES encryption key)
Kmac = KDF(Kseed, c=2)         (3DES MAC key)

where KDF(K, c):
    D = K || 0x00000001 (if c=1) or 0x00000002 (if c=2)
    H = SHA-1(D)
    adjust parity bits in H[0:8] and H[8:16]
    return H[0:16]
```

**Challenge–response handshake:**

```
Terminal → Chip:  GET CHALLENGE
Chip → Terminal:  RND.IC  (8 random bytes)

Terminal generates: RND.IFD, K.IFD
Compute: S = RND.IFD || RND.IC || K.IFD
         EIFD = 3DES-encrypt(S, Kenc)
         MIFD = MAC(EIFD, Kmac)
Terminal → Chip:  EXTERNAL AUTHENTICATE (EIFD || MIFD)

Chip verifies MIFD, decrypts S, checks RND.IC matches
Chip → Terminal:  EIC = 3DES-encrypt(RND.IC || RND.IFD || K.IC, Kenc)
                  MIC = MAC(EIC, Kmac)

Session keys derived from K.IFD XOR K.IC:
  KSenc = KDF(K.IFD XOR K.IC, c=1)
  KSmac = KDF(K.IFD XOR K.IC, c=2)
```

All subsequent communication is encrypted with `KSenc` and authenticated with `KSmac`.

---

### 5.2 PACE (Password Authenticated Connection Establishment)

PACE is the modern replacement for BAC, defined in BSI TR-03110. It provides stronger security because the key material is not directly derived from the static printed data but rather through an ephemeral Diffie–Hellman exchange.

**High-level flow:**

```
1. Chip sends a nonce encrypted with a key derived from the password (MRZ data)
2. Terminal decrypts nonce using KDF(password)
3. Both sides perform an ephemeral key exchange (ECDH or DH) using the nonce
   to bind the session to the password
4. Both sides verify each other's authentication tokens
5. Secure channel established with ephemeral session keys
```

The specific algorithm (EC/DH/RSA) and domain parameters (curve, modulus) are indicated by an OID read from `CardAccessFile`.

**In the app:**

```kotlin
service.doPACE(
    bacKey,                              // password (MRZ data)
    securityInfo.objectIdentifier,       // algorithm OID
    PACEInfo.toParameterSpec(securityInfo.parameterId),
    null
)
```

PACE is attempted first. If it fails or `CardAccessFile` is absent, the app falls back to BAC.

---

### 5.3 Passive Authentication

Passive Authentication proves that the data groups have not been altered since the passport was issued. It uses a standard PKI chain of trust.

**Step 1 — Hash the data groups**

```
algorithm = SODFile.digestAlgorithm   (e.g. "SHA-256")

dg1Hash  = Hash(DG1.encoded)
dg2Hash  = Hash(DG2.encoded)
dg14Hash = Hash(DG14.encoded)   (only if Chip Auth succeeded)
```

**Step 2 — Compare against SOD**

The SOD (Document Security Object) file contains a signed map of expected hashes:

```
dataGroupHashes[1]  == dg1Hash    ✓ ?
dataGroupHashes[2]  == dg2Hash    ✓ ?
dataGroupHashes[14] == dg14Hash   ✓ ?   (if chipAuthSucceeded)
```

If any hash fails to match, the data has been modified and passive auth fails immediately.

**Step 3 — Validate certificate chain**

```
masterList (assets) ──► KeyStore of trusted root CAs
                                │
                                ▼
SODFile.docSigningCertificates ──► CertPath
                                │
                                ▼
PKIXParameters(trustAnchors = masterList)
CertPathValidator.validate(certPath, pkixParams)
```

The document signing certificate must chain up to a CA in the master list.

**Step 4 — Verify the SOD signature**

```
algorithm = SODFile.docSigningCertificate.sigAlgName

If algorithm contains "SSA withRSA/PSS":
    use "SHA256withRSA/PSS" with:
        PSSParameterSpec(
            hashAlgorithm  = "SHA-256",
            mgfAlgorithm   = "MGF1",
            mgfParameters  = MGF1ParameterSpec.SHA256,
            saltLength     = 32,
            trailerField   = 1
        )

Signature.initVerify(SODFile.docSigningCertificate.publicKey)
Signature.update(SODFile.eContent)
result = Signature.verify(SODFile.encryptedDigest)
```

**Summary:**

```
passiveAuthSuccess = (hashes match) AND (cert chain valid) AND (signature valid)
```

---

### 5.4 Chip Authentication (EAC-CA)

Chip Authentication proves that the chip is genuine and not a data clone. It uses the chip's private key to complete an EC or RSA Diffie–Hellman exchange.

**High-level protocol:**

```
DG14 contains ChipAuthenticationPublicKeyInfo:
    publicKey  = chip's static EC/RSA public key
    keyId      = index identifying which key to use

Terminal generates ephemeral key pair (privT, pubT)
Terminal sends pubT to chip

Chip performs: Z = privChip · pubT   (EC scalar multiplication)
Terminal performs: Z = privT · publicKey

Both derive shared secret Z → session keys
```

If the chip does not hold the private key matching the public key in DG14, it cannot produce the correct Z, and authentication fails.

**In the app:**

```kotlin
service.doEACCA(
    securityInfo.keyId,           // Which key in DG14
    caProtocolOid,                // Protocol (e.g. id-CA-ECDH-AES-CBC-CMAC-128)
    securityInfo.objectIdentifier,
    securityInfo.subjectPublicKey // Chip's public key
)
```

---

### 5.5 Date Format Conversion

Passports store dates as 6-digit strings in `YYMMDD` format. The app must convert between this and human-readable `YYYY-MM-DD`.

**Chip → Display (`formatChipDate`):**

```
Input:  yymmdd  (e.g. "751201")
Output: YYYY-MM-DD (e.g. "1975-12-01")

year  = integer(YY)
month = MM
day   = DD

if isBirthDate:
    if year > 30:
        fullYear = 1900 + year   (e.g. 75 → 1975)
    else:
        fullYear = 2000 + year   (e.g. 05 → 2005)
else:   # expiry date
    fullYear = 2000 + year       (passports always expire in 2000s)

return "%04d-%02d-%02d" % (fullYear, month, day)
```

The cutoff of **30** means:
- Birth years 31–99 are interpreted as 1931–1999
- Birth years 00–30 are interpreted as 2000–2030
- This will need updating eventually (see [Section 13.4](#134-modifying-the-date-cutoff-logic))

**Display → Chip (`convertDate`):**

```
Input:  YYYY-MM-DD
Output: YYMMDD

SimpleDateFormat("yyyy-MM-dd").parse(input)
→ SimpleDateFormat("yyMMdd").format(date)
```

---

### 5.6 OCR Character Correction

The MRZ strip contains only uppercase letters and digits. OCR models sometimes misread certain character pairs. The `cleanDigits()` function corrects these in positions that should contain only digits:

```
Replacement table:
  'O' → '0'   (letter O looks like zero)
  'o' → '0'
  'I' → '1'   (letter I looks like one)
  'l' → '1'   (lowercase L looks like one)
```

This correction is applied to the passport number, date of birth, and expiry date fields extracted from the OCR text.

---

### 5.7 WSQ to RGB Bitmap Conversion

WSQ (Wavelet Scalar Quantization) images are greyscale. Android's `Bitmap` API requires ARGB_8888 (four channels). The conversion:

```
Input:  grayscale byte array  [g₀, g₁, g₂, …]  where each gᵢ ∈ [0, 255]

For each pixel gᵢ:

    ARGB pixel = (0xFF << 24)     ← Alpha = 255 (fully opaque)
               | (gᵢ  << 16)     ← Red   = greyscale value
               | (gᵢ  <<  8)     ← Green = greyscale value
               |  gᵢ             ← Blue  = greyscale value

Result: ARGB_8888 bitmap where R = G = B = greyscale value
        → appears as a grey-tone image
```

In Kotlin:

```kotlin
intData[j] = (0xFF shl 24) or (byteVal shl 16) or (byteVal shl 8) or byteVal
```

---

## 6. NFC Passport Data Structure

Electronic passports follow ICAO 9303 and store data in numbered "Data Groups" (DGs) on the chip.

| File | Name | Content | Read by app |
|---|---|---|---|
| EF.CardAccess | Card Access File | PACE security info | Yes |
| DG1 | Data Group 1 | MRZ text (names, numbers, dates) | Yes |
| DG2 | Data Group 2 | Face image (JPEG / JP2 / WSQ) | Yes |
| DG14 | Data Group 14 | Chip Authentication public keys | Optional |
| EF.SOD | Security Object Document | SHA hashes + digital signature | Yes |

**DG1 MRZ content (TD3 format):**

```
Line 1: Document type, issuing state, full name
Line 2: Document number, nationality, DOB, sex, expiry, personal number, check digits
```

**DG2 image encoding:**

The face image may be encoded in any of three formats. The encoding is indicated by a MIME type field within the DG2 file itself, not by any file extension.

---

## 7. Data Flow Walkthrough

```
User opens app
     │
     ├─ Preferences loaded (last passport number / dates)
     │
     ├─ Option A: User types passport data manually
     │
     └─ Option B: User taps "Scan Passport"
            │
            └─ MrzScannerActivity
                  CameraX captures frames
                  ML Kit OCR extracts text
                  extractMrzLines() filters lines containing '<'
                  parseMrz() extracts fields from character positions
                  cleanDigits() fixes OCR errors
                  3 consecutive matching reads required
                  Returns MrzData via Intent

User taps phone to passport
     │
     └─ NFC hardware detects IsoDep tag
            │
            └─ onNewIntent() → ReadTask.execute()

ReadTask.doInBackground():
     │
     ├─ IsoDep.connect()
     ├─ PassportService wraps the tag
     ├─ Read CardAccessFile → find PACE info
     │
     ├─ Try PACE: service.doPACE(bacKey, oid, paramSpec)
     │   If fails → fall back to BAC: service.doBAC(bacKey)
     │
     ├─ Read DG1  → DG1File  (MRZ text)
     ├─ Read DG2  → DG2File  (face image)
     ├─ Read SOD  → SODFile  (hashes + signature)
     │
     ├─ Try to read DG14 → DG14File (CA public keys)
     │
     ├─ doChipAuth()   [uses DG14]
     │   └─ service.doEACCA(keyId, caOid, keyOid, publicKey)
     │
     ├─ doPassiveAuth()
     │   ├─ Hash DG1, DG2, DG14
     │   ├─ Compare with SOD.dataGroupHashes
     │   ├─ Validate cert chain against masterList
     │   └─ Verify SOD signature
     │
     ├─ Extract face image bytes from DG2
     ├─ Decode with ImageUtil.decodeImage()
     └─ Build Intent with all data

ReadTask.onPostExecute():
     └─ startActivity(ResultActivity)

ResultActivity:
     ├─ Display all data fields
     ├─ Display face image (or JP2 error message)
     ├─ savePassportPhoto(bitmap)  → Downloads/passport_photo.png
     └─ savePassportJson()         → Downloads/passport_data.json
```

---

## 8. Build Variants

The project uses Android **product flavours** to produce two APKs from the same codebase.

| Property | `regular` (default) | `google` |
|---|---|---|
| Launcher Activity | `RegularActivity` | `GoogleActivity` |
| Ads | None | Google Mobile Ads banner |
| Analytics | None | Firebase Analytics |
| Crash reporting | None | Firebase Crashlytics |
| Rating prompt | None | Google Play In-App Review |
| Distribution | F-Droid | Google Play Store |

To build a specific variant from the command line:

```bash
./gradlew assembleRegularRelease
./gradlew assembleGoogleRelease
```

---

## 9. Dependencies

| Library | Version | Purpose |
|---|---|---|
| `org.jmrtd:jmrtd` | 0.7.18 | Passport chip protocol (BAC, PACE, EAC-CA, file parsing) |
| `net.sf.scuba:scuba-sc-android` | 0.0.18 | Smart card communication layer under JMRTD |
| `com.madgag.spongycastle:prov` | 1.54.0.0 | BouncyCastle crypto for Android (PACE, signature verify) |
| `org.bouncycastle:bcpkix-jdk15on` | 1.65 | PKI extensions (certificate path validation) |
| `commons-io:commons-io` | 2.20.0 | Stream utilities |
| `com.github.mhshams:jnbis` | 1.1.0 | WSQ image decoding |
| `androidx.camera:camera-*` | 1.3.4 | CameraX (camera preview + image analysis) |
| `com.google.mlkit:text-recognition` | 16.0.0 | On-device OCR for MRZ scanning |
| `com.wdullaer:materialdatetimepicker` | 4.2.3 | Date picker dialogs |
| `androidx.multidex:multidex` | 2.0.1 | Exceeds 64K method limit |
| Firebase BOM | 34.3.0 | Analytics + Crashlytics (Google flavour only) |
| `play-services-ads` | 24.6.0 | Ads (Google flavour only) |
| `play:review-ktx` | 2.0.2 | In-app review (Google flavour only) |

> **Important:** `bcpkix-jdk15on` version 1.65 is pinned intentionally — newer BouncyCastle versions have API changes that break JMRTD. Do not update it without testing.

---

## 10. Permissions & Hardware Requirements

Declared in `AndroidManifest.xml`:

| Permission / Feature | Required | Purpose |
|---|---|---|
| `android.permission.NFC` | Yes | Read passport chip |
| `android.hardware.nfc` | Yes (required=true) | App won't install without NFC |
| `android.permission.CAMERA` | Yes (runtime) | MRZ scanning |
| `android.permission.WRITE_EXTERNAL_STORAGE` | No (uses MediaStore) | Saving output files |

The app requests camera permission at runtime before launching `MrzScannerActivity`.

---

## 11. Output Files

Both files are saved to the device's Downloads folder via the `MediaStore` API.

**`passport_data.json`:**

```json
{
  "firstName":      "JOHN",
  "lastName":       "SMITH",
  "gender":         "M",
  "state":          "GBR",
  "nationality":    "GBR",
  "passportNumber": "123456789",
  "dateOfBirth":    "1975-12-01",
  "expiryDate":     "2031-01-05",
  "passiveAuth":    "Pass",
  "chipAuth":       "Pass",
  "dataSource":     "nfc"
}
```

**`passport_photo.png`:** The face image decoded from DG2, saved as PNG regardless of the source format.

---

## 12. Privacy & Security Policy

- **No network calls** — the app contains no HTTP client and never transmits any data.
- **Local processing only** — all OCR, cryptography, and file saving happens on-device.
- **Regular flavour** — no analytics, no crash reporting, no third-party SDKs.
- **Google flavour** — Firebase Analytics and Ads are active. See `PRIVACY.md` for details.
- **File storage** — output files are saved to the public Downloads folder and are accessible to other apps on the device. Users should be aware of this.

---

## 13. How to Make Changes

### 13.1 Adding a new passport data field

Data groups beyond DG1/DG2/DG14 can be read from the chip. To add a new field:

**1. Read the file in `MainActivity.kt` inside `ReadTask.doInBackground()`:**

```kotlin
// Example: read DG11 (full name, personal number, place of birth)
val dg11Encoded = service.getInputStream(PassportService.EF_DG11).toByteArray()
val dg11File = DG11File(ByteArrayInputStream(dg11Encoded))
val placeOfBirth = dg11File.placeOfBirth
```

**2. Add a constant in `ResultActivity.kt`:**

```kotlin
const val KEY_PLACE_OF_BIRTH = "place_of_birth"
```

**3. Pass it in the Intent in `ReadTask.onPostExecute()`:**

```kotlin
intent.putExtra(ResultActivity.KEY_PLACE_OF_BIRTH, placeOfBirth)
```

**4. Display it in `ResultActivity.onCreate()`:**

```kotlin
val placeOfBirth = intent.getStringExtra(KEY_PLACE_OF_BIRTH) ?: ""
placeOfBirthTextView.text = placeOfBirth
```

**5. Add the field to the JSON export in `ResultActivity.savePassportJson()`:**

```kotlin
jsonObject.put("placeOfBirth", placeOfBirth)
```

**6. Add the corresponding `TextView` to `activity_result.xml`.**

---

### 13.2 Changing authentication behaviour

**To make Chip Authentication mandatory** (fail if DG14 is absent):

In `MainActivity.kt`, change the DG14 reading block from silently catching the exception to re-throwing it:

```kotlin
// Find: try { dg14Encoded = … } catch (e: Exception) { /* ignore */ }
// Change to:
dg14Encoded = service.getInputStream(PassportService.EF_DG14).toByteArray()
// (no try/catch — will propagate to onPostExecute as an error)
```

**To skip Passive Authentication entirely:**

Remove the call to `doPassiveAuth()` in `ReadTask.doInBackground()` and set `passiveAuthSuccess = false` (or remove the field).

**To change the RSA-PSS salt length:**

In `doPassiveAuth()`, modify:

```kotlin
PSSParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 32, 1)
//                                                              ^^
//                                                        salt length
```

---

### 13.3 Adding a new image format

In `ImageUtil.kt`, add a new branch in `decodeImage()`:

```kotlin
fun decodeImage(mimeType: String, inputStream: InputStream?): Bitmap? {
    return when {
        mimeType.contains("image/jp2") || mimeType.contains("image/jpeg2000") -> { … }
        mimeType.contains("image/x-wsq") -> { … }
        mimeType.contains("image/your-new-format") -> {
            // decode here, return Bitmap
        }
        else -> BitmapFactory.decodeStream(inputStream)
    }
}
```

---

### 13.4 Modifying the date cutoff logic

The cutoff year (currently **30**) determines how 2-digit years in the MRZ are interpreted.

**Location 1 — `MainActivity.kt`, `formatChipDate()`:**

```kotlin
private fun formatChipDate(chipDate: String, isBirthDate: Boolean): String {
    val year = chipDate.substring(0, 2).toInt()
    val month = chipDate.substring(2, 4)
    val day = chipDate.substring(4, 6)
    val fullYear = if (isBirthDate && year > 30) "19$year" else "20$year"
    //                                        ^^  change this threshold
    return "$fullYear-$month-$day"
}
```

**Location 2 — `MrzScannerActivity.kt`, `formatMrzDate()`:**

```kotlin
private fun formatMrzDate(mrzDate: String, isBirthDate: Boolean): String {
    val yearInt = mrzDate.substring(0, 2).toInt()
    …
    val year = if (isBirthDate && yearInt > 30) "19$…" else "20$…"
    //                                       ^^  change here too
```

Both locations must be kept in sync.

---

### 13.5 Adding a new build variant

In `app/build.gradle`, add a new product flavour:

```gradle
productFlavors {
    regular { isDefault = true; ext.enableCrashlytics = false }
    google  { … }
    enterprise {           // new variant
        applicationIdSuffix ".enterprise"
        versionNameSuffix "-enterprise"
    }
}
```

Then create:

```
app/src/enterprise/java/com/tananaev/passportreader/EnterpriseActivity.kt
```

```kotlin
class EnterpriseActivity : MainActivity() {
    // override as needed
}
```

Add the launcher `<activity>` entry for `EnterpriseActivity` inside a `productFlavors` block in the manifest, or use manifest merging.

---

### 13.6 Updating the master CA certificate list

The `masterList` asset at `app/src/main/assets/masterList` is a binary ASN.1 file containing the CA certificates of all countries that have signed e-Passport infrastructure. It is published by the ICAO PKD (Public Key Directory).

To update it:

1. Download the latest master list from the ICAO PKD portal.
2. Convert to the ASN.1 binary format expected by JMRTD (JMRTD's `MasterListFile` class can parse both LDAP and flat formats — check the JMRTD documentation for the exact expected structure).
3. Replace `app/src/main/assets/masterList` with the new file.
4. Test Passive Authentication with several passports from different countries.

If Passive Authentication is showing unexpected failures after an update, add logging inside `doPassiveAuth()` to print which certificate in the chain is failing validation.

---

### 13.7 Updating dependencies

**Safe to update freely:**
- `androidx.*`, `material`, `multidex`
- `mlkit:text-recognition`
- `camera-*`
- `commons-io`
- `jnbis`
- `materialdatetimepicker`
- Firebase BOM, `play-services-ads`, `play:review-ktx`

**Update with caution:**
- `org.jmrtd:jmrtd` — test all auth flows (BAC, PACE, CA, PA) after updating
- `net.sf.scuba:scuba-sc-android` — must be compatible with the JMRTD version
- `com.madgag.spongycastle:prov` — must match the BouncyCastle version used by JMRTD

**Do not update without significant testing:**
- `org.bouncycastle:bcpkix-jdk15on` — pinned at 1.65. Newer versions change internal APIs that JMRTD depends on for certificate path validation. Upgrading requires verifying that `CertPathValidator` still works for all tested passports.

---

*End of documentation.*
