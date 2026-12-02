package com.cryptobotforge.phone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

/**
 * The whole app on one screen: what the bot is doing, your keys, the trade
 * history and the settings. Four tabs, all plain and readable on a phone.
 */
public class MainActivity extends Activity {

    private static final int BACK = 0xFF0B0D10;
    private static final int CARD = 0xFF16191F;
    private static final int LINE = 0xFF252A33;
    private static final int TEXT = 0xFFF2F4F8;
    private static final int MUTED = 0xFF98A2B3;
    private static final int ACCENT = 0xFF876AFF;
    private static final int GOOD = 0xFF00A770;
    private static final int BAD = 0xFFF23D5D;
    private static final int WARN = 0xFFC97600;

    private static final String APP_VERSION = "1.3";

    private Store store;
    private LinearLayout content;
    private TextView tabBot;
    private TextView tabKeys;
    private TextView tabTrades;
    private TextView tabSetup;
    private int tab = 0;
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (tab == 0) {
                refreshMarket(product());
            }
            ticker.postDelayed(this, 20000);
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (tab == 0) {
                showBot();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = Store.get(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACK);

        root.addView(header());
        root.addView(tabBar());

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(28));
        scroll.addView(content);
        root.addView(scroll);

        setContentView(root);
        try {
            askForNotifications();
        } catch (Throwable ignored) {
            // asking for notifications is optional; never let it stop the screen
        }
        try {
            showBot();
        } catch (Throwable problem) {
            showProblem(problem);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(BotService.ACTION_UPDATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
        refresh();
        ticker.removeCallbacks(tick);
        ticker.postDelayed(tick, 20000);
    }

    @Override
    protected void onPause() {
        try {
            unregisterReceiver(receiver);
        } catch (Exception problem) {
            // nothing to do: the screen was already closing
        }
        ticker.removeCallbacks(tick);
        super.onPause();
    }

    private void refresh() {
        if (tab == 0) {
            showBot();
        } else if (tab == 2) {
            showTrades();
        }
    }

    // ------------------------------------------------------------ the frame

    private View header() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(CARD);
        bar.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView title = label("Phone Bot " + APP_VERSION, 18, TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(title);

        boolean live = "live".equals(store.text("mode", "practice"));
        TextView chip = label(live ? "REAL MONEY" : "PRACTICE", 11, live ? BAD : GOOD, true);
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        chip.setBackground(rounded(live ? 0x33F23D5D : 0x3300A770, 999));
        bar.addView(chip);
        return bar;
    }

    private View tabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(BACK);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));

        tabBot = tabButton("Bot", 0);
        tabKeys = tabButton("Keys", 1);
        tabTrades = tabButton("Trades", 2);
        tabSetup = tabButton("Setup", 3);

        bar.addView(tabBot);
        bar.addView(tabKeys);
        bar.addView(tabTrades);
        bar.addView(tabSetup);
        return bar;
    }

    private TextView tabButton(String text, final int index) {
        TextView view = label(text, 14, MUTED, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(0, dp(12), 0, dp(12));
        view.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                choose(index);
            }
        });
        return view;
    }

    private void choose(int index) {
        tab = index;
        if (index == 0) {
            showBot();
        } else if (index == 1) {
            showKeys();
        } else if (index == 2) {
            showTrades();
        } else {
            showSetup();
        }
    }

    private void paintTabs() {
        tabBot.setTextColor(tab == 0 ? ACCENT : MUTED);
        tabKeys.setTextColor(tab == 1 ? ACCENT : MUTED);
        tabTrades.setTextColor(tab == 2 ? ACCENT : MUTED);
        tabSetup.setTextColor(tab == 3 ? ACCENT : MUTED);
    }

    // ------------------------------------------------------------ the bot

    private double livePrice = 0;
    private String livePriceFor = "";
    private String livePriceProblem = "";
    private long livePriceAt = 0;
    private boolean priceBusy = false;
    private List<Double> chartPoints = new ArrayList<Double>();
    private String chartPointsFor = "";
    private String chartProblemFor = "";
    private String chartProblem = "";
    private long chartAt = 0;

    private View logoBadge(int sizePixels) {
        Bitmap picture = logoBitmap(sizePixels);
        View badge;
        if (picture != null) {
            ImageView image = new ImageView(this);
            image.setImageBitmap(picture);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(rounded(CARD, 12));
            image.setClipToOutline(true);
            badge = image;
        } else {
            TextView mark = label("Bot", 11, ACCENT, true);
            mark.setGravity(Gravity.CENTER);
            mark.setBackground(rounded(CARD, 12));
            badge = mark;
        }
        badge.setLayoutParams(new LinearLayout.LayoutParams(sizePixels, sizePixels));
        return badge;
    }

    private void showBot() {
        paintTabs();
        content.removeAllViews();

        JSONObject state = store.readState();
        boolean running = store.flag("running", false);
        String mode = store.text("mode", "practice");
        String product = product();
        double price = product.equals(livePriceFor) ? livePrice : 0;
        JSONObject position = state.optJSONObject("position");
        double reference = state.optDouble("reference", store.number("startingBalance", 1000));
        double realised = realisedProfit();
        double unrealised = 0;
        if (position != null) {
            double entry = position.optDouble("entry", 0);
            double quantity = position.optDouble("quantity", 0);
            if (price > 0 && entry > 0) {
                unrealised = (price - entry) * quantity;
            }
        }
        double equity = reference + realised + unrealised;

        long lastCheck = state.optLong("lastCheck", 0);
        LinearLayout summary = card();
        summary.addView(label("What it is doing", 12, MUTED, true));
        summary.addView(label(plainSummary(running, product, position, price), 15, TEXT, false));
        summary.addView(label(lastCheck > 0
                ? "Last check " + ago(lastCheck)
                : "It has not checked the market yet.", 12, MUTED, false));
        content.addView(summary);

        LinearLayout status = card();
        LinearLayout statusTop = new LinearLayout(this);
        statusTop.setOrientation(LinearLayout.HORIZONTAL);
        statusTop.setGravity(Gravity.CENTER_VERTICAL);
        statusTop.addView(logoBadge(dp(48)));
        LinearLayout statusWords = new LinearLayout(this);
        statusWords.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams statusWordsParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statusWordsParams.leftMargin = dp(14);
        statusWords.setLayoutParams(statusWordsParams);
        statusWords.addView(label(running ? "Running" : "Stopped", 13, running ? GOOD : MUTED, true));
        statusWords.addView(label(product, 26, TEXT, true));
        statusTop.addView(statusWords);
        status.addView(statusTop);
        String priceLine;
        if (price > 0) {
            priceLine = money(price);
        } else if (product.equals(livePriceFor) && !livePriceProblem.isEmpty()) {
            priceLine = livePriceProblem;
        } else {
            priceLine = "Checking the price...";
        }
        status.addView(label(priceLine, 15, MUTED, false));
        content.addView(status);

        boolean chartReady = product.equals(chartPointsFor) && chartPoints.size() > 1;
        List<Double> shown = new ArrayList<Double>();
        if (chartReady) {
            shown.addAll(chartPoints);
            if (livePrice > 0 && product.equals(livePriceFor)) {
                shown.add(Double.valueOf(livePrice));
            }
        }
        double firstPoint = chartReady ? shown.get(0).doubleValue() : 0;
        double lastPoint = chartReady ? shown.get(shown.size() - 1).doubleValue() : 0;
        int chartColour = chartReady && lastPoint < firstPoint ? BAD : GOOD;

        LinearLayout chartCard = card();
        chartCard.addView(label("Last 6 hours", 12, MUTED, true));
        Sparkline spark = new Sparkline(this);
        spark.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(130)));
        spark.setPoints(shown, chartColour);
        chartCard.addView(spark);
        if (chartReady) {
            double change = lastPoint - firstPoint;
            double changePct = firstPoint > 0 ? change / firstPoint * 100 : 0;
            chartCard.addView(label(signed(change) + "   "
                    + String.format(Locale.US, "%.2f", changePct) + "% over the last 6 hours",
                    12, change >= 0 ? GOOD : BAD, false));
        } else if (product.equals(chartProblemFor) && !chartProblem.isEmpty()) {
            chartCard.addView(label(chartProblem, 12, MUTED, false));
        } else {
            chartCard.addView(label("Drawing the chart...", 12, MUTED, false));
        }
        content.addView(chartCard);

        LinearLayout numbers = card();
        numbers.addView(row("Account value", money(equity)));
        numbers.addView(row("Today", signed(todayProfit())));
        numbers.addView(row("Strategy", Strategy.label(store.text("strategy", "ma_crossover"))));
        numbers.addView(row("Mode", "live".equals(mode) ? "Real money" : "Practice"));
        content.addView(numbers);

        LinearLayout holding = card();
        holding.addView(label("Holding", 12, MUTED, true));
        if (position != null) {
            double quantity = position.optDouble("quantity", 0);
            double entry = position.optDouble("entry", 0);
            holding.addView(label(amount(quantity) + " " + baseOf(product), 16, TEXT, true));
            holding.addView(label("Bought at " + money(entry), 13, MUTED, false));
            holding.addView(label("Stop " + money(position.optDouble("stop", 0))
                    + "   Target " + money(position.optDouble("target", 0)), 13, MUTED, false));
        } else {
            holding.addView(label("Nothing at the moment.", 14, MUTED, false));
        }
        content.addView(holding);

        String signal = state.optString("signal", "");
        String action = state.optString("lastAction", "");
        if (!signal.isEmpty() || !action.isEmpty()) {
            LinearLayout thinking = card();
            thinking.addView(label("What it is thinking", 12, MUTED, true));
            if (!signal.isEmpty()) {
                thinking.addView(label(signal, 14, TEXT, false));
            }
            if (!action.isEmpty()) {
                thinking.addView(label(action, 14, GOOD, false));
            }
            content.addView(thinking);
        }

        String error = state.optString("error", "");
        String stopped = state.optString("stoppedReason", "");
        if (!error.isEmpty() || (!running && !stopped.isEmpty())) {
            LinearLayout problem = card();
            problem.addView(label("Worth knowing", 12, WARN, true));
            problem.addView(label(error.isEmpty() ? stopped : error, 14, TEXT, false));
            content.addView(problem);
        }

        content.addView(primary(running ? "Stop the bot" : "Start the bot", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                toggle();
            }
        }));

        content.addView(label("The bot keeps working while you use other apps or lock the phone, "
                + "as long as the notification is showing. Android may still stop it to save battery, "
                + "so check on it now and then.", 12, MUTED, false));

        refreshMarket(product);
    }

    private void refreshMarket(final String product) {
        if (priceBusy) return;
        long age = System.currentTimeMillis() - livePriceAt;
        if (product.equals(livePriceFor) && age < 15000) {
            return;
        }
        final boolean wantChart = !product.equals(chartPointsFor)
                || System.currentTimeMillis() - chartAt > 120000;
        priceBusy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                double found = 0;
                String problem = "";
                try {
                    found = ("kraken".equals(store.text("exchange", "coinbase")) ? Kraken.price(product) : Coinbase.price(product));
                    if (found <= 0) {
                        problem = exchangeName() + " has no price for " + product;
                    }
                } catch (Exception error) {
                    String message = error.getMessage();
                    problem = (message == null || message.trim().isEmpty())
                            ? "Could not reach " + exchangeName() + " just now" : message;
                }
                List<Double> candles = null;
                String chartIssue = "";
                if (wantChart) {
                    try {
                        candles = ("kraken".equals(store.text("exchange", "coinbase")) ? Kraken.chart(product) : Coinbase.chart(product));
                    } catch (Exception error) {
                        String message = error.getMessage();
                        chartIssue = (message == null || message.trim().isEmpty())
                                ? "Could not load the chart just now" : message;
                    }
                }
                final double got = found;
                final String issue = problem;
                final List<Double> chartGot = candles;
                final String chartMessage = chartIssue;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        priceBusy = false;
                        boolean changed = got != livePrice
                                || !product.equals(livePriceFor)
                                || !issue.equals(livePriceProblem);
                        livePrice = got;
                        livePriceFor = product;
                        livePriceProblem = issue;
                        livePriceAt = System.currentTimeMillis();
                        if (wantChart) {
                            chartAt = System.currentTimeMillis();
                            chartProblemFor = product;
                            chartProblem = chartMessage;
                            if (chartGot != null) {
                                chartPoints = chartGot;
                                chartPointsFor = product;
                            }
                        }
                        if ((changed || wantChart) && tab == 0) {
                            showBot();
                        }
                    }
                });
            }
        }).start();
    }

    private static final class Sparkline extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();
        private List<Double> points = new ArrayList<Double>();
        private int colour = 0xFF876AFF;

        Sparkline(Context context) {
            super(context);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(3f);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            dot.setStyle(Paint.Style.FILL);
        }

        void setPoints(List<Double> values, int tint) {
            points = values == null ? new ArrayList<Double>() : values;
            colour = tint;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (points.size() < 2) {
                return;
            }
            float width = getWidth();
            float height = getHeight();
            float pad = 8f;
            double low = points.get(0).doubleValue();
            double high = low;
            for (int index = 0; index < points.size(); index++) {
                double value = points.get(index).doubleValue();
                if (value < low) {
                    low = value;
                }
                if (value > high) {
                    high = value;
                }
            }
            double span = high - low;
            if (span <= 0) {
                span = 1;
            }
            line.setColor(colour);
            dot.setColor(colour);
            shape.reset();
            float lastX = pad;
            float lastY = height / 2f;
            for (int index = 0; index < points.size(); index++) {
                float x = pad + (width - pad * 2f) * index / (float) (points.size() - 1);
                float y = (float) (height - pad
                        - (points.get(index).doubleValue() - low) / span * (height - pad * 2f));
                if (index == 0) {
                    shape.moveTo(x, y);
                } else {
                    shape.lineTo(x, y);
                }
                lastX = x;
                lastY = y;
            }
            canvas.drawPath(shape, line);
            canvas.drawCircle(lastX, lastY, 6f, dot);
        }
    }

    private void toggle() {
        if (store.flag("running", false)) {
            Intent intent = new Intent(this, BotService.class);
            intent.setAction(BotService.ACTION_STOP);
            startForegroundService(intent);
            store.setFlag("running", false);
            showBot();
            return;
        }

        String mode = store.text("mode", "practice");
        if ("live".equals(mode) && store.loadKeysFor(store.text("exchange", "coinbase")) == null) {
            say("Add your " + exchangeName() + " keys on the Keys tab before trading for real.");
            return;
        }

        Intent intent = new Intent(this, BotService.class);
        intent.setAction(BotService.ACTION_START);
        startForegroundService(intent);
        store.setFlag("running", true);
        showBot();
    }

    // ------------------------------------------------------------ keys

    private void showKeys() {
        paintTabs();
        content.removeAllViews();

        final boolean onKraken = "kraken".equals(store.text("exchange", "coinbase"));
        LinearLayout explain = card();
        explain.addView(label("Your exchange keys", 16, TEXT, true));
        explain.addView(label(onKraken
                ? "Make a key on Kraken with the query funds and create and modify orders permissions, "
                        + "never withdraw funds. The key is scrambled on this phone and only ever sent to Kraken. "
                        + "It is not sent to CryptoBot Forge or anyone else."
                : "Make a key on Coinbase with view and trade permission, never withdrawal. "
                        + "The key is scrambled on this phone and only ever sent to Coinbase. It is not sent "
                        + "to CryptoBot Forge or anyone else.", 13, MUTED, false));
        content.addView(explain);

        final boolean saved = store.loadKeysFor(store.text("exchange", "coinbase")) != null;
        LinearLayout status = card();
        status.addView(label(saved
                ? "Keys saved on this phone for " + exchangeName()
                : "No " + exchangeName() + " keys saved yet", 14, saved ? GOOD : MUTED, true));
        content.addView(status);

        final EditText name = field(onKraken ? "API key" : "Key name",
                onKraken ? "the string Kraken shows as API key" : "organizations/.../apiKeys/...", false);
        final EditText secret = field(onKraken ? "Private key" : "Private key, starting with -----BEGIN EC PRIVATE KEY-----",
                onKraken ? "the string Kraken shows as Private key" : "", true);
        content.addView(name);
        content.addView(secret);

        content.addView(primary("Save the keys", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                String keyName = name.getText().toString().trim();
                String privateKey = secret.getText().toString().trim();
                if (keyName.isEmpty() || privateKey.isEmpty()) {
                    say("Paste both the key name and the private key, then press save.");
                    return;
                }
                try {
                    store.saveKeysFor(store.text("exchange", "coinbase"), keyName, privateKey);
                    say("The keys are saved on this phone.");
                    showKeys();
                } catch (Exception problem) {
                    say("The keys could not be saved: " + problem.getMessage());
                }
            }
        }));

        content.addView(secondary("Test the connection", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                testConnection();
            }
        }));

        if (saved) {
            content.addView(secondary("Forget the keys", new View.OnClickListener() {
                @Override
                public void onClick(View ignored) {
                    store.forgetKeysFor(store.text("exchange", "coinbase"));
                    say("The keys are gone from this phone.");
                    showKeys();
                }
            }));
        }
    }

    private void testConnection() {
        final String which = store.text("exchange", "coinbase");
        final boolean onKraken = "kraken".equals(which);
        final JSONObject keys = store.loadKeysFor(which);
        if (keys == null) {
            say("Save your " + exchangeName() + " keys first, then test.");
            return;
        }
        final String quote = quoteOf(product());
        say("Asking " + exchangeName() + "...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                try {
                    double available = onKraken
                            ? Kraken.balance(quote, keys.optString("keyName"), keys.optString("privateKey"))
                            : Coinbase.balance(quote, keys.optString("keyName"), keys.optString("privateKey"));
                    message = exchangeName() + " answered. You have " + money(available) + " " + quote
                            + " available to trade.";
                } catch (Exception problem) {
                    message = problem.getMessage() == null
                            ? exchangeName() + " did not answer."
                            : problem.getMessage();
                }
                final String said = message;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        say(said);
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------ trades

    private void showTrades() {
        paintTabs();
        content.removeAllViews();

        JSONArray trades = store.readTrades();
        if (trades.length() == 0) {
            LinearLayout empty = card();
            empty.addView(label("No trades yet", 16, TEXT, true));
            empty.addView(label("When the bot buys or sells, every move appears here with the reason.",
                    13, MUTED, false));
            content.addView(empty);
            return;
        }

        SimpleDateFormat when = new SimpleDateFormat("d MMM, HH:mm", Locale.UK);
        for (int index = 0; index < trades.length(); index++) {
            JSONObject trade = trades.optJSONObject(index);
            if (trade == null) {
                continue;
            }
            boolean buy = "buy".equals(trade.optString("side", ""));
            double profit = trade.optDouble("profit", 0);

            LinearLayout row = card();
            row.addView(label(buy ? "BOUGHT" : "SOLD", 12, buy ? ACCENT : GOOD, true));
            row.addView(label(amount(trade.optDouble("quantity", 0)) + " "
                    + baseOf(trade.optString("product", product()))
                    + " at " + money(trade.optDouble("price", 0)), 15, TEXT, true));
            if (!buy) {
                row.addView(label(signed(profit), 14, profit >= 0 ? GOOD : BAD, true));
            }
            row.addView(label(trade.optString("reason", ""), 12, MUTED, false));
            row.addView(label(when.format(new Date(trade.optLong("at", 0)))
                    + ("live".equals(trade.optString("mode", "practice")) ? " - real money" : " - practice"),
                    11, MUTED, false));
            content.addView(row);
        }

        content.addView(secondary("Clear the history", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                store.clearTrades();
                showTrades();
            }
        }));
    }

    // ------------------------------------------------------------ setup

    private void showSetup() {
        paintTabs();
        content.removeAllViews();

        content.addView(rowWithAction("Exchange",
                valueLine(exchangeName()),
                "Change", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                store.setText("exchange", "coinbase".equals(store.text("exchange", "coinbase")) ? "kraken" : "coinbase");
                livePrice = 0;
                livePriceFor = "";
                livePriceProblem = "";
                livePriceAt = 0;
                chartPointsFor = "";
                chartAt = 0;
                showSetup();
            }
        }));

        content.addView(rowWithAction("Market",
                valueLine(store.text("symbol", "BTC-USD")),
                "Change", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                showMarketPicker();
            }
        }));

        content.addView(rowWithAction("Candle size", valueLine(store.text("timeframe", "1h")),
                "Change", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                store.setText("timeframe", nextTimeframe(store.text("timeframe", "1h")));
                showSetup();
            }
        }));

        content.addView(rowWithAction("Strategy",
                valueLine(Strategy.label(store.text("strategy", "ma_crossover"))),
                "Change", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                store.setText("strategy", Strategy.next(store.text("strategy", "ma_crossover")));
                showSetup();
            }
        }));
        content.addView(label(Strategy.explanation(store.text("strategy", "ma_crossover")), 12, MUTED, false));

        content.addView(logoCard());

        final EditText orderSize = field("Amount per trade", number(store.number("orderSize", 10)), false);
        final EditText stopLoss = field("Stop loss, percent", number(store.number("stopLossPct", 2)), false);
        final EditText takeProfit = field("Profit target, percent", number(store.number("takeProfitPct", 4)), false);
        final EditText dailyLoss = field("Stop for the day after losing, percent", number(store.number("maxDailyLossPct", 5)), false);
        final EditText starting = field("Practice starting balance", number(store.number("startingBalance", 1000)), false);
        final EditText refresh = field("Check the market every, seconds", number(store.number("refreshSeconds", 30)), false);
        content.addView(orderSize);
        content.addView(stopLoss);
        content.addView(takeProfit);
        content.addView(dailyLoss);
        content.addView(starting);
        content.addView(refresh);

        content.addView(primary("Save these settings", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                String symbol = store.text("symbol", "BTC-USD").trim().toUpperCase(Locale.US);
                if (symbol.isEmpty()) {
                    say("Give the market a name, like BTC-USD.");
                    return;
                }
                store.setText("symbol", symbol);
                livePrice = 0;
                livePriceFor = "";
                livePriceProblem = "";
                livePriceAt = 0;
                store.setNumber("orderSize", numberOr(orderSize, 10));
                store.setNumber("stopLossPct", numberOr(stopLoss, 2));
                store.setNumber("takeProfitPct", numberOr(takeProfit, 4));
                store.setNumber("maxDailyLossPct", numberOr(dailyLoss, 5));
                store.setNumber("startingBalance", numberOr(starting, 1000));
                store.setNumber("refreshSeconds", Math.max(10, numberOr(refresh, 30)));
                say("Saved. The bot will use these from its next check.");
                showSetup();
            }
        }));

        boolean live = "live".equals(store.text("mode", "practice"));
        content.addView(secondary(live ? "Switch back to practice" : "Switch to real money",
                new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                switchMode();
            }
        }));

        content.addView(label("Practice mode uses pretend money and needs no keys. Real money sends real "
                + "orders to " + exchangeName() + " with the amount you set here, so start small.", 12, MUTED, false));
    }

    private static final int PICK_LOGO = 4711;

    private File logoFile() {
        return new File(getFilesDir(), "bot-logo.png");
    }

    private Bitmap logoBitmap(int wantedPixels) {
        File file = logoFile();
        if (!file.exists()) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            while (Math.max(bounds.outWidth, bounds.outHeight) / sample > wantedPixels * 2) {
                sample *= 2;
            }
            BitmapFactory.Options read = new BitmapFactory.Options();
            read.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), read);
        } catch (Exception problem) {
            return null;
        }
    }

    private View logoCard() {
        LinearLayout box = card();
        box.addView(label("Bot logo", 12, MUTED, false));
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(12), 0, 0);

        Bitmap picture = logoBitmap(dp(56));
        View badge;
        if (picture != null) {
            ImageView image = new ImageView(this);
            image.setImageBitmap(picture);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(rounded(CARD, 12));
            image.setClipToOutline(true);
            badge = image;
        } else {
            TextView mark = label("Bot", 12, ACCENT, true);
            mark.setGravity(Gravity.CENTER);
            mark.setBackground(rounded(CARD, 12));
            badge = mark;
        }
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(dp(56), dp(56));
        badgeParams.rightMargin = dp(14);
        badge.setLayoutParams(badgeParams);
        line.addView(badge);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        words.addView(label(picture == null
                ? "No picture yet. The Bot tab shows a plain mark."
                : "Your picture. It shows on the Bot tab.", 12, MUTED, false));
        words.addView(secondary(picture == null ? "Choose a picture" : "Change the picture", new View.OnClickListener() {
            @Override
            public void onClick(View ignored) {
                pickLogo();
            }
        }));
        if (picture != null) {
            words.addView(secondary("Remove the picture", new View.OnClickListener() {
                @Override
                public void onClick(View ignored) {
                    removeLogo();
                }
            }));
        }
        line.addView(words);
        box.addView(line);
        box.addView(label("Any picture on your phone works. It is copied into the app and never uploaded anywhere.", 12, MUTED, false));
        return box;
    }

    private void pickLogo() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        try {
            startActivityForResult(pick, PICK_LOGO);
        } catch (Exception problem) {
            say("This phone did not offer a picture picker. Try again from the Files app.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_LOGO) {
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        try {
            copyLogo(data.getData());
            say("Logo saved. It shows on the Bot tab.");
        } catch (Exception problem) {
            say("That picture could not be used. Try a JPG or PNG photo.");
        }
        showSetup();
    }

    private void copyLogo(Uri source) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream first = getContentResolver().openInputStream(source);
        if (first == null) {
            throw new Exception("empty");
        }
        BitmapFactory.decodeStream(first, null, bounds);
        first.close();

        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 720) {
            sample *= 2;
        }
        BitmapFactory.Options read = new BitmapFactory.Options();
        read.inSampleSize = sample;
        InputStream second = getContentResolver().openInputStream(source);
        if (second == null) {
            throw new Exception("empty");
        }
        Bitmap scaled = BitmapFactory.decodeStream(second, null, read);
        second.close();
        if (scaled == null) {
            throw new Exception("unreadable");
        }
        FileOutputStream out = new FileOutputStream(logoFile());
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.flush();
        out.close();
        scaled.recycle();
    }

    private void removeLogo() {
        File file = logoFile();
        if (file.exists()) {
            file.delete();
        }
        say("Picture removed. The Bot tab shows a plain mark again.");
        showSetup();
    }

    private void switchMode() {
        boolean live = "live".equals(store.text("mode", "practice"));
        if (live) {
            store.setText("mode", "practice");
            say("Practice mode. No real orders will be sent.");
            showSetup();
            return;
        }

        if (store.loadKeysFor(store.text("exchange", "coinbase")) == null) {
            say("Save your " + exchangeName() + " keys on the Keys tab first.");
            return;
        }

        final EditText answer = new EditText(this);
        answer.setHint("Type TRADE");
        answer.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);

        new AlertDialog.Builder(this)
                .setTitle("Trade with real money?")
                .setMessage("The bot will send real orders to " + exchangeName() + " using the amount you set. "
                        + "Only continue if you are happy to lose what you put in. Type TRADE to confirm.")
                .setView(answer)
                .setPositiveButton("Confirm", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if ("TRADE".equals(answer.getText().toString().trim().toUpperCase(Locale.US))) {
                            store.setText("mode", "live");
                            say("Real money is on. Press start on the Bot tab when you are ready.");
                            showSetup();
                        } else {
                            say("Nothing changed. The word TRADE is needed to switch.");
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String nextTimeframe(String current) {
        String[] all = {"1m", "5m", "15m", "30m", "1h", "2h", "6h", "1d"};
        for (int index = 0; index < all.length; index++) {
            if (all[index].equals(current)) {
                return all[(index + 1) % all.length];
            }
        }
        return "1h";
    }

    private String exchangeName() {
        return "kraken".equals(store.text("exchange", "coinbase")) ? "Kraken" : "Coinbase";
    }

    // ------------------------------------------------------------ small pieces

    private double realisedProfit() {
        JSONArray trades = store.readTrades();
        double total = 0;
        for (int index = 0; index < trades.length(); index++) {
            JSONObject trade = trades.optJSONObject(index);
            if (trade != null) {
                total += trade.optDouble("profit", 0);
            }
        }
        return total;
    }

    private double todayProfit() {
        JSONArray trades = store.readTrades();
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.UK);
        String today = day.format(new Date());
        double total = 0;
        for (int index = 0; index < trades.length(); index++) {
            JSONObject trade = trades.optJSONObject(index);
            if (trade == null) {
                continue;
            }
            String when = day.format(new Date(trade.optLong("at", 0)));
            if (today.equals(when)) {
                total += trade.optDouble("profit", 0);
            }
        }
        return total;
    }

    private String plainSummary(boolean running, String product, JSONObject position, double price) {
        if (!running) {
            return "Stopped. Nothing is being watched and no trades will happen until you start it.";
        }
        if (position != null) {
            double quantity = position.optDouble("quantity", 0);
            double entry = position.optDouble("entry", 0);
            double stop = position.optDouble("stop", 0);
            double target = position.optDouble("target", 0);
            return "Holding " + amount(quantity) + " " + baseOf(product) + ", bought at " + money(entry)
                    + ". It will sell at " + money(target) + ", or step out at " + money(stop)
                    + " if the price falls.";
        }
        return "Watching " + product + " for a moment worth buying"
                + (price > 0 ? ", with the price at " + money(price) + " right now." : ".")
                + " Nothing is held at the moment.";
    }

    private static String ago(long when) {
        long seconds = Math.max(0, (System.currentTimeMillis() - when) / 1000);
        if (seconds < 60) {
            return seconds + (seconds == 1 ? " second ago" : " seconds ago");
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + (minutes == 1 ? " minute ago" : " minutes ago");
        }
        long hours = minutes / 60;
        return hours + (hours == 1 ? " hour ago" : " hours ago");
    }

    private String product() {
        return store.text("symbol", "BTC-USD").replace("/", "-").replace("_", "-").toUpperCase(Locale.US);
    }

    private static String baseOf(String product) {
        int dash = product.lastIndexOf('-');
        return dash > 0 ? product.substring(0, dash) : product;
    }

    private static String quoteOf(String product) {
        int dash = product.lastIndexOf('-');
        return dash > 0 ? product.substring(dash + 1) : "USD";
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

    private static String signed(double value) {
        return (value >= 0 ? "+" : "-") + money(Math.abs(value));
    }

    private static String amount(double value) {
        String text = String.format(Locale.US, "%.8f", value);
        while (text.contains(".") && (text.endsWith("0") || text.endsWith("."))) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    private static String number(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }

    private static double numberOr(EditText field, double fallback) {
        try {
            double value = Double.parseDouble(field.getText().toString().trim());
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return fallback;
            }
            return value;
        } catch (Exception problem) {
            return fallback;
        }
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(CARD, 16));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(12);
        box.setLayoutParams(params);
        return box;
    }

    private TextView label(String text, int size, int colour, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(colour);
        if (bold) {
            view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        }
        view.setLineSpacing(dp(3), 1f);
        return view;
    }

    private TextView valueLine(String text) {
        return label(text, 15, ACCENT, true);
    }

    private View row(String name, String value) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setPadding(0, dp(6), 0, dp(6));
        TextView left = label(name, 13, MUTED, false);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(left);
        line.addView(label(value, 15, TEXT, true));
        return line;
    }

    private View rowWithAction(String name, TextView value, String action, View.OnClickListener listener) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBackground(rounded(CARD, 12));
        line.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        line.setLayoutParams(params);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(label(name, 12, MUTED, false));
        texts.addView(value);
        line.addView(texts);

        TextView button = label(action, 13, ACCENT, true);
        button.setPadding(dp(10), dp(6), 0, dp(6));
        button.setOnClickListener(listener);
        line.addView(button);
        return line;
    }

    private EditText field(String hint, String value, boolean multiline) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value);
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setTextSize(14);
        input.setBackground(rounded(CARD, 12));
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setInputType(multiline
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                : InputType.TYPE_CLASS_TEXT);
        if (multiline) {
            input.setMinLines(4);
            input.setGravity(Gravity.TOP | Gravity.START);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        input.setLayoutParams(params);
        return input;
    }

    private View primary(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(Color.WHITE);
        button.setBackground(rounded(ACCENT, 14));
        button.setPadding(0, dp(14), 0, dp(14));
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        button.setLayoutParams(params);
        return button;
    }

    private View secondary(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(TEXT);
        button.setBackground(rounded(CARD, 14));
        button.setPadding(0, dp(12), 0, dp(12));
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        button.setLayoutParams(params);
        return button;
    }

    private GradientDrawable rounded(int colour, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(colour);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), LINE);
        return shape;
    }

    private void say(String message) {
        new AlertDialog.Builder(this)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void askForNotifications() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        try {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 41);
            }
        } catch (Exception problem) {
            // the permission is not in this build, so nothing to ask for
        }
    }

    private void showProblem(Throwable problem) {
        if (content == null) {
            return;
        }
        content.removeAllViews();
        LinearLayout broken = card();
        broken.addView(label("Something went wrong", 16, BAD, true));
        String message = problem == null ? "" : String.valueOf(problem.getMessage());
        if (message.trim().isEmpty() || "null".equals(message)) {
            message = problem == null ? "The screen could not be drawn." : problem.getClass().getSimpleName();
        }
        broken.addView(label(message, 13, TEXT, false));
        broken.addView(label("Version " + APP_VERSION + ". Tell CryptoBot Forge what this says and it can be fixed.", 12, MUTED, false));
        content.addView(broken);
    }

    private void showMarketPicker() {
        final String[] pairs = new String[]{
                "BTC-USD", "ETH-USD", "SOL-USD", "XRP-USD", "DOGE-USD", "ADA-USD",
                "AVAX-USD", "LINK-USD", "LTC-USD", "BCH-USD", "ETC-USD", "XLM-USD",
                "ALGO-USD", "ATOM-USD", "DOT-USD", "NEAR-USD", "APT-USD", "ARB-USD",
                "OP-USD", "SUI-USD", "SEI-USD", "TIA-USD", "INJ-USD", "IMX-USD",
                "UNI-USD", "AAVE-USD", "MKR-USD", "COMP-USD", "SNX-USD", "CRV-USD",
                "LDO-USD", "SUSHI-USD", "FIL-USD", "GRT-USD", "RENDER-USD", "FET-USD",
                "ICP-USD", "HBAR-USD", "VET-USD", "KAVA-USD", "ZEC-USD", "DASH-USD",
                "XTZ-USD", "EOS-USD", "FLOW-USD", "ROSE-USD", "EGLD-USD", "THETA-USD",
                "SAND-USD", "MANA-USD", "ENJ-USD", "CHZ-USD", "BAT-USD", "GALA-USD",
                "AXS-USD", "POL-USD", "SHIB-USD", "PEPE-USD", "BONK-USD", "WIF-USD",
                "JASMY-USD", "STRK-USD", "WLD-USD", "PYTH-USD", "AERO-USD", "JTO-USD",
                "JUP-USD", "ONDO-USD", "ENA-USD", "EIGEN-USD", "TAO-USD"};
        new AlertDialog.Builder(this)
                .setTitle("Which market should it trade?")
                .setItems(pairs, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        store.setText("symbol", pairs[which]);
                        livePrice = 0;
                        livePriceFor = "";
                        livePriceProblem = "";
                        livePriceAt = 0;
                        chartPointsFor = "";
                        chartAt = 0;
                        showSetup();
                    }
                })
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
