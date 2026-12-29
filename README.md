# Marketplace Core

A coin economy for NeoForge **26.2** (Java 25; this is the 26.2 backport branch): balances, physical coins, sign chest shops, a sell-to-server market, a server shop, an auction house, secure trades, homes and a redstone Coin Acceptor. Other Marketplace mods build on its API. The full design is in [`SPEC.md`](SPEC.md).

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
| Command list | `/commands` (or plain `/help`): one line per category with every Marketplace command you can use; click one to run it or put it in the chat box, hover for what it does. Only you see it. Admin commands are never listed, and Plots and Aircraft commands only show when those mods are installed. `/help <command>` is vanilla's; the console still gets vanilla's `/help` |
| Check money | `/bal` · `/bal <player>` · `/baltop` (alias `/topbal`) |
| Send money | `/pay <player> <amount>` (amounts: `150`, `30c`, `2s`, `1g5s`) |
| Coins | `/withdraw <amount>` · right-click a coin stack to deposit it · `/deposit` for everything |
| Coin pouch | right-click: store loose coins · sneak + right-click: empty |
| Sell to server | `/sell`, drag or shift-click items in, hover **Confirm** to see prices, click to sell |
| Make a shop | sneak-place a sign on a chest, write `[Shop]` on line 1, then right-click the sign |
| Server shop | `/shop`: browse categories, click to buy |
| Auction house | `/ah` to browse · `/ah sell <price>` lists the item in your hand · `/mail` collects expired items |
| Trade | `/trade <player>` → they click **[Accept]** → add items/money → both click Ready |
| Homes | `/sethome [name]` · `/home [name]` · `/delhome <name>` · `/homes` (each teleport costs 100c by default; `/home` shows the price and your balance and waits for you to click **[Confirm]**) |
| Spawn | `/spawn` teleports you to the world spawn (100c by default, confirmed the same way as `/home`, 30s cooldown). You land on the exact spawn block set by `/setworldspawn`, facing its direction, even inside a building; if that block is blocked or has no floor, the closest safe spot within 5 blocks (3 up or down). New players and deaths without a bed or respawn anchor use the same spot. Set `exactSpawn = false` for vanilla's spot, the highest block under open sky |
| Server funds | `/fund` opens the menu: pick a fund, add up an amount, **Confirm** · `/fund give <name> <amount>` · `/fund list` · `/fund info <name>` |
| Coin Acceptor | place it, sneak + right-click (empty hand) to set the price; anyone who pays gets a redstone pulse |
| Admin panel | `/mpadmin`: open any menu, browse every command by category, see server stats, run your quick actions (below) |
| Admin | `/eco give\|take\|set <player> <amount>` · write `[AdminShop]` on any sign for an infinite-stock shop |

