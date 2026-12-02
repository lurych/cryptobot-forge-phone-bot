package com.cryptobotforge.phone;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;

/**
 * Talks to Kraken. Prices need no key, which is why the app can show live
 * Kraken prices and run in practice mode before you have entered anything.
 * The account side (balance, orders) signs each request with your key.
 */
public final class Kraken {

    private static final String BASE = "https://api.kraken.com";

    private static final Map<String, String> PAIRS = new HashMap<String, String>();

    private Kraken() {
    }

    // ------------------------------------------------------------ prices

    public static List<Double> closes(String product, String timeframe, int limit) throws Exception {
        String pair = pairFor(product);
        JSONObject answer = call("/0/public/OHLC?pair=" + pair + "&interval=" + interval(timeframe));
        JSONArray rows = firstArray(answer.optJSONObject("result"));
        if (rows == null || rows.length() == 0) {
            throw new Exception(explain(answer, product));
        }
        int wanted = Math.max(5, limit);
        int from = Math.max(0, rows.length() - wanted);
        List<Double> closes = new ArrayList<Double>();
        for (int index = from; index < rows.length(); index++) {
            JSONArray row = rows.optJSONArray(index);
            if (row == null || row.length() < 5) {
                continue;
            }
            double value = number(row.optString(4, "0"));
            if (value > 0) {
                closes.add(Double.valueOf(value));
            }
        }
        if (closes.isEmpty()) {
            throw new Exception("No prices came back from Kraken for " + product
                    + ". Check the market name, for example BTC-USD.");
        }
        return closes;
    }

    public static double price(String product) throws Exception {
        String pair = pairFor(product);
        JSONObject answer = call("/0/public/Ticker?pair=" + pair);
        JSONObject result = answer.optJSONObject("result");
        JSONObject entry = result == null ? null : firstObject(result);
        if (entry == null) {
            throw new Exception(explain(answer, product));
        }
        JSONArray last = entry.optJSONArray("c");
        double value = last == null || last.length() == 0 ? 0 : number(last.optString(0, "0"));
        if (value <= 0) {
            throw new Exception("Kraken did not give a price for " + product
                    + ". Check the market name, for example BTC-USD or SOL-USD.");
        }
        return value;
    }

    /** The last few hours of prices for one market, oldest first, for the chart. */
    public static List<Double> chart(String product) throws Exception {
        return closes(product, "5m", 72);
    }

    // ------------------------------------------------------------ your account

    /** How much of one currency (for example USD) the Kraken account holds. */
    public static double balance(String currency, String keyName, String secret) throws Exception {
        JSONObject answer = signed("/0/private/Balance", "", keyName, secret);
        complain(answer, "read your balance");
        JSONObject result = answer.optJSONObject("result");
        if (result == null) {
            return 0;
        }
        String wanted = plainName(currency);
        Iterator<String> names = result.keys();
        while (names.hasNext()) {
            String name = names.next();
            if (wanted.equals(plainName(name))) {
                return number(result.optString(name, "0"));
            }
        }
        return 0;
    }

    /** Spends an amount of the quote currency (for example USD) on the market. */
    public static void marketBuy(String product, double quoteSize, String keyName, String secret) throws Exception {
        String body = "pair=" + pairFor(product)
                + "&type=buy&ordertype=market&oflags=viqc"
                + "&volume=" + plainNumber(quoteSize);
        JSONObject answer = signed("/0/private/AddOrder", body, keyName, secret);
        complain(answer, "place your buy");
    }

    /** Sells an amount of the coin itself on the market. */
    public static void marketSell(String product, double baseSize, String keyName, String secret) throws Exception {
        String body = "pair=" + pairFor(product)
                + "&type=sell&ordertype=market"
                + "&volume=" + plainNumber(baseSize);
        JSONObject answer = signed("/0/private/AddOrder", body, keyName, secret);
        complain(answer, "place your sell");
    }

    private static void complain(JSONObject answer, String what) throws Exception {
        JSONArray errors = answer.optJSONArray("error");
        if (errors == null || errors.length() == 0) {
            return;
        }
        String reason = errors.optString(0, "no reason given");
        if (reason.contains("EAPI:Invalid key")) {
            throw new Exception("Kraken does not recognise that key. Check the key on the Setup screen.");
        }
        if (reason.contains("EAPI:Invalid signature")) {
            throw new Exception("Kraken rejected the private key. Paste it again on the Setup screen, it must be the long private key, not the API key.");
        }
        if (reason.contains("EAPI:Invalid nonce")) {
            throw new Exception("Kraken says the request was out of order. Wait a few seconds and try again.");
        }
        if (reason.contains("EOrder:Insufficient funds")) {
            throw new Exception("Not enough funds on Kraken for that order.");
        }
        if (reason.contains("EAPI:Invalid permission")) {
            throw new Exception("That Kraken key is missing a permission. It needs query funds and create and modify orders.");
        }
        throw new Exception("Kraken could not " + what + ": " + reason);
    }

    // ------------------------------------------------------------ the plumbing

