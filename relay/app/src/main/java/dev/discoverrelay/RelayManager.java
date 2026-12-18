package dev.discoverrelay;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import amirz.aidlbridge.IBridgeCallback;
import rikka.shizuku.Shizuku;

/** Main-thread state machine: Shizuku relay + Google app overlay binding -> Lawnchair callbacks. */
public final class RelayManager {
    static final String TAG = "DiscoverRelay";
    static final String GSA = "com.google.android.googlequicksearchbox";
    static final String OVERLAY_ACTION = "com.android.launcher3.WINDOW_OVERLAY";
    /** The identity we claim to the Google app: com.android.shell is a system app owning uid 2000. */
    static final String CLAIMED_PACKAGE = "com.android.shell";
    static final int CLAIMED_UID = 2000;

    public interface Listener {
        void onStatusChanged();
    }

    private static RelayManager instance;

    public static synchronized RelayManager get(Context context) {
        if (instance == null) instance = new RelayManager(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<IBridgeCallback> pending = new ArrayList<>();
    private final List<IBridgeCallback> connected = new ArrayList<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private IShellRelay shell;
    private int shellUid = -1;
    private boolean shellBinding;

    private IBinder overlay;
    private ComponentName overlayName;
    private IBinder proxy;
    private boolean overlayBinding;
    private String version = "7";
    private String clientVersion = "9";
    private int bindFlags = Context.BIND_AUTO_CREATE;
    private String lastError;

    private final Shizuku.UserServiceArgs shellArgs;

    private RelayManager(Context context) {
        this.context = context;
        shellArgs = new Shizuku.UserServiceArgs(new ComponentName(context, ShellRelayService.class))
                .daemon(false)
                .processNameSuffix("shell")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE);
        Shizuku.addBinderReceivedListenerSticky(() -> main.post(this::ensureShell));
        Shizuku.addBinderDeadListener(() -> main.post(this::onShellLost));
    }

    // ---- Lawnchair side ----

    /** Called for every IBridge.bindService from Lawnchair. */
    public void request(IBridgeCallback cb, int flags, Uri clientData) {
        main.post(() -> {
            if (clientData != null) {
                String v = clientData.getQueryParameter("v");
                String cv = clientData.getQueryParameter("cv");
                if (v != null) version = v;
                if (cv != null) clientVersion = cv;
            }
            bindFlags = flags | Context.BIND_AUTO_CREATE;
            pending.add(cb);
            ensureShell();
            ensureOverlay();
            deliver();
        });
    }

    /** Lawnchair unbound from us: drop the Google app binding too. */
    public void releaseClients() {
        main.post(() -> {
            pending.clear();
            connected.clear();
            if (overlayBinding) {
                context.unbindService(overlayConnection);
                overlayBinding = false;
            }
            overlay = null;
            proxy = null;
            notifyListeners();
        });
    }

    // ---- Shizuku side ----

    public boolean shizukuRunning() {
        return Shizuku.pingBinder();
    }

    public boolean shizukuGranted() {
        return shizukuRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }

    void ensureShell() {
        if (shell != null || shellBinding || !shizukuGranted()) {
            notifyListeners();
            return;
        }
        try {
            Shizuku.bindUserService(shellArgs, shellConnection);
            shellBinding = true;
        } catch (Throwable t) {
            setError("Couldn't start the Shizuku relay: " + t.getMessage());
        }
    }

    private void onShellLost() {
        shell = null;
        shellUid = -1;
        shellBinding = false;
        proxy = null;
        disconnectClients();
        notifyListeners();
    }

    private final ServiceConnection shellConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binder == null || !binder.pingBinder()) return;
            shell = IShellRelay.Stub.asInterface(binder);
            try {
                shellUid = shell.uid();
            } catch (RemoteException e) {
                shellUid = -1;
            }
            Log.i(TAG, "shell relay connected, uid=" + shellUid);
            if (shellUid != CLAIMED_UID) {
                setError("Shizuku is running as uid " + shellUid + ", not shell (2000).");
            }
            deliver();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            onShellLost();
        }
    };

    // ---- Google app side ----

    private void ensureOverlay() {
        if (overlayBinding) return;
        Uri data = Uri.parse("app://" + CLAIMED_PACKAGE + ":" + CLAIMED_UID).buildUpon()
                .appendQueryParameter("v", version)
                .appendQueryParameter("cv", clientVersion)
                .build();
        Intent intent = new Intent(OVERLAY_ACTION).setPackage(GSA).setData(data);
        try {
            overlayBinding = context.bindService(intent, overlayConnection, bindFlags);
            if (!overlayBinding) setError("Couldn't bind to the Google app's feed service.");
        } catch (SecurityException e) {
            setError("Binding to the Google app was refused: " + e.getMessage());
        }
    }

    private final ServiceConnection overlayConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            Log.i(TAG, "Google app overlay connected: " + name);
            overlay = binder;
            overlayName = name;
            proxy = null;
            // Clients that were connected to a previous instance need the new binder.
            pending.addAll(connected);
            connected.clear();
            deliver();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.w(TAG, "Google app overlay disconnected");
            overlay = null;
            proxy = null;
            disconnectClients();
            notifyListeners();
        }

        @Override
        public void onNullBinding(ComponentName name) {
            // DrawerOverlayService.onBind returns null when its caller check fails.
            setError("The Google app rejected the connection.");
        }
    };

    // ---- plumbing ----

    private void deliver() {
        if (shell == null || overlay == null || pending.isEmpty()) {
            notifyListeners();
            return;
        }
        if (proxy == null) {
            try {
                proxy = shell.wrap(overlay);
            } catch (RemoteException e) {
                setError("The Shizuku relay stopped responding.");
                return;
            }
        }
        for (IBridgeCallback cb : pending) {
            try {
                cb.onServiceConnected(overlayName, proxy);
                connected.add(cb);
            } catch (RemoteException e) {
                Log.w(TAG, "client gone", e);
            }
        }
        pending.clear();
        lastError = null;
        notifyListeners();
    }

    private void disconnectClients() {
        for (IBridgeCallback cb : connected) {
            try {
                cb.onServiceDisconnected(overlayName != null ? overlayName : new ComponentName(GSA, ""));
            } catch (RemoteException ignored) {
            }
        }
        // Keep them so they get the new binder once everything is back.
        pending.addAll(connected);
        connected.clear();
    }

    private void setError(String message) {
        Log.e(TAG, message);
        lastError = message;
        notifyListeners();
    }

    // ---- status for the UI ----

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        for (Listener l : listeners) l.onStatusChanged();
    }

    public void start() {
        main.post(this::ensureShell);
    }

    public boolean shellReady() {
        return shell != null;
    }

    public int shellUid() {
        return shellUid;
    }

    public boolean feedConnected() {
        return proxy != null && !connected.isEmpty();
    }

    public String lastError() {
        return lastError;
    }
}
