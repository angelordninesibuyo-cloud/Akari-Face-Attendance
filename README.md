# Akari Face – Android app

Android app (Java + WebView) para sa **Akari Face Attendance**.
Isang app, dalawang mode:

| Mode | Para saan |
|---|---|
| **Kiosk** | Tablet sa entrance. Full-screen face check-in / check-out, may Visitor button. Walang Back, laging bukas ang screen, auto-reconnect. |
| **Dashboard / Admin** | Tablet o phone ng guard, HR o admin. Login page → Dashboard, People, Logs, atbp. |

Bubuo ang APK sa **GitHub Actions** (hindi kailangan ng Android Studio).

---

## 1. I-upload sa GitHub (PINAKAMADALI: automatic na script)

Gagawa ang script ng Private repo, ia-upload ang lahat ng files (kasama ang `.github`), hihintayin ang build,
at **ida-download ang APK sa Desktop mo**. Kapag pumalya ang build, ipapakita nito ang error.

### a) Gumawa ng GitHub token (isang beses lang)
1. Sa github.com: i-click ang profile picture → **Settings** → **Developer settings** (pinakababa sa kaliwa)
   → **Personal access tokens** → **Tokens (classic)** → **Generate new token** → **Generate new token (classic)**.
2. **Note:** `akari-face-upload` · **Expiration:** 30 days (o mas matagal)
3. I-check ang **`repo`** at **`workflow`**.
4. **Generate token**, tapos **kopyahin** ang token (nagsisimula sa `ghp_...`). Isang beses lang ito ipinapakita.

### b) Patakbuhin ang script
- **Windows:** i-unzip ang project, buksan ang `akari-face-android` folder, at **i-double-click ang `UPLOAD-WINDOWS.bat`**.
- **Ubuntu:**
  ```bash
  cd ~/Downloads && unzip -o akari-face-android.zip && cd akari-face-android
  python3 upload-to-github.py
  ```

Ilagay ang GitHub username, ang pangalan ng repo (Enter lang para `akari-face-app`), at i-paste ang token.
Kapag tapos na, lalabas ang **"TAPOS NA! Nasa Desktop na ang APK"**.

Para sa susunod na update: patakbuhin lang ulit ang script, at ia-update nito ang parehong repo.

---

## 1b. Mano-manong pag-upload (kung ayaw gumamit ng script)

Gumawa ng bagong repository sa GitHub, hal. `akari-face-android`. **Gawing Private**, dahil kasama sa repo ang signing key ng app (`app/akari-face.keystore.b64`).

### Paraan A: GitHub website (walang git)
1. I-unzip ang `akari-face-android.zip` sa PC.
2. Sa bagong repo: **Add file → Upload files**. Buksan ang na-unzip na `akari-face-android` folder, piliin ang **lahat ng laman** (`app`, `build.gradle`, `settings.gradle`, `gradle.properties`, `README.md`, `.gitignore`), i-drag sa page, tapos **Commit changes**.
3. Hindi laging naa-upload ng website ang `.github` folder (nakatago kasi ito), kaya gawin ito nang hiwalay: **Add file → Create new file**. Sa pangalan, i-type ang **`.github/workflows/build.yml`** (kusang nagiging folder ang bawat `/`), i-paste ang laman ng `build.yml`, tapos **Commit changes**.

### Paraan B: git

```bash
cd ~/Downloads
unzip akari-face-android.zip
cd akari-face-android
git init
git add .
git commit -m "Akari Face Android app"
git branch -M main
git remote add origin https://github.com/USERNAME/akari-face-android.git
git push -u origin main
```

> Kapag hiningan ng password sa `git push`, gamitin ang **Personal Access Token** ng GitHub
> (GitHub → Settings → Developer settings → Personal access tokens), hindi ang password ng account.

## 2. Kunin ang APK

1. Sa GitHub repo, buksan ang tab na **Actions**, tapos **Build APK**. Kusa itong tumatakbo sa bawat push (mga 3–5 minuto).
2. Kapag berde (✓) na, i-click ang run. Sa ibaba, sa **Artifacts**, i-download ang `AkariFace-APK-v1.0.X`.
3. I-unzip ito. Nasa loob ang `AkariFace-v1.0.X.apk`.

