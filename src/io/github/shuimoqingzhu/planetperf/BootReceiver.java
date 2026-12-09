package io.github.shuimoqingzhu.planetperf;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Re-arms the root watchdog after a reboot when FPS or resolution patching is configured. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    PatchEngine.resumeConfiguredWatchdog(app);
                } finally {
                    pending.finish();
                }
            }
        }, "planetperf-boot").start();
    }
}
