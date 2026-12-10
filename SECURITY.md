# Security policy

NEXCODE Studio is an early-stage Android IDE with executable tooling. Do not include private source files, passwords, signing keys or API tokens in bug reports. Until a private security contact is established, do not assume the issue tracker is a secure channel.

## Threat model (0.9.9)

The app is a **local IDE with no backend and no account system**. The
attacker model is: (a) a malicious or compromised project the user opens
(HTML/JS in the preview, shell commands, a Gradle build that executes the
project's own code); (b) another app or a rooted device reading the app's
files; (c) a network attacker (including a user-installed CA on a rooted
device) intercepting downloads or AI traffic; (d) someone with the APK
reverse-engineering it. There is no server to protect and no remote
attestation to lean on — every client-side check is detection, not prevention.

### What IS protected

- **Workspace access (SAF):** the app can only read the directory the user
  explicitly picks (`ACTION_OPEN_DOCUMENT_TREE`, persistable grant). No broad
  shared-storage permission is requested. Writes use an optimistic SHA-256
  conflict check plus, since 0.9.9, an app-private pre-write backup and a
  post-write SHA-256 verification with restore on mismatch (see "Residual
  risks": SAF has no atomic replace).
- **Staging (0.9.9):** the POSIX staging copy used by the build tools and
  the preview excludes credential-bearing files
  (`AgentWorkspaceContextBuilder.isSensitiveFile()` — `.env*`, `.ssh/`,
  `secrets/`, `credentials/`, `*.pem/key/p12/jks/keystore`,
  `service-account.json`, `google-services.json`, …). The previous preview
  directory is deleted when the new staging is ready; preview/build staging,
  SAF backups and agent checkpoints are deleted when the workspace is
  forgotten or replaced, and anything older than 24h is pruned on startup.
  Staging lives under the app-private `filesDir`/`cacheDir` (UID sandbox).
- **Preview (0.9.9):** the WebView serves only real web-asset extensions to
  the project's own JavaScript — dotfiles and credential files get 404, even
  if they somehow reached staging. Network, navigation, file access and
  cross-origin requests stay blocked; DOM storage is wiped on every
  file/project change (the `preview.invalid` origin is shared) and on
  dispose; console lines pass through `SecretRedactor`.
- **API keys:** stored as AES-256-GCM ciphertext in the Android Keystore
  (key never leaves the Keystore, AAD bound to the provider `keyRef`).
  Prompts and provider errors are redacted before transmission/persistence
  in the covered paths. The screen is protected with `FLAG_SECURE` by
  default (see below).
- **Downloads (0.9.9):** SPKI pin-sets in `network_security_config.xml`
  for `dl.google.com` (GTS Root R1 + R3/R4) and `packages.termux.dev`
  (ISRG Root YR + ISRG Root X1). Pins are root keys on purpose — leaves
  rotate every 30–90 days. A user-installed CA can no longer MITM these
  downloads. Rotation: re-verify the pins before the pin-set `expiration`
  date (the earliest root expiry in the set); add the new root pin first,
  ship, then remove the old one. A pin failure is loud and fail-closed.
  The Termux `Packages` index is additionally verified against its GPG
  signature (`Release`/`Release.gpg`, pinned Termux RSA-4096 key) before
  any `.deb` is downloaded; a bad signature fails closed. The Android SDK
  index still publishes only SHA-1 checksums, so SDK downloads rely on
  SHA-1 + TLS (documented, not a silent downgrade). Pocket Linux images
  are pinned by OCI digest (`tag@sha256:…`, frozen at the 2026-12-09
  builds) and verified by proot-distro through the whole pull chain;
  pre-0.9.9 manifests with the plain tag still validate as a migration
  path.
- **Build (0.9.9):** release builds are minified + shrunk (R8) and signed
  with the release key from `keystore.properties` kept OUTSIDE the tree
  (never committed). Debug builds stay debuggable for development only.
  **Compiling a project executes its code.** The Build Engine is not a
  sandbox: compiling a project runs its `gradlew` and Gradle scripts with
  the app UID, with network access and access to all app-private storage.
  Compiling an untrusted project executes its code. The mitigations are
  containment of the runaway case only: a configurable build timeout
  (default 60 minutes) and cancellation that kills the whole build process
  group, not just the launching shell. Do not present a build as
  contained.
- **AI providers:** contacted only when the user configures and invokes one.
  Prompts and selected workspace context may be transmitted to that
  provider. Configurable provider hosts are deliberately NOT pinned (the
  user may point them anywhere, including localhost/Ollama); the provider
  list warns about non-standard hosts (other team). `localhost` cleartext
  is allowed only for local Ollama. One streamed response is capped at
  200 000 chars and 10 minutes total (M-01, 0.9.9 second audit): a
  provider — or a MITM on a custom host — cannot grow a response without
  bound until the app runs out of memory. The cap is enforced in
  `HttpAiProvider` (both `stream()` and `generate()`); a stalled read can
  still delay the deadline by up to one 120 s read timeout.
- **APK inspection:** reads user-selected APK content; it does not claim
  independent cryptographic verification of every APK signature scheme.

### What is NOT protected (explicit, by design or by decision)

- **Reverse engineering is NOT prevented.** R8 minification/obfuscation
  raises the bar (names, strings and dead code are stripped from release
  builds), but the APK can still be decompiled with jadx/apktool. There is
  no anti-tamper, root detection or signature check in runtime beyond the
  Android platform itself. A repackaged APK runs all features — but it does
  NOT inherit the user's API keys: the Keystore key is bound to the app's
  UID/package, so a re-signed clone starts with an empty vault.
- **Pocket Linux (proot) is NOT a sandbox.** PRoot is compatibility and
  convenience, not a kernel security boundary. Do not run untrusted code on
  the assumption that it isolates the guest from the host.
- **The terminal is NOT contained to the project.** `ShellPolicy` is a
  best-effort preflight check over command text, not a complete shell parser
  and not a sandbox; inline interpreter code (`sh -c`, `python -c`, …,
  including glued/grouped/long flags and stdin-fed interpreters) is
  prohibited and script-file contents are scanned, but a shell with state
  (functions, aliases, cwd) cannot be proven safe by static checks. Since
  0.9.9 the terminal additionally refuses the app's infrastructure
  directories (`linux/`, `android-sdk/`, `linux-workspaces/`,
  `checkpoints/`, `shared_prefs/`, `databases/`), with a carve-out only
  for a Linux session's own staging directory. The privileged Shizuku
  service verifies the caller's UID on every transaction and revalidates
  argv/env/dir server-side, but the Android OS app sandbox is the real
  security boundary.
- **Play Integrity / SafetyNet: NOT applicable.** There is no Play Console
  entry and no backend to verify attestation against. Not an oversight.
- **MASVS L2/R (resiliency: anti-tamper, anti-debug, obfuscation-heavy
  defences): OUT OF SCOPE by conscious decision for 0.9.9.** The app is a
  local IDE without a backend; client-side detection does not resist an
  attacker who holds the APK. `FLAG_SECURE` (on by default, switchable via
  the documented `ALLOW_SCREEN_CAPTURE` constant in `MainActivity`) blocks
  screenshots/recents thumbnails — it does not stop a rooted device, ADB
  capture, or a camera pointed at the screen.
- **Secret redaction is best-effort and heuristic.** `SecretRedactor`
  matches vendor prefixes and credential-shaped assignments; it cannot
  detect unprefixed tokens, and coverage depends on every output path
  calling it (chat, provider errors, preview console, terminal snapshots
  and build output are covered since 0.9.9; the raw terminal transcript
  still sits unredacted in memory).
- **No secure wipe.** Deleted ciphertexts, sessions and checkpoints are
  removed, not overwritten; on flash storage with wear-levelling,
  overwriting would not be a reliable wipe anyway. The Keystore master key
  is permanent today: removing the last provider deletes the ciphertext but
  not the master key (F-13/L-13, open).

### Residual risks (known, accepted, documented)

- **SAF writes are not atomic.** There is no atomic compare-and-swap or
  replace in the Storage Access Framework, and API 36 has no
  `buildParentDocumentUriUsingTree`; a temp-document + rename would also
  change the document id on path-based providers and orphan the open file.
  0.9.9 mitigates with a pre-write backup + post-write SHA-256 verification
  + restore on mismatch. A crash (or provider failure) between the provider
  write and the restore can still leave a truncated file — the failure is
  then detected on the next read (SHA-256 mismatch against the editor's
  snapshot), and a backup preserved in app-private storage can be recovered
  manually. This is an integrity risk, not a confidentiality risk.
- **TOCTOU is inherent to the design.** Checks (SHA-256, path containment,
  policy) run before the operation they guard; a concurrent local writer can
  change the subject in between. The mitigations are detection + restore,
  not elimination.
- **Pins expire.** The pin-sets carry an `expiration` date; after it,
  pinning silently stops being enforced (fail-open by Android's design).
  The rotation procedure above must be followed before that date.
- **Keystore without user authentication.** The provider key is usable by
  any code in the app UID while the device is unlocked (no biometry/PIN per
  use, no StrongBox requirement). A code-execution flaw inside the app UID
  could call the vault. `setUserAuthenticationRequired` is deliberately NOT
  imposed (it would break background use); a future "paranoid mode" may
  offer it. StrongBox-when-available and eager migration of legacy
  ciphertexts are covered by M-05 (another team).

## Current security boundaries

- Workspace access is granted by the user through Android Storage Access Framework (SAF). The app does not request broad shared-storage access.
- App-private files are protected by Android's per-UID application sandbox and platform controls such as SELinux. These OS controls—not `ShellPolicy`—are the security boundary.
- Pocket Linux uses PRoot for compatibility and convenience. PRoot is not Android root and is not a kernel security sandbox. Do not run untrusted code on the assumption that PRoot isolates it from the host.
- The terminal executes real processes. The `ShellPolicy` helper performs best-effort preflight checks for known command/path patterns; it is not a complete shell parser, not a sandbox, and cannot prove that arbitrary scripts or commands stay inside a project.
- Shizuku executes with the Shizuku service's granted identity and may have broader access than the app UID. Its use must be treated as privileged. Since 0.9.9 the service accepts transactions only from the app's own UID (or the Shizuku server process itself) and revalidates every privileged command server-side; do not rely on a text-based command checker as the sole authorization boundary. The service log root lives under shared `/data/local/tmp` and is private to the service by design, not by filesystem isolation.
- AI providers are contacted only when the user configures and invokes a provider. Prompts and selected workspace context may be transmitted to that provider. API credentials are stored through Android Keystore-backed app storage and output is passed through secret redaction, which is best-effort.
- APK inspection reads user-selected APK content; it does not claim independent cryptographic verification of every APK signature scheme.

## Reporting

Report reproducible security issues with the affected version, Android version, exact input and observed result. Remove credentials and private project content before sharing logs.
