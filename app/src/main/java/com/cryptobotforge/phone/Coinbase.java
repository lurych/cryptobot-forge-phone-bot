package com.cryptobotforge.phone;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.net.ssl.HttpsURLConnection;

import android.util.Base64;

/**
 * The only thing in the app that talks to Coinbase.
 *
 * Price history needs no keys at all, which is why the app can show live prices
 * and run in practice mode before you have entered anything. Anything that
 * touches your account is signed with your own key on this phone.
 */
public final class Coinbase {

    private static final String HOST = "api.coinbase.com";

    private Coinbase() {
    }

    // ------------------------------------------------------------ prices

    public static List<Double> closes(String product, String timeframe, int limit) throws Exception {
        String path = "/api/v3/brokerage/market/products/" + product + "/candles"
                + "?granularity=" + granularity(timeframe)
                + "&limit=" + limit;
        JSONObject answer = call("GET", path, null, null, null);
        JSONArray rows = answer.optJSONArray("candles");
        List<Double> closes = new ArrayList<Double>();
        if (rows != null) {
            for (int index = rows.length() - 1; index >= 0; index--) {
                JSONObject row = rows.optJSONObject(index);
                if (row == null) {
                    continue;
                }
                double value = number(row.optString("close", "0"));
                if (value > 0) {
                    closes.add(Double.valueOf(value));
                }
            }
        }
        if (closes.isEmpty()) {
            throw new Exception("No prices came back from Coinbase for " + product + ". Check the market name, for example BTC-USD.");
        }
        return closes;
    }

    /**
     * The price right now for a market, like BTC-USD. Needs no keys, so it works
     * before anything is entered and in practice mode.
     */
    public static double price(String product) throws Exception {
        String path = "/api/v3/brokerage/market/products/" + product;
        JSONObject answer = call("GET", path, null, null, null);
        double value = number(answer.optString("price", "0"));
        if (value <= 0) {
            throw new Exception("Coinbase did not give a price for " + product
                    + ". Check the market name, for example BTC-USD or SOL-USD.");
        }
        return value;
    }

    /** The last few hours of prices for one market, oldest first, for the chart. */
    public static List<Double> chart(String product) throws Exception {
        return closes(product, "5m", 72);
    }

    private static String granularity(String timeframe) {
        if ("1m".equals(timeframe)) {
            return "ONE_MINUTE";
        }
        if ("5m".equals(timeframe)) {
            return "FIVE_MINUTE";
        }
        if ("15m".equals(timeframe)) {
            return "FIFTEEN_MINUTE";
        }
        if ("30m".equals(timeframe)) {
            return "THIRTY_MINUTE";
        }
        if ("2h".equals(timeframe)) {
            return "TWO_HOUR";
        }
        if ("6h".equals(timeframe)) {
            return "SIX_HOUR";
        }
        if ("1d".equals(timeframe)) {
            return "ONE_DAY";
        }
        return "ONE_HOUR";
    }

    // ------------------------------------------------------------ your account

    public static double balance(String currency, String keyName, String pem) throws Exception {
        JSONObject answer = call("GET", "/api/v3/brokerage/accounts?limit=250", null, keyName, pem);
        JSONArray accounts = answer.optJSONArray("accounts");
        if (accounts == null) {
            return 0;
        }
        for (int index = 0; index < accounts.length(); index++) {
            JSONObject account = accounts.optJSONObject(index);
            if (account == null) {
                continue;
            }
            if (!currency.equalsIgnoreCase(account.optString("currency", ""))) {
                continue;
            }
            JSONObject available = account.optJSONObject("available_balance");
            if (available == null) {
                return 0;
            }
            return number(available.optString("value", "0"));
        }
        return 0;
    }

    public static void marketBuy(String product, double quoteSize, String keyName, String pem) throws Exception {
        JSONObject settings = new JSONObject();
        settings.put("quote_size", String.format(Locale.US, "%.2f", quoteSize));
        JSONObject configuration = new JSONObject();
        configuration.put("market_market_ioc", settings);
        JSONObject order = new JSONObject();
        order.put("client_order_id", UUID.randomUUID().toString());
        order.put("product_id", product);
        order.put("side", "BUY");
        order.put("order_configuration", configuration);
        JSONObject answer = call("POST", "/api/v3/brokerage/orders", order, keyName, pem);
        if (!answer.optBoolean("success", true)) {
            throw new Exception("Coinbase would not place the buy order: " + detail(answer));
        }
    }

