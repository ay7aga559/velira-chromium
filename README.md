# Velira Chromium

Velira is a profile browser for Android built on the Titanium Browser
patch stack (Chromium for Android, Vanadium-derived patches), with a
GoLogin-style profiles launcher: enter a profile and a Chromium browser
opens with that profile's isolated data.

Design is locked to prototype v7 exactly: Shade screenshot UI, 12 designs,
core extensions (Stands AdBlocker, Pie Adblock, Popup Blocker strict)
installed from the Chrome Web Store, per-profile URnetwork country,
fingerprint masking, forced-update panel, and an activation-code installer
that downloads only the split files matching the device. No PDF viewer row
in the side menu.

## License

Velira Chromium is free software under the GNU General Public License
version 2 (GPL-2.0), the license of the Titanium/Vanadium patch stack it
is based on. See `LICENSE` and `NOTICE`. Corresponding source for every
distributed build is published in this repository.

The Velira name and shield logo are trademarks of the project owner and are
not licensed under the GPL. Official builds, activation codes, updates and
support are sold by the owner; building from source is free.

## Sale / activation model

Source is public (GPL-2.0). Official release files are NOT public:
the small Velira Installer asks for an activation code, the activation
server validates it (bound to one device) and returns short-lived signed
links to the matching split files from private storage. See
`activation/README.md`. No signing keys, activation admin secrets, or
server tokens are in this repository; they live in GitHub Actions /
Cloudflare secrets only.

## Phase 0 build

1. Import/fork the Titanium tree (`jqssun/android-titanium-browser`) so
   `build.sh` exists at the repository root, keeping its license files.
2. Signing: for Phase 0 the workflow generates an ephemeral debug
   keystore inside the run when no secrets are set (installable test APK;
   later properly signed builds will not install over it). Before any
   sale build, add Actions secrets instead: `STORE_TEST_JKS` = base64 of
   the keystore `.jks`, `LOCAL_TEST_JKS` = base64 of `local.properties`
   (`keyAlias`/`keyPassword`/`storePassword`) — upstream naming is
   swapped, follow exactly. Never commit them or send them in chat.
3. Run the `Velira Chromium Build (Phase 0)` workflow. Public-repository
   Actions minutes are free; a Chromium build takes roughly 1-4 hours.
4. The workflow never uploads a plain APK artifact (that would bypass
   activation). It publishes only a SHA-256 hash, plus an encrypted
   artifact when the `ARTIFACT_PASSPHRASE` secret is set.

Full feature parity (profiles/proxy/UI) is a multi-week programme;
Phase 0 only proves the base builds and store extensions work on device.
