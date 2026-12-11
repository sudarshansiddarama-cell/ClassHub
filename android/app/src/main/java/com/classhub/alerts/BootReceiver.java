package com.classhub.alerts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SessionStore store = new SessionStore(context);
        if (!store.isLoggedIn()) return;
        try {
            context.startForegroundService(new Intent(context, AlertService.class));
        } catch (Exception ignored) {
            // Some OEMs block boot starts until the app is opened once.
        }
    }
}