Para manual na mag-build: **Actions → Build APK → Run workflow**.

Para may download link sa **Releases**: gumawa ng tag, halimbawa:
```bash
git tag v1.0 && git push origin v1.0
```

## 3. I-install sa tablet

1. Kopyahin ang `.apk` sa tablet (USB, Google Drive, o i-download sa tablet mismo).
2. Buksan ito. Kapag nagtanong, payagan ang **Install unknown apps** para sa File Manager o Chrome.
3. Pareho ang signing key ng bawat build, kaya **mag-i-install ang bagong version sa ibabaw ng luma** at hindi mawawala ang settings.

## 4. Unang bukas (Settings)

| Field | Ilagay |
|---|---|
| Server address | `10.1.2.237:8443` |
| Mode | **Kiosk** (entrance tablet) o **Dashboard / Admin** |
| Kiosk key | ang `KIOSK_KEY` sa `.env` ng server (Kiosk mode lang) |
| Device name | hal. `Lobby-Tablet`; ito ang lalabas sa "Device" ng logs |
| I-lock ang app | screen pinning, para hindi makalabas ang users (Kiosk) |
| Auto-start | buksan ang app pagka-on ng tablet; pindutin din ang **Payagan ang auto-start** |
| Settings PIN | default `1234`, **palitan mo ito** |

Pindutin ang **Save at buksan**.

- **Unang connect:** lalabas ang **"I-trust ang server?"** kasama ang SHA-256 fingerprint ng certificate. Pindutin ang **I-trust**. Pagkatapos noon, ang server mo lang ang tatanggapin ng app. Kapag nagbago ang certificate (hal. bagong IP), magbababala ito at hihingi ng PIN bago i-trust ang bago.
- **Camera:** pindutin ang **Allow** kapag nagtanong.

### Paano bumalik sa Settings
I-tap nang **5 beses** ang **kaliwang-itaas na sulok** ng screen (sa loob ng 3 segundo), tapos ilagay ang PIN.

### Screen pinning (Kiosk lock)
Kapag naka-check ang "I-lock ang app", hihingi ang Android ng kumpirmasyon sa unang beses. Para i-unlock, pumunta sa Settings ng app (5 taps at PIN). Kung hindi gumana, i-on muna sa tablet ang **Settings → Security → App pinning**.

## Mga paalala

- **Downloads** (CSV export, backup) ay hindi gumagana sa loob ng app. Gawin ito sa PC browser.
- Para mawala ang certificate warning kahit sa Chrome, puwede ring i-install sa tablet ang
  `server.crt` (nasa `faceatt-data/certs/` sa server): Settings → Security → Install a certificate → CA certificate.
- Android 8.0 pataas ang kailangan.

## Sariling signing key (optional)

May kasamang key (`app/akari-face.keystore.b64`, naka-text para madaling i-upload; ang workflow ang nagko-convert nito) para gumana agad. Para gumamit ng sarili mong key:

```bash
keytool -genkeypair -keystore my.keystore -alias akari -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 my.keystore      # kopyahin ang output
```

Sa GitHub repo → **Settings → Secrets and variables → Actions → New repository secret**, idagdag ang:
`KEYSTORE_BASE64` (ang base64 output), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`akari`), at `KEY_PASSWORD`.

**Tandaan:** kapag pinalitan ang key, kailangang i-uninstall muna ang lumang app bago i-install ang bago.

## Files

```
UPLOAD-WINDOWS.bat              i-double-click: upload + build + download APK (Windows)
upload-to-github.ps1            ang script na pinapatakbo ng .bat
upload-to-github.py             parehong script para sa Ubuntu
.github/workflows/build.yml     GitHub Actions: build + APK artifact (+ Release kapag may tag)
app/build.gradle                version = GitHub run number (1.0.X)
app/src/main/AndroidManifest.xml
app/src/main/java/com/akari/faceattendance/
    MainActivity.java           WebView, camera, certificate trust, kiosk full-screen/lock, 5-tap settings
    SettingsActivity.java       settings screen
    Prefs.java                  saved settings
    BootReceiver.java           auto-start pagka-boot
app/src/main/res/               layouts, kulay, icon (pink "A")
```
