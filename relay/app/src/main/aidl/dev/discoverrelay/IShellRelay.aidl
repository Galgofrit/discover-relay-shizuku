package dev.discoverrelay;

// Runs inside a Shizuku UserService (uid 2000 when Shizuku was started via adb).
interface IShellRelay {
    // Shizuku calls this to tear the service down.
    void destroy() = 16777114;

    // Returns a binder that forwards every transaction to target, so the target sees uid 2000 as the caller.
    IBinder wrap(IBinder target) = 1;

    int uid() = 2;
}