    private static JSONObject signed(String path, String body, String keyName, String secret) throws Exception {
        long nonce = System.currentTimeMillis() * 1000L;
        String postdata = "nonce=" + nonce + (body.isEmpty() ? "" : "&" + body);
        byte[] key = android.util.Base64.decode(secret.trim(), android.util.Base64.DEFAULT);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest((String.valueOf(nonce) + postdata).getBytes(StandardCharsets.UTF_8));
        byte[] pathBytes = path.getBytes(StandardCharsets.UTF_8);
        byte[] message = new byte[pathBytes.length + hashed.length];
        System.arraycopy(pathBytes, 0, message, 0, pathBytes.length);
        System.arraycopy(hashed, 0, message, pathBytes.length, hashed.length);
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(key, "HmacSHA512"));
        String sign = android.util.Base64.encodeToString(mac.doFinal(message), android.util.Base64.NO_WRAP);
        return post(path, postdata, keyName, sign);
    }

    private static JSONObject post(String path, String postdata, String keyName, String sign) throws Exception {
        HttpsURLConnection connection = null;
        try {
            connection = (HttpsURLConnection) new URL(BASE + path).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(25000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("API-Key", keyName);
            connection.setRequestProperty("API-Sign", sign);
            connection.setRequestProperty("User-Agent", "CryptoBotForge/1.0");
            connection.setDoOutput(true);
            OutputStream out = connection.getOutputStream();
            out.write(postdata.getBytes(StandardCharsets.UTF_8));
            out.close();
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String text = read(stream);
            if (text.isEmpty()) {
                throw new Exception("Kraken did not answer (code " + status + ").");
            }
            return new JSONObject(text);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String plainName(String name) {
        String plain = String.valueOf(name).trim().toUpperCase(Locale.US);
        if (plain.length() > 3 && (plain.startsWith("Z") || plain.startsWith("X"))) {
            plain = plain.substring(1);
        }
        return "BTC".equals(plain) ? "XBT" : plain;
    }

    private static String plainNumber(double value) {
        return String.format(Locale.US, "%.8f", value);
    }

    private static String pairFor(String product) throws Exception {
        String wanted = squash(product);
        String cached = PAIRS.get(wanted);
        if (cached != null) {
            return cached;
        }
        JSONObject answer = call("/0/public/AssetPairs");
        JSONObject result = answer.optJSONObject("result");
        if (result != null) {
            Iterator<String> names = result.keys();
            while (names.hasNext()) {
                String key = names.next();
                JSONObject info = result.optJSONObject(key);
                if (info == null) {
                    continue;
                }
                if (wanted.equals(squash(info.optString("wsname", "")))
                        || wanted.equals(squash(info.optString("altname", "")))) {
                    PAIRS.put(wanted, key);
                    return key;
                }
            }
        }
        return product.trim().toUpperCase(Locale.US).replace("-", "");
    }

    private static String squash(String name) {
        return name.toUpperCase(Locale.US)
                .replace("/", "")
                .replace("-", "")
                .replace("_", "")
                .replace("XBT", "BTC");
    }

    private static JSONArray firstArray(JSONObject result) {
        if (result == null) {
            return null;
        }
        Iterator<String> names = result.keys();
        while (names.hasNext()) {
            String name = names.next();
            JSONArray found = result.optJSONArray(name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static JSONObject firstObject(JSONObject result) {
        Iterator<String> names = result.keys();
        while (names.hasNext()) {
            JSONObject found = result.optJSONObject(names.next());
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String interval(String timeframe) {
        if ("1m".equals(timeframe)) {
            return "1";
        }
        if ("5m".equals(timeframe)) {
            return "5";
        }
        if ("15m".equals(timeframe)) {
            return "15";
        }
        if ("30m".equals(timeframe)) {
            return "30";
        }
        if ("2h".equals(timeframe)) {
            return "60";
        }
        if ("6h".equals(timeframe)) {
            return "240";
        }
        if ("1d".equals(timeframe)) {
            return "1440";
        }
        return "60";
    }

    private static String explain(JSONObject answer, String product) {
        JSONArray errors = answer.optJSONArray("error");
        if (errors != null && errors.length() > 0) {
            return "Kraken would not give prices for " + product + ": " + errors.optString(0, "");
        }
        return "Kraken did not answer for " + product
                + ". Check the market name, for example BTC-USD.";
    }

    private static double number(String text) {
        try {
            return Double.parseDouble(String.valueOf(text).trim());
        } catch (Exception problem) {
            return 0;
        }
    }

    private static JSONObject call(String path) throws Exception {
        HttpsURLConnection connection = null;
        try {
            connection = (HttpsURLConnection) new URL(BASE + path).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(25000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "CryptoBotForge/1.0");
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String body = read(stream);
            if (body.isEmpty()) {
                throw new Exception("Kraken did not answer (code " + status + ").");
            }
            return new JSONObject(body);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String read(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder text = new StringBuilder();
        String line = reader.readLine();
        while (line != null) {
            text.append(line);
            line = reader.readLine();
        }
        reader.close();
        return text.toString();
    }
}
