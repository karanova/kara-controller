package com.vurgun.karacontroller;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Token store and the single (serialized) token refresh path, plus the sleep timer.
 * Each user brings their own Spotify app: the Client ID is entered on first launch and kept in
 * preferences (no Client secret is ever needed thanks to PKCE).
 */
final class SpotifyClient {

    static final String API = "https://api.spotify.com/v1";
    static final String USER_AGENT = "KaraController/1.0 (+https://github.com/karanova/kara-controller)";

    static final class Resp { int code; String body = ""; }

    private static SpotifyClient inst;

    static synchronized SpotifyClient get(Context c) {
        if (inst == null) inst = new SpotifyClient(c.getApplicationContext());
        return inst;
    }

    final SharedPreferences prefs;

    private SpotifyClient(Context app) {
        prefs = app.getSharedPreferences("spotify", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ Client ID

    String clientId() { return prefs.getString("clientId", ""); }

    /** Spotify Client IDs are 32 hex characters. */
    static boolean validClientId(String s) { return s != null && s.trim().matches("[0-9a-fA-F]{32}"); }

    /** Saving a different Client ID signs the user out (tokens belong to one app). */
    void setClientId(String id) {
        id = id.trim().toLowerCase(java.util.Locale.US);
        SharedPreferences.Editor e = prefs.edit();
        if (!id.equals(clientId())) e.remove("access").remove("refresh").remove("expiresAt");
        e.putString("clientId", id).commit();
    }

    void logout() { prefs.edit().remove("access").remove("refresh").remove("expiresAt").commit(); }

    // ------------------------------------------------------------------ tokens

    /** Valid access token (refreshing if needed), or null. Background threads only. Serialized. */
    synchronized String token() throws Exception {
        String a = prefs.getString("access", null);
        if (a != null && System.currentTimeMillis() < prefs.getLong("expiresAt", 0)) return a;
        String rt = prefs.getString("refresh", null);
        if (rt == null) return null;
        Resp r = http("POST", "https://accounts.spotify.com/api/token",
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(rt, "UTF-8")
                        + "&client_id=" + URLEncoder.encode(clientId(), "UTF-8"),
                "application/x-www-form-urlencoded", null);
        if (r.code != 200) {
            if (r.code == 400 || r.code == 401) logout();   // revoked → log in again
            return null;
        }
        saveTokens(new JSONObject(r.body));
        return prefs.getString("access", null);
    }

    synchronized void saveTokens(JSONObject j) throws Exception {
        SharedPreferences.Editor e = prefs.edit();
        e.putString("access", j.getString("access_token"));
        e.putLong("expiresAt", System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 60) * 1000);
        if (j.has("refresh_token")) e.putString("refresh", j.getString("refresh_token"));
        e.commit();
    }

    /** Blocking pause (used by the sleep timer from a background thread). */
    void pauseBlocking() {
        try {
            String t = token();
            if (t != null) http("PUT", API + "/me/player/pause", "", "application/json", t);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ HTTP

    static Resp http(String method, String url, String body, String type, String bearer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", USER_AGENT);
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null && !method.equals("GET")) {
            c.setDoOutput(true);
            byte[] b = body.getBytes("UTF-8");
            c.setRequestProperty("Content-Type", type);
            c.setFixedLengthStreamingMode(b.length);
            OutputStream o = c.getOutputStream();
            o.write(b);
            o.close();
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in != null) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            r.body = bo.toString("UTF-8");
            in.close();
        }
        c.disconnect();
        return r;
    }

    // ------------------------------------------------------------------ sleep timer

    static void setSleepTimer(Context c, long minutes) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 77, new Intent(c, SleepReceiver.class), PendingIntent.FLAG_UPDATE_CURRENT);
        SharedPreferences p = c.getSharedPreferences("spotify", Context.MODE_PRIVATE);
        am.cancel(pi);
        if (minutes <= 0) { p.edit().remove("sleepAt").commit(); return; }
        long at = System.currentTimeMillis() + minutes * 60000;
        p.edit().putLong("sleepAt", at).commit();
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
    }

    static long sleepAt(Context c) {
        long at = c.getSharedPreferences("spotify", Context.MODE_PRIVATE).getLong("sleepAt", 0);
        return at > System.currentTimeMillis() ? at : 0;
    }

    /** Fires when the sleep timer ends: pauses Spotify on whatever device is playing. */
    public static final class SleepReceiver extends BroadcastReceiver {
        @Override public void onReceive(final Context c, Intent i) {
            final PendingResult pr = goAsync();
            c.getSharedPreferences("spotify", Context.MODE_PRIVATE).edit().remove("sleepAt").commit();
            new Thread(new Runnable() {
                @Override public void run() {
                    SpotifyClient.get(c).pauseBlocking();
                    pr.finish();
                }
            }).start();
        }
    }
}