**Server funds (admins):**
1. `/fund create <name> <goal> [description]` opens a fund and tells everyone.
2. `/fund reward <name> add <command>` saves a command for the reward, e.g. `/fund reward Fountain add fill 10 64 10 14 64 14 minecraft:water`. Each command is checked when you add it, so a typo is refused straight away. `/fund reward <name>` lists them, with **[x]** to remove one (`/fund reward <name> remove <n>`).
3. When the goal is met everyone is told, and online admins get a **[Run reward]** button (admins who log in later get it too). Nothing runs until you confirm: the button and `/fund run <name>` list the reward commands (or say plainly that there are none) and wait for you to click **[Confirm]**, and **Run reward** in the fund's menu needs a second click.
4. The commands run in order **as you, where you are standing**: they use your own permissions, and `~ ~ ~` means your position. From the console they run with full permission at world spawn, so use absolute coordinates. Each command reports done or FAILED; a failed one can be run by hand. The fund then closes.
5. `/fund setgoal <name> <goal>` changes the goal (not below what's raised). `/fund cancel <name>` asks for confirmation, then closes the fund and refunds every contributor exactly what they gave, offline players included.

A fund with no reward commands still works: running it just announces the reward and closes the fund, for rewards you build yourself.

**Admin panel (`/mpadmin`):**
- **Open a menu:** shop, sell, auction house, mail and funds, opened just as if you'd typed the command. When a fund has met its goal, a beacon button takes you to it.
- **Command reference:** a page per category (Economy, Shops & selling, Auction & mail, Trades & homes, Funds, and Plots and Aircraft when Marketplace Plots and Marketplace Aircraft are installed). Each page only shows commands you can actually use, with admin ones in red. Click one to open its menu, run it (the answer is in chat), or for commands that need more input, close the panel and get a chat button that types the command for you to finish.
- **Server stats:** players with a balance, money in balances, chest shops, auction listings, open funds, players online.
- **Quick actions:** your own one-click commands. Save one with `/mpadmin action add <name> <command>`, e.g. `/mpadmin action add daybreak time set day`. Each command is checked when you add it. In the panel, click once to arm an action and again to run it; it runs as you, where you stand. `/mpadmin action list|remove <name>|run <name>` work from chat too.

Everything in the panel runs with your own permissions, so it can't do anything you couldn't type.

**Shop setup screen:** click a listing's first slot while holding an item, or shift-click one from your inventory. Use the red/green panes to change quantity and price (left = small, right = medium, shift = large step). The chest/hopper button switches the whole shop between **Selling** and **Buying**. Sneak + right-click your own sign to see what customers see.

## Configuring

- **Server config:** `config/marketplace-synced.toml` (on 26.2 there is no per-world override folder). It covers starting balance, shop sign text, auction fees/limits/duration, trade countdown, homes (on/off, max, fee, cooldown), `/spawn` (on/off, fee, cooldown, exact spawn), whether `/fund` contributions are announced, mob drops and anti-farm, and sell-price floor and recovery.
- **Sell prices:** `data/marketplace/marketplace/sell_prices/default.json`. Override it from any datapack or KubeJS by adding a file with the same path, or a new file in that folder:
  ```json
  { "entries": [
      { "item": "mymod:ruby", "price": 8 },
      { "tag": "c:ingots/tin", "price": 3, "count": 64 },
      { "item": "minecraft:emerald", "price": 0 }
  ] }
  ```
  Prices are in copper per bundle of `count` items. `price: 0` removes an item. Run `/reload` to apply changes.
- **Server shop catalog:** `data/marketplace/marketplace/server_shop/*.json`, one file per category (`name`, `icon`, `order`, `entries` with `item`/`count`/`price`).
- **Permissions** (LuckPerms and others): `marketplace.command.{bal,bal.others,baltop,pay,withdraw,deposit,sell,shop,ah,mail,trade,home,spawn,fund,commands}`, `marketplace.shop.create`, `marketplace.acceptor.place` (everyone by default; without `command.commands`, plain `/help` is vanilla's); `marketplace.admin.eco`, `marketplace.admin.shops`, `marketplace.admin.fund`, `marketplace.admin.panel` (OP 2 by default).
- **Transaction log:** `logs/marketplace-transactions.log`.

## For other mods

```java
import com.marketplace.api.MarketplaceAPI;

if (MarketplaceAPI.withdraw(player.getUUID(), 500, "myplots:plot_purchase")) { /* 5g paid */ }
MarketplaceAPI.deposit(uuid, 25, "myquests:reward");
MarketplaceAPI.transfer(buyer, seller, 120, "myauction:sale");
MarketplaceAPI.notify(seller, "Your item sold!");   // queued if offline
String text = MarketplaceAPI.format(123);            // "1g 2s 3c"
MarketplaceAPI.sendMail(uuid, stack);                // into their /mail box, works offline
MarketplaceAPI.removeShopsIn(dim, min, max);         // forget shops in a box before wiping it
```

Listen to `com.marketplace.api.SaleCheckEvent` and call `refuse("why")` to keep an item out of `/ah`, `/trade` and chest shops.

Listen to `com.marketplace.api.TransactionEvent.Pre` on `NeoForge.EVENT_BUS` and cancel it to block a transaction. Listen to `TransactionEvent.Post` to react after one.

## Layout

```
api/       MarketplaceAPI, TransactionEvent, SaleCheckEvent (public)
economy/   Money, Economy, EconomyData, TransactionLog
command/   EconomyCommands, MarketCommands, CommandList (/commands and plain /help)
item/      coins, pouch, registration
sell/      SellPrices (datapack loader), MarketData (supply/demand), SellMenu
shop/      Shop, ShopData, ShopManager (signs + protection), ShopTrade, owner/customer menus,
           ServerCatalog + ServerShopMenu (/shop)
auction/   AuctionData, AuctionHouse (fees, expiry), AuctionMenu, MailMenu
trade/     TradeManager (requests), TradeSession, TradeMenu
home/      HomeData, HomeCommands, SpawnCommand, SpawnPoint (exact spawn)
fund/      Fund, FundData, Funds (contribute, run reward, cancel), FundCommands, FundMenu
admin/     AdminPanelMenu (/mpadmin), CommandCatalog (the reference pages), AdminActions + AdminCommands (quick actions)
block/     Coin Acceptor block, block entity and settings menu
gui/       ServerMenu: server-only chest menus, so no client code is needed
mob/       MobCoinDrops with per-chunk anti-farm
mixin/     HopperBlockEntityMixin (hides shop chests from vanilla hoppers), PrepareSpawnTaskMixin (first join at the exact spawn)
test/      GameTests
```
