package com.louij2.s1dash.switches;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * S1 Dash's switches, one call each: {@code call(uri, "wifi" | "bluetooth" | "hotspot", "on" | "off", null)} and
 * {@code call(uri, "state", null, null)}. The answer says whether Android took the request ("ok", "error") and how
 * things are right now. A radio takes a few seconds, so S1 Dash reads the state again rather than trust "ok".
 *
 * Callers: an app signed with the same key (S1 Dash), or the ADB shell, which can do all this anyway.
 */
public class SwitchProvider extends ContentProvider {
    private static final int SHELL_UID = 2000;
    private static final int TETHERING_WIFI = 0;

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        int uid = Binder.getCallingUid();
        Context c = getContext();
        if (uid != SHELL_UID && uid != Process.myUid()
                && c.getPackageManager().checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw new SecurityException("S1 Dash only");
        // From here on it's this app asking Android, with this app's permissions and target version.
        long id = Binder.clearCallingIdentity();
        try {
            String error = null;
            if (!"state".equals(method)) {
                if (!"on".equals(arg) && !"off".equals(arg)) error = "on or off";
                else try {
                    boolean on = "on".equals(arg);
                    switch (method) {
                        case "wifi": error = wifi(c, on); break;
                        case "bluetooth": error = bluetooth(c, on); break;
                        case "hotspot": error = hotspot(c, on); break;
                        default: error = "unknown switch";
                    }
                } catch (Throwable t) { error = why(t); }
            }
            Bundle b = state(c);
            b.putBoolean("ok", error == null);
            if (error != null) b.putString("error", error);
            return b;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    private static Bundle state(Context c) {
        Bundle b = new Bundle();
        b.putInt("version", 1);
        WifiManager w = wifiManager(c);
        b.putInt("wifi", w == null ? -1 : w.getWifiState());                 // WifiManager.WIFI_STATE_*
        BluetoothAdapter a = adapter(c);
        b.putInt("bluetooth", a == null ? -1 : a.getState());                // BluetoothAdapter.STATE_*
        b.putBoolean("hotspotAllowed", Settings.System.canWrite(c));
        return b;
    }

    @SuppressWarnings("deprecation")
    private static String wifi(Context c, boolean on) {
        WifiManager w = wifiManager(c);
        if (w == null) return "no Wi-Fi";
        return w.setWifiEnabled(on) ? null : "Android refused";
    }

    @SuppressWarnings({"deprecation", "MissingPermission"})
    private static String bluetooth(Context c, boolean on) {
        BluetoothAdapter a = adapter(c);
        if (a == null) return "no Bluetooth";
        if (a.isEnabled() == on) return null;
        return (on ? a.enable() : a.disable()) ? null : "Android refused";
    }

    /** No public call for this: TetheringManager (Android 11+) by name. Needs "modify system settings" and a SIM with no tethering check. */
    private static String hotspot(Context c, boolean on) throws Exception {
        if (!Settings.System.canWrite(c)) return "not allowed yet: Modify system settings";
        Object tm = c.getSystemService("tethering");
        if (tm == null) return "this Android can't";
        if (!on) {
            tm.getClass().getMethod("stopTethering", int.class).invoke(tm, TETHERING_WIFI);
            return null;
        }
        Class<?> cb = Class.forName("android.net.TetheringManager$StartTetheringCallback");
        CountDownLatch done = new CountDownLatch(1);
        String[] out = {"no answer"};
        InvocationHandler h = (proxy, m, args) -> {
            switch (m.getName()) {
                case "onTetheringStarted": out[0] = null; done.countDown(); return null;
                case "onTetheringFailed": out[0] = "Android refused (" + (args == null ? "?" : args[0]) + ")"; done.countDown(); return null;
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return "S1 Dash hotspot";
                default: return null;
            }
        };
        Object callback = Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb}, h);
        // Android hides this one from apps. Looked up by way of getMethod itself, which apps built for 29 or older may do.
        Method lookup = Class.class.getMethod("getMethod", String.class, Class[].class);
        Method start = (Method) lookup.invoke(tm.getClass(), "startTethering", new Class<?>[]{int.class, java.util.concurrent.Executor.class, cb});
        start.invoke(tm, TETHERING_WIFI, (java.util.concurrent.Executor) Runnable::run, callback);
        done.await(8, TimeUnit.SECONDS);
        return out[0];
    }

    private static WifiManager wifiManager(Context c) { return (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE); }
    private static BluetoothAdapter adapter(Context c) {
        BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }
    private static String why(Throwable t) {
        if (t instanceof InvocationTargetException && t.getCause() != null) t = t.getCause();
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
