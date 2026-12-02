package com.cryptobotforge.phone;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The trading brain. It looks at recent prices and answers one question: buy,
 * sell, or leave it alone. Every answer comes with a plain sentence saying why,
 * so the app can show you its reasoning rather than asking you to trust it.
 */
public final class Strategy {

    public static final String[] KEYS = {
            "ma_crossover",
            "rsi",
            "macd",
            "bollinger",
            "grid",
            "rule_based"
    };

    public static final String[] NAMES = {
            "Moving average crossover",
            "RSI levels",
            "MACD crossover",
            "Bollinger Bands",
            "Grid steps",
            "Buy the dip, sell the rise"
    };

    public static final String[] EXPLAINED = {
            "Buys when a short-term average crosses above a long-term one, and sells when it crosses back below.",
            "Buys when the market looks oversold and sells when it looks overbought.",
            "Buys when momentum turns up and sells when it turns down.",
            "Buys when the price falls below its usual range and sells when it climbs above it.",
            "Buys after a step down from the recent high and sells one step up from where it bought.",
            "Buys after a set drop from the recent high and sells after a set rise from where it bought."
    };

    private Strategy() {
    }

    public static String label(String key) {
        for (int index = 0; index < KEYS.length; index++) {
            if (KEYS[index].equals(key)) {
                return NAMES[index];
            }
        }
        return NAMES[0];
    }

    public static String explanation(String key) {
        for (int index = 0; index < KEYS.length; index++) {
            if (KEYS[index].equals(key)) {
                return EXPLAINED[index];
            }
        }
        return EXPLAINED[0];
    }

    public static String next(String key) {
        for (int index = 0; index < KEYS.length; index++) {
            if (KEYS[index].equals(key)) {
                return KEYS[(index + 1) % KEYS.length];
            }
        }
        return KEYS[0];
    }

    public static final class Params {
        public int fastPeriod = 9;
        public int slowPeriod = 21;
        public int rsiPeriod = 14;
        public double rsiOversold = 30;
        public double rsiOverbought = 70;
        public int macdFast = 12;
        public int macdSlow = 26;
        public int macdSignal = 9;
        public int bbPeriod = 20;
        public double bbStdDev = 2;
        public int gridLevels = 10;
        public double gridSpacingPct = 1.5;
        public int ruleLookback = 24;
        public double ruleDropPct = 3;
        public double ruleRisePct = 3;
    }

    /**
     * Returns the move to make and the reason in plain words.
     * The first item is buy, sell or hold.
     */
    public static String[] decide(String strategy, List<Double> closes, JSONObject position, Params params) {
        if (closes == null || closes.size() < 5) {
            return new String[]{"hold", "Waiting for more price history before deciding anything."};
        }

        double price = closes.get(closes.size() - 1).doubleValue();

        if ("ma_crossover".equals(strategy)) {
            Double fast = sma(closes, params.fastPeriod);
            Double slow = sma(closes, params.slowPeriod);
            List<Double> before = closes.subList(0, closes.size() - 1);
            Double fastBefore = sma(before, params.fastPeriod);
            Double slowBefore = sma(before, params.slowPeriod);
            if (fast == null || slow == null || fastBefore == null || slowBefore == null) {
                return new String[]{"hold", "Waiting for enough candles to line up the averages."};
            }
            if (fastBefore.doubleValue() <= slowBefore.doubleValue() && fast.doubleValue() > slow.doubleValue()) {
                return new String[]{"buy", "The fast average just crossed above the slow average."};
            }
            if (fastBefore.doubleValue() >= slowBefore.doubleValue() && fast.doubleValue() < slow.doubleValue()) {
                return new String[]{"sell", "The fast average just crossed below the slow average."};
            }
            return new String[]{"hold", "No crossover yet: the averages are still on the same side."};
        }

        if ("rsi".equals(strategy)) {
            Double strength = rsi(closes, params.rsiPeriod);
            if (strength == null) {
                return new String[]{"hold", "Waiting for enough candles to measure strength."};
            }
            if (strength.doubleValue() <= params.rsiOversold) {
                return new String[]{"buy", "The market looks oversold (strength " + oneDecimal(strength.doubleValue()) + ")."};
            }
            if (strength.doubleValue() >= params.rsiOverbought) {
                return new String[]{"sell", "The market looks overbought (strength " + oneDecimal(strength.doubleValue()) + ")."};
            }
            return new String[]{"hold", "Strength is in the middle (" + oneDecimal(strength.doubleValue()) + "), so no move."};
        }

        if ("macd".equals(strategy)) {
            List<Double> fast = emaSeries(closes, params.macdFast);
            List<Double> slow = emaSeries(closes, params.macdSlow);
            if (fast.isEmpty() || slow.isEmpty()) {
                return new String[]{"hold", "Waiting for enough candles for the momentum lines."};
            }
            int size = Math.min(fast.size(), slow.size());
            List<Double> macdLine = new ArrayList<Double>();
            for (int index = 0; index < size; index++) {
                double fastValue = fast.get(fast.size() - size + index).doubleValue();
                double slowValue = slow.get(slow.size() - size + index).doubleValue();
                macdLine.add(Double.valueOf(fastValue - slowValue));
            }
            List<Double> signal = emaSeries(macdLine, params.macdSignal);
            if (signal.size() < 2) {
                return new String[]{"hold", "Waiting for the momentum signal line to form."};
            }
            double nowLine = macdLine.get(macdLine.size() - 1).doubleValue();
            double beforeLine = macdLine.get(macdLine.size() - 2).doubleValue();
            double nowSignal = signal.get(signal.size() - 1).doubleValue();
            double beforeSignal = signal.get(signal.size() - 2).doubleValue();
            if (beforeLine <= beforeSignal && nowLine > nowSignal) {
                return new String[]{"buy", "Momentum just turned up through its signal line."};
            }
            if (beforeLine >= beforeSignal && nowLine < nowSignal) {
                return new String[]{"sell", "Momentum just turned down through its signal line."};
            }
            return new String[]{"hold", "Momentum and its signal line agree, so no move."};
        }

        if ("bollinger".equals(strategy)) {
            Double middle = sma(closes, params.bbPeriod);
            Double spread = stdev(closes, params.bbPeriod);
            if (middle == null || spread == null) {
                return new String[]{"hold", "Waiting for enough candles for the usual range."};
            }
            double lower = middle.doubleValue() - params.bbStdDev * spread.doubleValue();
            double upper = middle.doubleValue() + params.bbStdDev * spread.doubleValue();
            if (price <= lower) {
                return new String[]{"buy", "The price is below its usual range, which often pulls back up."};
            }
            if (price >= upper) {
                return new String[]{"sell", "The price is above its usual range, which often pulls back down."};
            }
            return new String[]{"hold", "The price is inside its usual range, so no move."};
        }

        if ("grid".equals(strategy)) {
            double spacing = params.gridSpacingPct / 100.0;
            if (position != null) {
                double entry = position.optDouble("entry", 0);
                if (entry > 0 && price >= entry * (1 + spacing)) {
                    return new String[]{"sell", "The price rose one step above what you paid."};
                }
                return new String[]{"hold", "Waiting for the price to rise one step above what you paid."};
            }
            int lookback = Math.max(5, params.gridLevels);
            double high = highest(closes, lookback);
            if (price <= high * (1 - spacing)) {
                return new String[]{"buy", "The price dropped one step from its recent high."};
            }
            return new String[]{"hold", "The price is inside the current step."};
        }

        if ("rule_based".equals(strategy)) {
            if (position != null) {
                double entry = position.optDouble("entry", 0);
                double rise = params.ruleRisePct / 100.0;
                if (entry > 0 && price >= entry * (1 + rise)) {
                    return new String[]{"sell", "The price rose " + oneDecimal(params.ruleRisePct) + "% above what you paid."};
                }
                return new String[]{"hold", "Waiting for the price to rise " + oneDecimal(params.ruleRisePct) + "% above what you paid."};
            }
            int lookback = Math.max(5, params.ruleLookback);
            double high = highest(closes, lookback);
            double drop = params.ruleDropPct / 100.0;
            if (price <= high * (1 - drop)) {
                return new String[]{"buy", "The price fell " + oneDecimal(params.ruleDropPct) + "% from its recent high."};
            }
            return new String[]{"hold", "The price has not fallen far enough from its recent high."};
        }

        return new String[]{"hold", "This strategy is not one the app can run."};
    }

