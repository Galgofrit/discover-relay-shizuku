package dev.discoverrelay;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.util.WeakHashMap;

/**
 * Shizuku UserService. Lives in a separate process that Shizuku spawns with its own uid
 * (2000 / shell when Shizuku runs via adb). The Google app's overlay binder requires
 * Binder.getCallingUid() to match the uid declared at bind time, so every overlay
 * transaction has to originate here.
 */
public class ShellRelayService extends IShellRelay.Stub {
    private static final String TAG = "DiscoverRelay/Shell";

    private final WeakHashMap<IBinder, ForwardingBinder> proxies = new WeakHashMap<>();

    public ShellRelayService() {
        Log.i(TAG, "started, uid=" + Process.myUid());
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public synchronized IBinder wrap(IBinder target) {
        ForwardingBinder proxy = proxies.get(target);
        if (proxy == null) {
            proxy = new ForwardingBinder(target);
            proxies.put(target, proxy);
        }
        return proxy;
    }

    @Override
    public int uid() {
        return Process.myUid();
    }

    /** Forwards raw parcels untouched, including the interface token, oneway flag and reply. */
    static final class ForwardingBinder extends Binder {
        private final IBinder target;

        ForwardingBinder(IBinder target) {
            this.target = target;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            try {
                return target.transact(code, data, reply, flags);
            } catch (RemoteException e) {
                Log.w(TAG, "forward failed, code=" + code, e);
                throw e;
            }
        }
    }
}
