package com.sunrise.maptohelper;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

/** 권한·접근성 상태 확인. */
final class Perms {
    private Perms() {}

    static boolean granted(Context c, String p) {
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean location(Context c) { return granted(c, Manifest.permission.ACCESS_FINE_LOCATION); }

    static boolean bgLocation(Context c) {
        return location(c) && (Build.VERSION.SDK_INT < 29 || granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION));
    }

    static boolean notif(Context c) {
        return Build.VERSION.SDK_INT < 33 || granted(c, Manifest.permission.POST_NOTIFICATIONS);
    }

    static boolean battery(Context c) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
    }

    static boolean accessibility(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(c, NaviService.class);
        for (String s : on.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(s))) return true;
        }
        return false;
    }

    static boolean overlay(Context c) { return Settings.canDrawOverlays(c); }

    static boolean notiAccess(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        if (on == null) return false;
        ComponentName me = new ComponentName(c, NotiWatch.class);
        for (String s : on.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(s))) return true;
        }
        return false;
    }

    /** 자동 출발에 필요한 권한이 모두 있는지 */
    static boolean watchReady(Context c) { return bgLocation(c) && notif(c) && battery(c); }
}
