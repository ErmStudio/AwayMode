# AwayMode 0.5.0

Android app (Java, no third-party runtime libraries) that turns a VPN off on trusted Wi-Fi networks and on everywhere else. It drives the VPN app through deep links (`incy://connect` / `incy://disconnect` by default, configurable).

## How it works
- **Rules.** Each saved Wi-Fi network is either *Без VPN* (trusted) or *С VPN*. Separate defaults cover unknown Wi-Fi networks and mobile data (both default to *Включать VPN*). No network at all means no action.
- **Once per situation.** A command is sent once when the situation changes (another network or another rule), so switching the VPN by hand is not overridden until the next change.
- **Checks the real VPN state.** If the VPN is already in the wanted state, no command is sent. If it has not switched 15 seconds after a command, a notification asks the user to tap it. This can be turned off in *Ещё*.
- **Background launch.** Android 10+ blocks opening another app from the background. With the *Поверх других окон* permission AwayMode opens the VPN app directly; without it, it shows a notification to tap.
- **Wi-Fi name in the background** needs location access set to *Разрешить в любом режиме* and location services on. The *Статус* tab lists every missing permission with a button to fix it.
- **Survives reboots and updates**: monitoring restarts after `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED` if it was on.

## Changes in 0.5.0
- Dark theme with a sun/moon switch in the header. The choice is saved and the whole app (screens, dialogs, system bars) re-colours; the light theme is unchanged.

## Changes in 0.4.0
- New interface: *Статус* (state, current network, setup checklist), *Сети* (defaults, saved networks, removal), *Журнал*, *Ещё* (updates, VPN commands, background settings).
- Networks can be removed; adding a network asks for its rule straight away.
- Fixed: commands were silently dropped by Android's background-start limits while the log said they were sent.
- Fixed: Wi-Fi names were hidden while the app was in the background (location-aware network callbacks, `location` foreground service type, background location permission).
- Fixed: constant capability updates could postpone the rule evaluation indefinitely.
- Updater follows the renamed GitHub account (`ErmStudio/AwayMode`, set once in `app/build.gradle` as `GITHUB_REPO`), falls back to the web redirect when the GitHub API rate limit is hit, shows download progress, and is checked by the service every 12 hours with a notification when a new version appears.

## Android limitation
Android does not let ordinary apps read the phone's complete saved Wi-Fi list. Add a network by name or connect to it and tap **+ Текущая сеть**. AwayMode keeps its configured list and rules across normal app updates.

## GitHub build and in-app updates
GitHub Actions builds and tests every pushed branch; pushes to `main` (or a manual run on `main`) also publish the signed APK as a GitHub Release. In AwayMode open *Ещё → Проверить обновления*. The Android installer opens for confirmation; Android does not allow a normal app to silently install APKs.

The release APK must always use the same signing key or Android will reject updates. This checkout's persistent key is stored outside the repository at `%USERPROFILE%\.android\awaymode-release.p12`; keep a secure backup of it. The four GitHub Actions secrets are already configured for this repository. To create a replacement key on another machine, use JDK 17's `keytool`:

```powershell
New-Item -ItemType Directory -Force "$env:USERPROFILE\.android" | Out-Null
keytool -genkeypair -v -keystore "$env:USERPROFILE\.android\awaymode-release.p12" -storetype PKCS12 -alias awaymode -keyalg RSA -keysize 3072 -validity 10000
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\awaymode-release.p12")) | Set-Clipboard
```

Keep the keystore and passwords backed up securely. In the GitHub repository, open **Settings → Secrets and variables → Actions** and create these repository secrets:

- `AWAYMODE_KEYSTORE_BASE64` — paste the Base64 value copied by the command above.
- `AWAYMODE_KEYSTORE_PASSWORD` — the keystore password.
- `AWAYMODE_KEY_ALIAS` — `awaymode`.
- `AWAYMODE_KEY_PASSWORD` — the key password.

The workflow builds and publishes signed APKs after these secrets are configured. Since older APKs were signed with temporary GitHub debug keys, the first install of the new stable-signature release requires uninstalling the old app once. Android removes app data on uninstall, so re-enter the network rules after that one-time migration. Future releases can update over the installed app and retain its settings.

## Build without Android Studio
Android Studio is optional. Local builds need JDK 17, Gradle 8.9, Android SDK platform 35 and Build Tools 35.0.0. GitHub Actions already installs these tools, so the usual flow needs no local Android SDK or APK download.