    public static void marketSell(String product, double baseSize, String keyName, String pem) throws Exception {
        JSONObject settings = new JSONObject();
        settings.put("base_size", String.format(Locale.US, "%.8f", baseSize));
        JSONObject configuration = new JSONObject();
        configuration.put("market_market_ioc", settings);
        JSONObject order = new JSONObject();
        order.put("client_order_id", UUID.randomUUID().toString());
        order.put("product_id", product);
        order.put("side", "SELL");
        order.put("order_configuration", configuration);
        JSONObject answer = call("POST", "/api/v3/brokerage/orders", order, keyName, pem);
        if (!answer.optBoolean("success", true)) {
            throw new Exception("Coinbase would not place the sell order: " + detail(answer));
        }
    }

    private static String detail(JSONObject answer) {
        String text = answer.optString("error_response", "");
        if (text.isEmpty()) {
            text = answer.optString("message", "");
        }
        if (text.isEmpty()) {
            text = answer.optString("error", "");
        }
        if (text.isEmpty()) {
            return "no reason was given";
        }
        return text;
    }

    // ------------------------------------------------------------ the request itself

    private static JSONObject call(String method, String path, JSONObject body, String keyName, String pem) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL("https://" + HOST + path).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(25000);
        connection.setRequestProperty("Accept", "application/json");
        if (keyName != null && pem != null) {
            connection.setRequestProperty("Authorization", "Bearer " + jwt(keyName, pem, method, path));
        }
        if (body != null) {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setFixedLengthStreamingMode(payload.length);
            OutputStream stream = connection.getOutputStream();
            stream.write(payload);
            stream.flush();
            stream.close();
        }

