package dev.discoverrelay;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity implements RelayManager.Listener {
    private static final int REQUEST_CODE = 1;

    private RelayManager relay;
    private TextView status;
    private Button grant;

    private final Shizuku.OnRequestPermissionResultListener permissionListener = (code, result) -> {
        if (code == REQUEST_CODE && result == PackageManager.PERMISSION_GRANTED) relay.start();
        render();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Edge-to-edge (targetSdk 35+) draws content under the action bar, so drop it and lay out our own title.
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        relay = RelayManager.get(this);

        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom);
            return WindowInsets.CONSUMED;
        });

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(28);
        title.setPadding(0, pad, 0, pad);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(18);
        status.setLineSpacing(0, 1.3f);
        root.addView(status);

        grant = new Button(this);
        grant.setText("Allow Shizuku access");
        grant.setOnClickListener(v -> Shizuku.requestPermission(REQUEST_CODE));
        root.addView(grant);

        TextView hint = new TextView(this);
        hint.setPadding(0, pad, 0, 0);
        hint.setText("In Lawnchair, choose Discover Relay as the feed provider.");
        root.addView(hint);

        setContentView(root);
        Shizuku.addRequestPermissionResultListener(permissionListener);
    }

    @Override
    protected void onResume() {
        super.onResume();
        relay.addListener(this);
        relay.start();
        render();
    }

    @Override
    protected void onPause() {
        relay.removeListener(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener);
        super.onDestroy();
    }

    @Override
    public void onStatusChanged() {
        runOnUiThread(this::render);
    }

    private void render() {
        StringBuilder s = new StringBuilder();
        boolean running = relay.shizukuRunning();
        boolean granted = relay.shizukuGranted();
        if (!running) {
            s.append("Shizuku isn't running. Start it, then come back.");
        } else if (!granted) {
            s.append("Allow Shizuku access to continue.");
        } else if (!relay.shellReady()) {
            s.append("Starting relay…");
        } else if (relay.feedConnected()) {
            s.append("Feed connected.");
        } else {
            s.append("Ready. Waiting for Lawnchair.");
        }
        if (relay.shellReady()) s.append("\nRelay uid: ").append(relay.shellUid());
        String error = relay.lastError();
        if (error != null) s.append("\n\n").append(error);
        status.setText(s);
        grant.setVisibility(running && !granted ? Button.VISIBLE : Button.GONE);
    }
}
