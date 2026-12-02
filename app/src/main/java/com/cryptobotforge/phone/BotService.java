package com.cryptobotforge.phone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Keeps the bot working while you use other apps or lock the phone.
 *
 * Android only lets work like this continue if a notification is on show, which
 * is why one appears whenever the bot is running. Pressing stop, or the stop
 * button on the notification, ends it.
 */
public class BotService extends Service {

    public static final String ACTION_START = "com.cryptobotforge.phone.START";
    public static final String ACTION_STOP = "com.cryptobotforge.phone.STOP";
    public static final String ACTION_UPDATE = "com.cryptobotforge.phone.UPDATE";

    private static final String CHANNEL = "phonebot-running";
    private static final int NOTIFICATION_ID = 4211;

    private static final double FEE_RATE = 0.006;
    private static final double MIN_ORDER = 1.0;
    private static final long COOLDOWN_MILLIS = 60000L;

    private volatile boolean running = false;
    private Thread worker;
    private Store store;
    private long lastTradeAt = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        store = Store.get(this);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        store = Store.get(this);
        String action = intent == null ? ACTION_START : intent.getAction();

        if (ACTION_STOP.equals(action)) {
            stopRunning("You pressed stop.");
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification("Getting ready", "Checking the market"));

        if (!running) {
            running = true;
            store.setFlag("running", true);
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "phonebot");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        store.setFlag("running", false);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------ the loop

    private void loop() {
        while (running) {
            try {
                tick();
            } catch (Exception problem) {
                String message = problem.getMessage();
                setError(message == null || message.isEmpty() ? "Something unexpected happened." : message);
            }
            rest((int) store.number("refreshSeconds", 30));
        }
    }

