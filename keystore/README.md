# Signing keys

`debug.keystore` in this folder is the standard Android **debug** key (store
password `android`). It is public: the same key ships with every Android SDK
installation, so anyone can sign an APK with it. It must never sign a release —
an app signed with it accepts "updates" from anybody who can replace the
download.

Release builds therefore read their signing key from outside the repository:

## One-time setup

1. Generate a private release keystore (keep it out of git):

   ```
   keytool -genkeypair -v -keystore keystore/release.jks -keyalg RSA -keysize 4096 \
       -validity 10000 -alias ourverse
   ```

2. Create `keystore.properties` in the repository root (it is gitignored):

   ```
   storeFile=keystore/release.jks
   storePassword=…
   keyAlias=ourverse
   keyPassword=…
   ```

   The same values can come from the environment instead
   (`OURVERSE_STORE_FILE`, `OURVERSE_STORE_PASSWORD`, `OURVERSE_KEY_ALIAS`,
   `OURVERSE_KEY_PASSWORD`).

3. Back the keystore up somewhere safe and private. Losing it means installed
   apps can never be updated again.

Without those credentials `./gradlew assembleRelease` fails on purpose; debug
builds are unaffected.

## Moving off the debug key

Apps installed from releases up to v0.56 are signed with the debug key. Android
only installs an update that is signed with the same key as the installed app,
so the first release signed with the new key cannot be installed over them —
those users have to uninstall and install again (their local data is lost, and
couple data has to be re-paired). Until that is acceptable, point
`keystore.properties` at a copy of `debug.keystore`, which keeps updates working
but leaves the "anyone can forge an update" problem in place.