    // ------------------------------------------------------------ the sums

    private static Double sma(List<Double> values, int period) {
        int span = Math.max(2, period);
        if (values == null || values.size() < span) {
            return null;
        }
        double total = 0;
        for (int index = values.size() - span; index < values.size(); index++) {
            total += values.get(index).doubleValue();
        }
        return Double.valueOf(total / span);
    }

    private static List<Double> emaSeries(List<Double> values, int period) {
        List<Double> series = new ArrayList<Double>();
        int span = Math.max(2, period);
        if (values == null || values.size() < span) {
            return series;
        }
        double multiplier = 2.0 / (span + 1);
        double total = 0;
        for (int index = 0; index < span; index++) {
            total += values.get(index).doubleValue();
        }
        double current = total / span;
        series.add(Double.valueOf(current));
        for (int index = span; index < values.size(); index++) {
            current = values.get(index).doubleValue() * multiplier + current * (1 - multiplier);
            series.add(Double.valueOf(current));
        }
        return series;
    }

    private static Double rsi(List<Double> values, int period) {
        int span = Math.max(2, period);
        if (values == null || values.size() <= span) {
            return null;
        }
        double gains = 0;
        double losses = 0;
        for (int index = values.size() - span; index < values.size(); index++) {
            double change = values.get(index).doubleValue() - values.get(index - 1).doubleValue();
            if (change >= 0) {
                gains += change;
            } else {
                losses -= change;
            }
        }
        double averageGain = gains / span;
        double averageLoss = losses / span;
        if (averageLoss == 0) {
            return Double.valueOf(100);
        }
        double strength = averageGain / averageLoss;
        return Double.valueOf(100 - (100 / (1 + strength)));
    }

    private static Double stdev(List<Double> values, int period) {
        int span = Math.max(2, period);
        if (values == null || values.size() < span) {
            return null;
        }
        double total = 0;
        for (int index = values.size() - span; index < values.size(); index++) {
            total += values.get(index).doubleValue();
        }
        double mean = total / span;
        double variance = 0;
        for (int index = values.size() - span; index < values.size(); index++) {
            double gap = values.get(index).doubleValue() - mean;
            variance += gap * gap;
        }
        return Double.valueOf(Math.sqrt(variance / span));
    }

    private static double highest(List<Double> values, int count) {
        int from = Math.max(0, values.size() - count);
        double high = values.get(from).doubleValue();
        for (int index = from; index < values.size(); index++) {
            high = Math.max(high, values.get(index).doubleValue());
        }
        return high;
    }

    private static String oneDecimal(double value) {
        double rounded = Math.round(value * 10.0) / 10.0;
        return String.valueOf(rounded);
    }
}