    private void rest(int seconds) {
        int wait = Math.max(10, Math.min(seconds, 300));
        for (int index = 0; index < wait; index++) {
            if (!running) {
                return;
            }
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException problem) {
                return;
            }
        }
    }

    private void tick() throws Exception {
        String symbol = store.text("symbol", "BTC-USD");
        String product = symbol.replace("/", "-").replace("_", "-").toUpperCase(Locale.US);
        String timeframe = store.text("timeframe", "1h");
        String strategy = store.text("strategy", "ma_crossover");
        String mode = store.text("mode", "practice");

        double orderSize = store.number("orderSize", 10);
        double stopPct = store.number("stopLossPct", 2);
        double targetPct = store.number("takeProfitPct", 4);
        double dailyPct = store.number("maxDailyLossPct", 5);

        List<Double> closes = ("kraken".equals(store.text("exchange", "coinbase")) ? Kraken.closes(product, timeframe, 250) : Coinbase.closes(product, timeframe, 250));
        double price = closes.get(closes.size() - 1).doubleValue();

        JSONObject state = store.readState();
        state.put("error", "");
        JSONObject position = state.optJSONObject("position");
        double reference = state.optDouble("reference", store.number("startingBalance", 1000));
        if (reference <= 0) {
            reference = store.number("startingBalance", 1000);
        }
        state.put("price", price);
        state.put("reference", reference);

        updateNotification(
                Strategy.label(strategy),
                product + " at " + money(price) + " - " + ("live".equals(mode) ? "real money" : "practice"));

        if (dailyPct > 0 && todayProfit() <= -(reference * dailyPct / 100.0)) {
            store.saveState(state);
            stopRunning("The daily loss limit was reached, so the bot stopped for today.");
            return;
        }

        Strategy.Params params = new Strategy.Params();

        if (position != null) {
            double entry = position.optDouble("entry", price);
            double stopPrice = position.optDouble("stop", entry * (1 - stopPct / 100.0));
            double targetPrice = position.optDouble("target", entry * (1 + targetPct / 100.0));

            if (price <= stopPrice) {
                close(state, position, price, mode, "The stop loss was reached at " + money(price) + ".");
            } else if (price >= targetPrice) {
                close(state, position, price, mode, "The profit target was reached at " + money(price) + ".");
            } else {
                String[] answer = Strategy.decide(strategy, closes, position, params);
                state.put("signal", answer[1]);
                if ("sell".equals(answer[0])) {
                    close(state, position, price, mode, answer[1]);
                }
            }
        } else {
            String[] answer = Strategy.decide(strategy, closes, null, params);
            state.put("signal", answer[1]);
            if ("buy".equals(answer[0])) {
                open(state, product, price, orderSize, stopPct, targetPct, mode, answer[1]);
            }
        }

        state.put("lastCheck", System.currentTimeMillis());
        store.saveState(state);
        announce();
    }

    private void open(JSONObject state, String product, double price, double orderSize,
                      double stopPct, double targetPct, String mode, String reason) throws Exception {
        if (orderSize < MIN_ORDER) {
            setError("The amount per trade is too small. Set it to at least " + money(MIN_ORDER) + ".");
            return;
        }
        if (price <= 0) {
            return;
        }
        if (System.currentTimeMillis() - lastTradeAt < COOLDOWN_MILLIS) {
            return;
        }

        String quote = quoteOf(product);
        double available = state.optDouble("quote", 0);

        if ("live".equals(mode)) {
            JSONObject keys = store.loadKeysFor(store.text("exchange", "coinbase"));
            if (keys == null) {
                stopRunning("The saved keys could not be read, so real trading stopped.");
                return;
            }
            available = "kraken".equals(store.text("exchange", "coinbase"))
                    ? Kraken.balance(quote, keys.optString("keyName"), keys.optString("privateKey"))
                    : Coinbase.balance(quote, keys.optString("keyName"), keys.optString("privateKey"));
            if (available < orderSize) {
                setError("Your " + ("kraken".equals(store.text("exchange", "coinbase")) ? "Kraken" : "Coinbase") + " " + quote + " balance is " + money(available)
                        + ", which is less than one trade of " + money(orderSize) + ".");
                return;
            }
            if ("kraken".equals(store.text("exchange", "coinbase"))) {
                Kraken.marketBuy(product, orderSize, keys.optString("keyName"), keys.optString("privateKey"));
            } else {
                Coinbase.marketBuy(product, orderSize, keys.optString("keyName"), keys.optString("privateKey"));
            }
            state.put("quote", available - orderSize);
        } else {
            if (available <= 0) {
                available = state.optDouble("reference", store.number("startingBalance", 1000));
            }
            if (available < orderSize) {
                setError("The practice balance is used up. Add to the starting balance or lower the amount per trade.");
                stopRunning("The practice balance was used up, so the bot stopped.");
                return;
            }
            state.put("quote", available - orderSize);
        }

        double fee = orderSize * FEE_RATE;
        double quantity = (orderSize - fee) / price;

        JSONObject opened = new JSONObject();
        opened.put("quantity", quantity);
        opened.put("entry", price);
        opened.put("stop", price * (1 - stopPct / 100.0));
        opened.put("target", price * (1 + targetPct / 100.0));
        opened.put("openedAt", System.currentTimeMillis());
        opened.put("reason", reason);
        opened.put("product", product);
        state.put("position", opened);
        state.put("base", state.optDouble("base", 0) + quantity);

        String said = "Bought " + amount(quantity) + " " + baseOf(product) + " at " + money(price) + ".";
        state.put("lastAction", said);
        state.put("error", "");
        record(product, "buy", quantity, price, orderSize, fee, mode, reason, 0);
        lastTradeAt = System.currentTimeMillis();
    }

    private void close(JSONObject state, JSONObject position, double price, String mode, String reason) throws Exception {
        double quantity = position.optDouble("quantity", 0);
        double entry = position.optDouble("entry", price);
        if (quantity <= 0 || price <= 0) {
            return;
        }

        String product = position.optString("product", "");
        if (product.isEmpty()) {
            product = store.text("symbol", "BTC-USD").replace("/", "-").replace("_", "-").toUpperCase(Locale.US);
        }

        if ("live".equals(mode)) {
            JSONObject keys = store.loadKeysFor(store.text("exchange", "coinbase"));
            if (keys == null) {
                stopRunning("The saved keys could not be read, so real trading stopped.");
                return;
            }
            if ("kraken".equals(store.text("exchange", "coinbase"))) {
                Kraken.marketSell(product, quantity, keys.optString("keyName"), keys.optString("privateKey"));
            } else {
                Coinbase.marketSell(product, quantity, keys.optString("keyName"), keys.optString("privateKey"));
            }
        }

        double fee = quantity * price * FEE_RATE;
        double profit = (price - entry) * quantity - fee;

        state.put("quote", state.optDouble("quote", 0) + quantity * price * (1 - FEE_RATE));
        state.put("base", Math.max(0, state.optDouble("base", 0) - quantity));
        state.remove("position");

        String said = "Sold " + amount(quantity) + " " + baseOf(product) + " at " + money(price)
                + " for " + (profit >= 0 ? "a profit of " : "a loss of ") + money(Math.abs(profit)) + ".";
        state.put("lastAction", said);
        state.put("error", "");
        record(product, "sell", quantity, price, quantity * price, fee, mode, reason, profit);
        lastTradeAt = System.currentTimeMillis();
    }

    // ------------------------------------------------------------ records

    private void record(String product, String side, double quantity, double price, double quote,
                        double fee, String mode, String reason, double profit) {
        JSONObject trade = new JSONObject();
        try {
            trade.put("product", product);
            trade.put("side", side);
            trade.put("quantity", quantity);
            trade.put("price", price);
            trade.put("quote", quote);
            trade.put("fee", fee);
            trade.put("mode", mode);
            trade.put("reason", reason);
            trade.put("profit", profit);
            trade.put("at", System.currentTimeMillis());
        } catch (Exception problem) {
            return;
        }
        store.addTrade(trade);
    }

    private double todayProfit() {
        JSONArray trades = store.readTrades();
        Calendar today = Calendar.getInstance();
        double total = 0;
        for (int index = 0; index < trades.length(); index++) {
            JSONObject trade = trades.optJSONObject(index);
            if (trade == null) {
                continue;
            }
            Calendar when = Calendar.getInstance();
            when.setTimeInMillis(trade.optLong("at", 0));
            if (when.get(Calendar.YEAR) == today.get(Calendar.YEAR)
                    && when.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) {
                total += trade.optDouble("profit", 0);
            }
        }
        return total;
    }

    // ------------------------------------------------------------ notices

    private void setError(String message) {
        try {
            JSONObject state = store.readState();
            state.put("error", message);
            state.put("lastCheck", System.currentTimeMillis());
            store.saveState(state);
        } catch (Exception problem) {
            return;
        }
        updateNotification("Having trouble", message);
        announce();
    }

    private void stopRunning(String reason) {
        running = false;
        store.setFlag("running", false);
        try {
            JSONObject state = store.readState();
            state.put("stoppedReason", reason);
            state.put("lastCheck", System.currentTimeMillis());
            store.saveState(state);
        } catch (Exception problem) {
            return;
        }
        announce();
        stopForeground(true);
        stopSelf();
    }

    private void announce() {
        Intent intent = new Intent(ACTION_UPDATE);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    private void createChannel() {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "Bot running", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Shows while the bot is checking the market.");
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(String title, String text) {
        Notification.Builder builder = new Notification.Builder(this, CHANNEL);
        builder.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true);
        return builder.build();
    }

    private void updateNotification(String title, String text) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        manager.notify(NOTIFICATION_ID, buildNotification(title, text));
    }

    // ------------------------------------------------------------ small helpers

    private static String quoteOf(String product) {
        int dash = product.lastIndexOf('-');
        return dash > 0 ? product.substring(dash + 1) : "USD";
    }

    private static String baseOf(String product) {
        int dash = product.lastIndexOf('-');
        return dash > 0 ? product.substring(0, dash) : product;
    }

    private static String money(double value) {
        double size = Math.abs(value);
        if (size > 0 && size < 1) {
            return String.format(Locale.US, "%.6f", value);
        }
        if (size > 0 && size < 100) {
            return String.format(Locale.US, "%.4f", value);
        }
        return String.format(Locale.US, "%,.2f", value);
    }

    private static String amount(double value) {
        String text = String.format(Locale.US, "%.8f", value);
        while (text.contains(".") && (text.endsWith("0") || text.endsWith("."))) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }
}
