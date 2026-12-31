# Echoes for Android

`Echoes.apk` is what https://echoes.erisarchangel.workers.dev/android serves. This branch holds only the app; the website lives on the default branch.

- `src/` is the app: `Main.java` shows Echoes, `Watch.java` buzzes the phone near a drop.
- `build.sh` builds and signs it with the Ubuntu Android packages listed at its top.
- The signing key is not here. Every update must be signed with the same key, and `versionCode` in `AndroidManifest.xml` must go up.