        int status = connection.getResponseCode();
        InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        StringBuilder text = new StringBuilder();
        if (input != null) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            String line = reader.readLine();
            while (line != null) {
                text.append(line);
                line = reader.readLine();
            }
            reader.close();
        }
        connection.disconnect();

        JSONObject answer;
        try {
            answer = text.length() == 0 ? new JSONObject() : new JSONObject(text.toString());
        } catch (JSONException problem) {
            answer = new JSONObject();
        }
        if (status >= 400) {
            throw new Exception(friendly(status, answer));
        }
        return answer;
    }

    private static String friendly(int status, JSONObject answer) {
        String said = detail(answer);
        if (status == 401) {
            return "Coinbase did not accept those keys. Check that the key name and the private key came from the same key, and that the key was made with the ECDSA option.";
        }
        if (status == 403) {
            return "Coinbase refused the request because this key is not allowed to do it. Make a new key with view and trade permission, then save it here again.";
        }
        if (status == 404) {
            return "Coinbase could not find that market. Check the market name, for example BTC-USD.";
        }
        if (status == 429) {
            return "Coinbase is asking the app to slow down. It will try again on the next check.";
        }
        if (status >= 500) {
            return "Coinbase is having trouble right now. The app will try again on the next check.";
        }
        return "Coinbase said: " + said + " (code " + status + ").";
    }

    // ------------------------------------------------------------ signing

    public static String jwt(String keyName, String pem, String method, String path) throws Exception {
        long now = System.currentTimeMillis() / 1000L;

        JSONObject header = new JSONObject();
        header.put("alg", "ES256");
        header.put("typ", "JWT");
        header.put("kid", keyName);
        header.put("nonce", nonce());

        JSONObject payload = new JSONObject();
        payload.put("sub", keyName);
        payload.put("iss", "cdp");
        payload.put("nbf", now);
        payload.put("exp", now + 120);
        payload.put("uri", method + " " + HOST + path);

        String signing = encode(header.toString().getBytes(StandardCharsets.UTF_8))
                + "."
                + encode(payload.toString().getBytes(StandardCharsets.UTF_8));

        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(privateKey(pem));
        signature.update(signing.getBytes(StandardCharsets.UTF_8));
        byte[] raw = derToRaw(signature.sign());
        if (raw == null) {
            throw new Exception("The signature could not be read, so the request was not sent.");
        }
        return signing + "." + encode(raw);
    }

    private static String encode(byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String nonce() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder text = new StringBuilder();
        for (byte value : bytes) {
            text.append(String.format(Locale.US, "%02x", value & 0xff));
        }
        return text.toString();
    }

    private static PrivateKey privateKey(String pem) throws Exception {
        StringBuilder builder = new StringBuilder();
        boolean pkcs8 = pem.contains("BEGIN PRIVATE KEY");
        String[] lines = pem.split("[\\r\\n]+");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("-----")) {
                continue;
            }
            builder.append(trimmed);
        }
        if (builder.length() == 0) {
            throw new Exception("That private key is empty. Paste the whole key, including the BEGIN and END lines.");
        }

        byte[] raw;
        try {
            raw = Base64.decode(builder.toString(), Base64.DEFAULT);
        } catch (IllegalArgumentException problem) {
            throw new Exception("That private key could not be read. Copy it again straight from Coinbase, with nothing added.");
        }

        if (pkcs8) {
            return KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(raw));
        }

        byte[] scalar = sec1Scalar(raw);
        if (scalar == null) {
            throw new Exception("That private key could not be read. Copy it again straight from Coinbase, with nothing added.");
        }
        AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
        parameters.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec spec = parameters.getParameterSpec(ECParameterSpec.class);
        return KeyFactory.getInstance("EC")
                .generatePrivate(new ECPrivateKeySpec(new BigInteger(1, scalar), spec));
    }

    /** Pulls the private number out of a key file that starts with BEGIN EC PRIVATE KEY. */
    private static byte[] sec1Scalar(byte[] der) {
        if (der == null || der.length < 8) {
            return null;
        }
        int at = 0;
        if ((der[at] & 0xff) != 0x30) {
            return null;
        }
        at++;
        int lengthByte = der[at] & 0xff;
        at++;
        if ((lengthByte & 0x80) != 0) {
            at += lengthByte & 0x7f;
        }
        if (at + 2 > der.length) {
            return null;
        }
        if ((der[at] & 0xff) == 0x02) {
            at++;
            int length = der[at] & 0xff;
            at++;
            at += length;
        }
        if (at + 2 > der.length) {
            return null;
        }
        if ((der[at] & 0xff) != 0x04) {
            return null;
        }
        at++;
        int length = der[at] & 0xff;
        at++;
        if ((length & 0x80) != 0) {
            int extra = length & 0x7f;
            length = 0;
            for (int index = 0; index < extra; index++) {
                length = (length << 8) | (der[at] & 0xff);
                at++;
            }
        }
        if (length <= 0 || at + length > der.length) {
            return null;
        }
        byte[] scalar = new byte[length];
        System.arraycopy(der, at, scalar, 0, length);
        return scalar;
    }

    /** Android signs in one shape and the JWT needs another, so the two numbers are unpacked. */
    private static byte[] derToRaw(byte[] der) {
        if (der == null || der.length < 8) {
            return null;
        }
        int at = 0;
        if ((der[at] & 0xff) != 0x30) {
            return null;
        }
        at++;
        int lengthByte = der[at] & 0xff;
        at++;
        if ((lengthByte & 0x80) != 0) {
            at += lengthByte & 0x7f;
        }
        if (at + 2 > der.length || (der[at] & 0xff) != 0x02) {
            return null;
        }
        at++;
        int firstLength = der[at] & 0xff;
        at++;
        int firstAt = at;
        at += firstLength;
        if (at + 2 > der.length || (der[at] & 0xff) != 0x02) {
            return null;
        }
        at++;
        int secondLength = der[at] & 0xff;
        at++;
        int secondAt = at;

        byte[] raw = new byte[64];
        copyPadded(der, firstAt, firstLength, raw, 0);
        copyPadded(der, secondAt, secondLength, raw, 32);
        return raw;
    }

    private static void copyPadded(byte[] source, int from, int length, byte[] target, int targetAt) {
        int start = from;
        int size = length;
        while (size > 32 && (source[start] & 0xff) == 0) {
            start++;
            size--;
        }
        if (size > 32) {
            start += size - 32;
            size = 32;
        }
        if (size < 0) {
            size = 0;
        }
        System.arraycopy(source, start, target, targetAt + (32 - size), size);
    }

    private static double number(String raw) {
        try {
            double value = Double.parseDouble(raw.trim());
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return 0;
            }
            return value;
        } catch (NumberFormatException problem) {
            return 0;
        }
    }
}
