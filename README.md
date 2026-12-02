# Phone Bot

A trading bot that runs on your Android phone. It checks the market on a timer,
decides whether to buy or sell using the strategy you choose, and sends real
orders to Coinbase when you switch it to real money.

## What it does

- Fetches live prices from Coinbase (no keys needed for this part).
- Runs six strategies: moving average crossover, RSI levels, MACD crossover,
  Bollinger Bands, grid steps, and buy the dip / sell the rise.
- Applies a stop loss, a profit target and a daily loss limit on every trade.
- Keeps running while you use other apps or lock the phone, with a notification
  on show while it is working.
- Records every trade with the reason it made it.

## What it does not do

- It cannot run with the phone switched off.
- Android may stop background work to save battery, so check on it now and then,
  and let it run while charging.
- There is no backtesting in the app. Use the website to test a strategy first.
- It does not support futures, leverage, or any exchange other than Coinbase.
- It does not protect you from a bad strategy. A bot can lose money quickly.

## Your keys

Make a key on Coinbase with **view** and **trade** permission. Never give it
withdrawal permission. Paste the key name and the private key into the Keys tab.

The keys are scrambled with a key held in your phone's own secure storage. They
are only ever sent to Coinbase. Nothing is uploaded to CryptoBot Forge.

## Two modes

- **Practice** uses pretend money. It needs no keys, so you can watch it work
  before you risk anything.
- **Real money** sends real orders. Switching to it needs you to type the word
  TRADE, and you can switch back at any time.

## Building it

The build is done for you by GitHub's build machines from the CryptoBot Forge
Android Build page. If you want to build it yourself, open this folder in Android
Studio, or run `gradle assembleDebug` with the Android SDK installed. The app
needs Android 8.0 or newer.

## If something goes wrong

The app tells you what happened in plain words on the Bot tab: a refused key, a
market name it cannot find, a balance too small for one trade, or a reached loss
limit. Nothing is hidden in a log you cannot read.
