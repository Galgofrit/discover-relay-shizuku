# Discover Relay (Shizuku)

Brings the Google Discover feed back to Lawnchair (and other launchers that speak the AIDL Bridge protocol) on Google app 17.82 and later. No root, no patched Google app: it needs [Shizuku](https://shizuku.rikka.app/).

Unofficial. Not affiliated with Google or Lawnchair.

> **Heads-up:** this was vibe coded. I wouldn't have had time to build it otherwise. It works for me, but if that's a dealbreaker for you, that's completely fine. Fork it, rewrite it, or skip it. Do whatever you want with it.

## Setup

1. Install and start Shizuku (via wireless debugging or adb).
2. Install Discover Relay ([latest APK](https://github.com/Galgofrit/discover-relay-shizuku/releases/latest)), open it, and tap **Allow Shizuku access**. It should show `Relay uid: 2000`.
3. In Lawnchair:
   - Open the app drawer and search for `/lawnchairdebug` to unlock the debug menu.
   - Open Lawnchair settings and tap the spanner icon in the top right to open the debug menu.
   - Turn on **Show debug menu**, then **pref_ignoreFeedWhitelist**.
   - Choose **Discover Relay** as the feed provider.
4. Go home and swipe right.

After a reboot, start Shizuku again. The feed reconnects on its own.

## Why it works

Since 17.82, the Google app's overlay service (`DrawerOverlayService`) only accepts launchers that are system apps, or debuggable apps on `userdebug`/`eng` builds. That's what broke Lawnfeed and AIDL Bridge on regular phones.

The check has two parts:

- On bind, the package and uid in the intent data (`app://<package>:<uid>`) must match, and that package must be a system app.
- On every call, the caller's uid must equal that uid.

`com.android.shell` is a system app that owns uid 2000, and Shizuku (when started via adb) runs code as uid 2000. So Discover Relay:

1. binds the overlay service as `app://com.android.shell:2000`,
2. wraps the returned binder in a forwarder running inside a Shizuku UserService (uid 2000),
3. hands that forwarder to Lawnchair through the AIDL Bridge protocol.

Lawnchair's calls reach the Google app from uid 2000, and the feed's own callbacks go straight back to Lawnchair. The forwarder passes raw transactions through untouched, so it doesn't depend on the overlay protocol version.

Verified against Google app 17.84.16 on Android 17. If Google changes the check, this stops working.

## Build

```sh
cd relay
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`scripts/pull-gsa.sh` pulls the installed Google app from a connected phone, in case you want to inspect a new version.

## License

Apache-2.0. The interfaces in `relay/app/src/main/aidl/amirz/aidlbridge/` match the bridge protocol of [AIDL Bridge](https://github.com/amirzaidi/AIDLBridge), as used by [Lawnchair](https://github.com/LawnchairLauncher/lawnchair), for compatibility.
