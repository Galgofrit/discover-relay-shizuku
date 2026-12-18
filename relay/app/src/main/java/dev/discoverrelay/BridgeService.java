package dev.discoverrelay;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.util.Log;

import amirz.aidlbridge.IBridge;
import amirz.aidlbridge.IBridgeCallback;

/** What Lawnchair binds to when this app is its feed provider. Speaks AIDL Bridge's IBridge protocol. */
public class BridgeService extends Service {
    private volatile Uri clientData;

    private final IBridge.Stub binder = new IBridge.Stub() {
        @Override
        public void bindService(IBridgeCallback cb, int flags) {
            Log.i(RelayManager.TAG, "bridge request from uid " + Binder.getCallingUid());
            RelayManager.get(BridgeService.this).request(cb, flags, clientData);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        clientData = intent.getData();
        Log.i(RelayManager.TAG, "bind from " + clientData);
        return binder;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        RelayManager.get(this).releaseClients();
        return false;
    }
}
