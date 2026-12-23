# Marketplace Core

A coin economy for NeoForge **26.3** (Java 25): balances, physical coins, sign chest shops and a sell-to-server market. Other Marketplace mods build on its API. The full design is in [`../SPEC.md`](../SPEC.md).

## Build and run

```
./gradlew build              # jar in build/libs/marketplace-<version>.jar
./gradlew runClient          # dev client
./gradlew runServer          # dev dedicated server (needs eula=true in run/eula.txt)
./gradlew runGameTestServer  # automated tests; exits non-zero if any fail
```

## Playing

| Action | How |
|---|---|
| Check money | `/bal` · `/bal <player>` · `/baltop` (alias `/topbal`) |
| Send money | `/pay <player> <amount>` (amounts: `150`, `30c`, `2s`, `1g5s`) |
| Coins | `/withdraw <amount>` · right-click a coin stack to deposit it · `/deposit` for everything |
| Coin pouch | right-click: store loose coins · sneak + right-click: empty |
| Sell to server | `/sell`, drag or shift-click items in, hover **Confirm** to see prices, click to sell |
| Make a shop | sneak-place a sign on a chest, write `[Shop]` on line 1, then right-click the sign |
| Admin | `/eco give\|take\|set <player> <amount>` |

**Shop setup screen:** click a listing's first slot while holding an item, or shift-click one from your inventory. Use the red/green panes to change quantity and price (left = small, right = medium, shift = large step). The chest/hopper button switches the whole shop between **Selling** and **Buying**. Sneak + right-click your own sign to see what customers see.

## Configuring

- **Server config:** `config/marketplace-synced.toml` (put a copy in a world's `syncedconfig/` folder to override it per world). It covers starting balance, shop sign text, mob drops and anti-farm, and sell-price floor and recovery.
- **Sell prices:** `data/marketplace/marketplace/sell_prices/default.json`. Override it from any datapack or KubeJS by adding a file with the same path, or a new file in that folder:
  ```json
  { "entries": [
      { "item": "mymod:ruby", "price": 8 },
      { "tag": "c:ingots/tin", "price": 3, "count": 64 },
      { "item": "minecraft:emerald", "price": 0 }
  ] }
  ```
  Prices are in copper per bundle of `count` items. `price: 0` removes an item. Run `/reload` to apply changes.
- **Permissions** (LuckPerms and others): `marketplace.command.{bal,bal.others,baltop,pay,withdraw,deposit,sell}`, `marketplace.shop.create` (everyone by default); `marketplace.admin.eco`, `marketplace.admin.shops` (OP 2 by default).
- **Transaction log:** `logs/marketplace-transactions.log`.

## For other mods

```java
import com.marketplace.api.MarketplaceAPI;

if (MarketplaceAPI.withdraw(player.getUUID(), 500, "myplots:plot_purchase")) { /* 5g paid */ }
MarketplaceAPI.deposit(uuid, 25, "myquests:reward");
MarketplaceAPI.transfer(buyer, seller, 120, "myauction:sale");
MarketplaceAPI.notify(seller, "Your item sold!");   // queued if offline
String text = MarketplaceAPI.format(123);            // "1g 2s 3c"
```

Listen to `com.marketplace.api.TransactionEvent.Pre` on `NeoForge.EVENT_BUS` and cancel it to block a transaction. Listen to `TransactionEvent.Post` to react after one.

## Layout

```
api/       MarketplaceAPI, TransactionEvent         (public)
economy/   Money, Economy, EconomyData, TransactionLog
item/      coins, pouch, registration
sell/      SellPrices (datapack loader), MarketData (supply/demand), SellMenu
shop/      Shop, ShopData, ShopManager (signs + protection), ShopTrade, owner/customer menus
gui/       ServerMenu: server-only chest menus, so no client code is needed
mob/       MobCoinDrops with per-chunk anti-farm
mixin/     HopperBlockEntityMixin (hides shop chests from vanilla hoppers)
test/      GameTests
```
