package com.vurgun.karacontroller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Current weather from Open-Meteo (open-meteo.com): free, no API key, no account. Only the chosen
 * place's coordinates are sent. Background threads only.
 *
 * Open-Meteo's certificate chains to "ISRG Root X1" (Let's Encrypt), which Android 7.0 and older
 * don't ship. So these requests trust the system roots plus that one root, bundled below; the
 * certificate chain and host name are still fully checked.
 */
final class Weather {
    private Weather() { }

    static final class Now { double temp, hi, lo; int code, utcOffset; boolean day; }
    static final class Place { String name, detail; double lat, lon; }

    static Now fetch(double lat, double lon) throws Exception {
        JSONObject j = new JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=" + fmt(lat)
                + "&longitude=" + fmt(lon) + "&current=temperature_2m,weather_code,is_day"
                + "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"));
        JSONObject c = j.getJSONObject("current");
        Now n = new Now();
        n.temp = c.getDouble("temperature_2m");
        n.code = c.optInt("weather_code", 0);
        n.day = c.optInt("is_day", 1) == 1;
        n.utcOffset = j.optInt("utc_offset_seconds", 0);
        JSONObject d = j.optJSONObject("daily");
        n.hi = d != null ? d.getJSONArray("temperature_2m_max").optDouble(0, n.temp) : n.temp;
        n.lo = d != null ? d.getJSONArray("temperature_2m_min").optDouble(0, n.temp) : n.temp;
        return n;
    }

    /** Place search by name (Open-Meteo geocoding). */
    static List<Place> search(String q) throws Exception {
        JSONObject j = new JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=8&format=json&language="
                + (L.TR ? "tr" : "en") + "&name=" + URLEncoder.encode(q.trim(), "UTF-8")));
        List<Place> out = new ArrayList<>();
        JSONArray r = j.optJSONArray("results");
        if (r != null) for (int i = 0; i < r.length(); i++) {
            JSONObject o = r.getJSONObject(i);
            Place p = new Place();
            p.name = o.optString("name");
            StringBuilder det = new StringBuilder();
            String a = o.optString("admin1", "");
            if (!a.isEmpty() && !a.equals(p.name)) det.append(a);
            String c = o.optString("country", "");
            if (!c.isEmpty()) det.append(det.length() > 0 ? ", " : "").append(c);
            p.detail = det.toString();
            p.lat = o.getDouble("latitude");
            p.lon = o.getDouble("longitude");
            out.add(p);
        }
        return out;
    }

    /** Glyph for a WMO weather code. */
    static int glyph(int code, boolean day) {
        if (code == 0 || code == 1) return day ? Glyphs.SUN : Glyphs.MOON;
        if (code == 2) return day ? Glyphs.PARTLY : Glyphs.PARTLY_NIGHT;
        if (code == 3) return Glyphs.CLOUD;
        if (code == 45 || code == 48) return Glyphs.FOG;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return Glyphs.SNOW;
        if (code >= 95) return Glyphs.STORM;
        if (code >= 51 && code <= 82) return Glyphs.RAIN;
        return Glyphs.CLOUD;
    }

    static String describe(int code) {
        if (code == 0) return L.t("Açık", "Clear");
        if (code == 1) return L.t("Az bulutlu", "Mostly clear");
        if (code == 2) return L.t("Parçalı bulutlu", "Partly cloudy");
        if (code == 3) return L.t("Kapalı", "Overcast");
        if (code == 45 || code == 48) return L.t("Sisli", "Fog");
        if (code >= 51 && code <= 57) return L.t("Çisenti", "Drizzle");
        if (code == 66 || code == 67) return L.t("Dondurucu yağmur", "Freezing rain");
        if (code >= 61 && code <= 65) return L.t("Yağmurlu", "Rain");
        if (code >= 71 && code <= 77) return L.t("Karlı", "Snow");
        if (code >= 80 && code <= 82) return L.t("Sağanak", "Showers");
        if (code == 85 || code == 86) return L.t("Kar sağanağı", "Snow showers");
        if (code >= 95) return L.t("Gök gürültülü fırtına", "Thunderstorm");
        return "";
    }

    private static String fmt(double v) { return String.format(Locale.US, "%.3f", v); }

    private static String get(String url) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
        c.setSSLSocketFactory(ssl());
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", SpotifyClient.USER_AGENT);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static SSLSocketFactory ssl;

    private static synchronized SSLSocketFactory ssl() throws Exception {
        if (ssl != null) return ssl;
        final X509TrustManager system = trustManager(null);
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setCertificateEntry("isrg-root-x1", CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(android.util.Base64.decode(ISRG_ROOT_X1, android.util.Base64.DEFAULT))));
        final X509TrustManager extra = trustManager(ks);
        X509TrustManager both = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] ch, String a) throws CertificateException {
                system.checkClientTrusted(ch, a);
            }
            @Override public void checkServerTrusted(X509Certificate[] ch, String a) throws CertificateException {
                try { system.checkServerTrusted(ch, a); }
                catch (CertificateException e) { extra.checkServerTrusted(ch, a); }
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return system.getAcceptedIssuers(); }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{both}, null);
        return ssl = ctx.getSocketFactory();
    }

    private static X509TrustManager trustManager(KeyStore ks) throws Exception {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(ks);
        for (TrustManager t : f.getTrustManagers()) if (t instanceof X509TrustManager) return (X509TrustManager) t;
        throw new IllegalStateException("no X509TrustManager");
    }

    /** ISRG Root X1 (DER, base64), valid until 2035-06-04. SHA-256 96:BC:EC:06:26:49:76:F3:74:60:77:9A:CF:28:C5:A7:CF:E8:A3:C0:AA:E1:1A:8F:FC:EE:05:C0:BD:DF:08:C6 */
    private static final String ISRG_ROOT_X1 =
            "MIIFazCCA1OgAwIBAgIRAIIQz7DSQONZRGPgu2OCiwAwDQYJKoZIhvcNAQELBQAw"
            + "TzELMAkGA1UEBhMCVVMxKTAnBgNVBAoTIEludGVybmV0IFNlY3VyaXR5IFJlc2Vh"
            + "cmNoIEdyb3VwMRUwEwYDVQQDEwxJU1JHIFJvb3QgWDEwHhcNMTUwNjA0MTEwNDM4"
            + "WhcNMzUwNjA0MTEwNDM4WjBPMQswCQYDVQQGEwJVUzEpMCcGA1UEChMgSW50ZXJu"
            + "ZXQgU2VjdXJpdHkgUmVzZWFyY2ggR3JvdXAxFTATBgNVBAMTDElTUkcgUm9vdCBY"
            + "MTCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIBAK3oJHP0FDfzm54rVygc"
            + "h77ct984kIxuPOZXoHj3dcKi/vVqbvYATyjb3miGbESTtrFj/RQSa78f0uoxmyF+"
            + "0TM8ukj13Xnfs7j/EvEhmkvBioZxaUpmZmyPfjxwv60pIgbz5MDmgK7iS4+3mX6U"
            + "A5/TR5d8mUgjU+g4rk8Kb4Mu0UlXjIB0ttov0DiNewNwIRt18jA8+o+u3dpjq+sW"
            + "T8KOEUt+zwvo/7V3LvSye0rgTBIlDHCNAymg4VMk7BPZ7hm/ELNKjD+Jo2FR3qyH"
            + "B5T0Y3HsLuJvW5iB4YlcNHlsdu87kGJ55tukmi8mxdAQ4Q7e2RCOFvu396j3x+UC"
            + "B5iPNgiV5+I3lg02dZ77DnKxHZu8A/lJBdiB3QW0KtZB6awBdpUKD9jf1b0SHzUv"
            + "KBds0pjBqAlkd25HN7rOrFleaJ1/ctaJxQZBKT5ZPt0m9STJEadao0xAH0ahmbWn"
            + "OlFuhjuefXKnEgV4We0+UXgVCwOPjdAvBbI+e0ocS3MFEvzG6uBQE3xDk3SzynTn"
            + "jh8BCNAw1FtxNrQHusEwMFxIt4I7mKZ9YIqioymCzLq9gwQbooMDQaHWBfEbwrbw"
            + "qHyGO0aoSCqI3Haadr8faqU9GY/rOPNk3sgrDQoo//fb4hVC1CLQJ13hef4Y53CI"
            + "rU7m2Ys6xt0nUW7/vGT1M0NPAgMBAAGjQjBAMA4GA1UdDwEB/wQEAwIBBjAPBgNV"
            + "HRMBAf8EBTADAQH/MB0GA1UdDgQWBBR5tFnme7bl5AFzgAiIyBpY9umbbjANBgkq"
            + "hkiG9w0BAQsFAAOCAgEAVR9YqbyyqFDQDLHYGmkgJykIrGF1XIpu+ILlaS/V9lZL"
            + "ubhzEFnTIZd+50xx+7LSYK05qAvqFyFWhfFQDlnrzuBZ6brJFe+GnY+EgPbk6ZGQ"
            + "3BebYhtF8GaV0nxvwuo77x/Py9auJ/GpsMiu/X1+mvoiBOv/2X/qkSsisRcOj/KK"
            + "NFtY2PwByVS5uCbMiogziUwthDyC3+6WVwW6LLv3xLfHTjuCvjHIInNzktHCgKQ5"
            + "ORAzI4JMPJ+GslWYHb4phowim57iaztXOoJwTdwJx4nLCgdNbOhdjsnvzqvHu7Ur"
            + "TkXWStAmzOVyyghqpZXjFaH3pO3JLF+l+/+sKAIuvtd7u+Nxe5AW0wdeRlN8NwdC"
            + "jNPElpzVmbUq4JUagEiuTDkHzsxHpFKVK7q4+63SM1N95R1NbdWhscdCb+ZAJzVc"
            + "oyi3B43njTOQ5yOf+1CceWxG1bQVs5ZufpsMljq4Ui0/1lvh+wjChP4kqKOJ2qxq"
            + "4RgqsahDYVvTH9w7jXbyLeiNdd8XM2w9U/t7y0Ff/9yi0GE44Za4rF2LN9d11TPA"
            + "mRGunUHBcnWEvgJBQl9nJEiU0Zsnvgc/ubhPgXRR4Xq37Z0j4r7g1SgEEzwxA57d"
            + "emyPxgcYxn/eR44/KJ4EBs+lVDR3veyJm+kXQ99b21/+jh5Xos1AnX5iItreGCc=";
}
