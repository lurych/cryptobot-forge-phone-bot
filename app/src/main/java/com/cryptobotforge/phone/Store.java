package com.cryptobotforge.phone;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Everything the app remembers: settings, the trade history, the running state
 * and the exchange keys.
 *
 * Keys are scrambled with a key that lives in the phone's own secure storage.
 * That key can never be read out, so the scrambled text on disk is useless
 * without this exact phone. Nothing here is ever sent anywhere except straight
 * to Coinbase.
 */
public final class Store {

    private static final String PREFS = "phonebot";
    private static final String KEY_ALIAS = "phonebot-exchange-keys";
    private static final int MAX_TRADES = 200;

    private static Store instance;

    private final SharedPreferences prefs;

    private Store(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized Store get(Context context) {
        if (instance == null) {
            instance = new Store(context);
        }
        return instance;
    }

    // ------------------------------------------------------------ settings

    public String text(String key, String fallback) {
        String value = prefs.getString(key, null);
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return value.trim();
    }

    public void setText(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    public double number(String key, double fallback) {
        String raw = prefs.getString(key, null);
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        try {
            double value = Double.parseDouble(raw.trim());
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return fallback;
            }
            return value;
        } catch (NumberFormatException problem) {
            return fallback;
        }
    }

    public void setNumber(String key, double value) {
        prefs.edit().putString(key, String.valueOf(value)).apply();
    }

    public boolean flag(String key, boolean fallback) {
        String raw = prefs.getString(key, null);
        if (raw == null) {
            return fallback;
        }
        return "true".equals(raw);
    }

    public void setFlag(String key, boolean value) {
        prefs.edit().putString(key, String.valueOf(value)).apply();
    }

    // ------------------------------------------------------------ the keys

    public boolean hasKeys() {
        return loadKeys() != null;
    }

    public JSONObject loadKeys() {
        String stored = prefs.getString("keys", null);
        if (stored == null || stored.isEmpty()) {
            return null;
        }
        try {
            int split = stored.indexOf(':');
            if (split < 0) {
                return null;
            }
            byte[] iv = Base64.decode(stored.substring(0, split), Base64.NO_WRAP);
            byte[] body = Base64.decode(stored.substring(split + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(body);
            JSONObject data = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            if (data.optString("keyName", "").isEmpty() || data.optString("privateKey", "").isEmpty()) {
                return null;
            }
            return data;
        } catch (Exception problem) {
            return null;
        }
    }

    public void saveKeys(String keyName, String privateKey) throws Exception {
        JSONObject data = new JSONObject();
        data.put("keyName", keyName.trim());
        data.put("privateKey", privateKey.trim());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        byte[] body = cipher.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
        String packed = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                + ":"
                + Base64.encodeToString(body, Base64.NO_WRAP);
        prefs.edit().putString("keys", packed).apply();
    }

    public void forgetKeys() {
        prefs.edit().remove("keys").apply();
    }

    /** Keys for one named exchange, kept apart from the others. */
    public JSONObject loadKeysFor(String which) {
        String stored = prefs.getString("keys-" + which, null);
        if (stored == null || stored.isEmpty()) {
            return null;
        }
        try {
            int split = stored.indexOf(':');
            if (split < 0) {
                return null;
            }
            byte[] iv = Base64.decode(stored.substring(0, split), Base64.NO_WRAP);
            byte[] body = Base64.decode(stored.substring(split + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(body);
            JSONObject data = new JSONObject(new String(plain, StandardCharsets.UTF_8));
            if (data.optString("keyName", "").isEmpty() || data.optString("privateKey", "").isEmpty()) {
                return null;
            }
            return data;
        } catch (Exception problem) {
            return null;
        }
    }

    public void saveKeysFor(String which, String keyName, String privateKey) throws Exception {
        JSONObject data = new JSONObject();
        data.put("keyName", keyName.trim());
        data.put("privateKey", privateKey.trim());
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        byte[] body = cipher.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
        String packed = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                + ":"
                + Base64.encodeToString(body, Base64.NO_WRAP);
        prefs.edit().putString("keys-" + which, packed).apply();
    }

    public void forgetKeysFor(String which) {
        prefs.edit().remove("keys-" + which).apply();
    }

    private SecretKey secretKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey(KEY_ALIAS, null);
    }

    // ------------------------------------------------------------ trades

    public void addTrade(JSONObject trade) {
        JSONArray trades = readTrades();
        JSONArray next = new JSONArray();
        next.put(trade);
        for (int index = 0; index < trades.length() && index < MAX_TRADES - 1; index++) {
            JSONObject row = trades.optJSONObject(index);
            if (row != null) {
                next.put(row);
            }
        }
        prefs.edit().putString("trades", next.toString()).apply();
    }

    public JSONArray readTrades() {
        String raw = prefs.getString("trades", "");
        if (raw == null || raw.isEmpty()) {
            return new JSONArray();
        }
        try {
            return new JSONArray(raw);
        } catch (JSONException problem) {
            return new JSONArray();
        }
    }

    public void clearTrades() {
        prefs.edit().remove("trades").apply();
    }

    // ------------------------------------------------------------ running state

    public void saveState(JSONObject state) {
        prefs.edit().putString("state", state.toString()).apply();
    }

    public JSONObject readState() {
        String raw = prefs.getString("state", "");
        if (raw == null || raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (JSONException problem) {
            return new JSONObject();
        }
    }
}
