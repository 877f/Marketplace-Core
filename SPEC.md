# Marketplace Core — Design Spec

Mod ID: `marketplace` · Loader: NeoForge 26.2.0.95 · Minecraft: 26.2 (Java 25) · Focus: dedicated servers (works in single-player)

Status: v0.2.0 implemented. See `README.md` for how to build, test and use it.

Marketplace Core is the economy base for a family of mods. The planned plot/market-area mod (see `marketplace.md`) builds on it.

---

## 1. Currency

- Three tiers: **1 gold = 10 silver = 100 copper**.
- Every balance is stored as a single `long` count of copper. It is displayed as tiers, e.g. `3g 4s 7c`.
- **Virtual balance and physical coins are the same money.**
  - `/withdraw <amount>` turns balance into coin items (largest denominations first).
  - Right-click a coin (or use `/deposit`) to put coins back into the balance.
- Coin items: Copper Coin, Silver Coin, Gold Coin.
- **Coin Pouch** item: holds coins in one inventory slot. The tooltip shows the total. Right-click pulls every loose coin in your inventory into the pouch. Sneak + right-click empties it back out as coins. `/deposit` also empties pouches into your balance.
- **Death:** carried coins (and pouches) drop like normal items. The virtual balance is never lost.
- New players get a **configurable starting balance** (default `1g`).

## 2. Commands

| Command | Description | Default permission |
|---|---|---|
| `/bal`, `/balance [player]` | Show a balance (other players' balances need a permission) | everyone (self) |
| `/baltop`, `/topbal [page]` | Server-wide richest list (admins can be hidden via config) | everyone |
| `/pay <player> <amount>` | Send money (works for offline players too) | everyone |
| `/withdraw <amount>` | Balance → coins (only if they fit in empty inventory slots) | everyone |
| `/deposit` | All coins and pouch contents in your inventory → balance | everyone |
| `/sell` | Open the sell-to-server GUI | everyone |
| `/eco give\|take\|set <player> <amount>` | Admin balance control (online or offline players) | op / `marketplace.admin.eco` |

Amount arguments accept `150`, `1g5s`, `2s`, `30c`. A plain number means copper. Sell prices reload with vanilla `/reload`. The config reloads automatically when its file is saved.

**Permissions:** uses NeoForge's PermissionAPI with nodes `marketplace.command.<name>`, so LuckPerms works. Without a permission plugin, admin commands require OP level 2.

**Transaction log:** every balance change (pay, shop, sell, eco, withdraw/deposit, API call) is appended to `logs/marketplace-transactions.log` with timestamp, source, target, amount and reason.

## 3. Chest Shops

- Placing a sign on the side or top of a chest (sneak to place it without opening the chest) with line 1 = `[Shop]` (case-insensitive; trigger text is configurable) creates a shop owned by the placer. The sign is then rewritten (owner name and mode) and waxed so it can't be edited.
- Owners sneak + right-click their own sign to preview the customer view.
- The owner right-clicks the sign to open the **owner GUI**:
  - Mode: **Selling** (customers buy from the chest) **or Buying** (customers sell into the chest). The mode applies to the whole chest; selling and buying can't be mixed.
  - Up to **3 item listings**, each with an item template, a quantity per trade and a price.
- Other players right-clicking the sign open the **customer GUI** and can buy/sell the listed items. Money moves between balances, and stock moves in or out of the chest.
- Buying shops require the owner to have enough balance. Selling shops require stock. Both show a clear message on failure.
- Double chests are supported.
- **Protection:**
  - Only the owner can open the chest, break it, or break or edit the sign.
  - Hoppers, hopper minecarts and other automation cannot insert into or extract from shop chests. Vanilla hoppers are blocked by a mixin. Modded pipes see an empty inventory through the item capability.
  - Explosions and block-breaking mobs (wither etc.) do not destroy shop chests or signs.
  - Other players can't place a chest next to a shop chest (that would let them open it as a double chest).
  - Admins (`marketplace.admin.shops`) can open, manage and break any shop.
  - If a shop's sign or chest disappears some other way (pistons, `/setblock`), the shop is removed and the owner is told.
- **Notifications:** the owner gets a chat message on each sale if online. If offline, they get a summary at next login. A warning is sent when a selling shop runs out of stock, or a buying shop's owner can't afford the next trade.
- Must stay compatible with the future plot mod (shops can sit inside protected market areas).

## 4. Sell to Server (`/sell`)

- `/sell` opens a chest-style GUI. Players **drag** or **shift-click** items into it.
- Items not on the sell list are refused (they stay in the player's inventory).
- Hovering the **Confirm** button lists every item type put in: count, payout, current unit price and % of base. It also shows any leftover that will be returned, and the total payout.
- Closing without confirming returns everything. Leftovers smaller than a price bundle are returned on confirm.
- Items are never lost when the player leaves with /sell or /trade open (or anything on the cursor, in any menu). On disconnect and /stop they go back into the inventory before the player is saved, with anything that doesn't fit sent to /mail. On death they drop with the rest of the inventory, or with keepInventory are kept (overflow to /mail).
- Sell-only: the server never sells items back.

### Dynamic pricing (global supply/demand, "moderate")
- Each item has a `base` price. Server-wide sales push its multiplier down. It never drops below **25%** of base and recovers toward 100% over about **24 real hours**.
- All tuning values are in the config.

### Price list (data-driven: `data/<ns>/marketplace/sell_prices/*.json`)
Prices are per **bundle** (`count` items). Partial bundles are not paid and are returned.

**Low tier**
| Item | Price |
|---|---|
| Raw Copper | 4c / 64 |
| Raw Iron | 8c / 64 |
| Raw Gold | 16c / 64 |
| Terracotta (all colours) | 3c / 64 |
| Glazed Terracotta (all colours) | 6c / 64 |
| Concrete (all colours) | 5c / 64 |
| Quartz Block | 12c / 64 |
| Golden Carrot | 10c / 64 |
| Pumpkin Pie | 6c / 64 |
| Honey Bottle | 4c / 16 |
| Chorus Fruit | 5c / 64 |
| Nether Quartz | 4c / 64 |
| Glowstone Dust | 4c / 64 |
| Magma Cream | 8c / 64 |

**Mid tier**
| Item | Price |
|---|---|
| Diamond | 5c |
| Emerald | 2c |
| Amethyst Shard | 1c / 8 |
| Iron / Gold / Diamond Horse Armor | 5c / 10c / 25c |
| Enchanted Golden Apple | 50c |
| Blaze Rod | 1c |
| Ghast Tear | 5c |
| Wither Skeleton Skull | 30c |
| Phantom Membrane | 1c |
| Music Disc (any) | 20c |
| Pottery Sherd (any) | 8c |

**High tier**
| Item | Price |
|---|---|
| Ancient Debris | 1g |
| Netherite Scrap | 1g |
| Netherite Ingot | 4g 5s |
| Nether Star | 10g |
| Dragon's Breath | 25c |
| Shulker Shell | 50c |

## 5. Mob Coin Drops

- Hostile mobs killed by a player (directly or with kill credit) have a configurable chance to drop coins. The default is 10% for 1–3c.
- **Anti-farm (area kill density):** kills are tracked per chunk. Each kill in a chunk reduces that chunk's drop multiplier (configurable rate), and the multiplier slowly recovers over time. Mob-farm kill chambers therefore produce few coins.

## 6. Developer API

A public Java API for companion mods (`com.marketplace.api.MarketplaceAPI`):
- `getBalance(UUID)`, `has(UUID, long)`, `deposit(UUID, long, reason)`, `withdraw(UUID, long, reason)`, `transfer(UUID from, UUID to, long, reason)`.
- A `TransactionEvent.Pre` (cancellable) and a `TransactionEvent.Post` on the NeoForge event bus.
- Formatting helpers: `format(long)` → `"1g 2s 3c"`, `parse(String)`.

## 7. Config & Data

- Server config (`config/marketplace-synced.toml`; no per-world override on 26.2): starting balance, shop trigger text, max quantity per trade, mob drop chances, anti-farm rates, sell-price floor/drop/recovery, baltop hide-admins.
- Sell prices are loaded from datapack JSON (`{"item": ...}` or `{"tag": ...}`, price in copper, optional `count`; a later datapack can override an entry or remove it with `"price": 0`). Vanilla `/reload` reloads them.
- KubeJS: the JSON datapack works out of the box. Script events come later.

## 8. Admin / Server Shops (v0.2)

- **`/shop`** opens the server catalog: a category page, then up to 45 items per page. Click an item to buy it from the server's infinite stock. Money leaves the economy.
- Catalog files: `data/<ns>/marketplace/server_shop/*.json`, one file per category (`name`, `icon`, `order`, `entries` of `item`/`count`/`price`). The defaults are Building Blocks, Decoration, and Rare & Uncraftable. Buy prices are always above the `/sell` price of the same item.
- **`[AdminShop]` signs** (admins only, trigger configurable) work like player shops but need no chest. They have infinite stock, and their money goes to or from the server. Each sign can be selling or buying.

## 9. Trade Window (v0.2)

- `/trade <player>` sends a clickable request (expires after 60s). `/trade accept` and `/trade deny` answer it. If both players request each other, the trade starts.
- Each player has a 4x4 offer area plus a money offer (+/- buttons). The partner's offer is mirrored on the right.
- Both click **Ready**. Any change to either offer clears Ready for both. After a 3s countdown, items and money swap at once.
- Closing the window, logging out, dying or /stop cancels the trade: each player gets their own items back (a player who left gets them as above), and no money moves.

## 10. Auction House & Mail (v0.2)

- `/ah` (or `/auction`) browses fixed-price listings, newest first. Clicking a listing opens a confirm screen.
- `/ah sell <price>` lists the stack in your main hand. The listing fee is 2% of the price (minimum 1c, not refunded). A 5% sale tax comes out of the seller's payout. Each player can have up to 10 active listings.
- Sellers are paid even when offline and are notified then or at their next login.
- Unsold listings expire after 48h and go to the seller's **`/mail`**. Click an item to take it, or use Take all. Players with mail are reminded when they log in.
- Not in this version: cancelling your own listing, and search/sort.

## 11. Homes (v0.2)

- `/sethome [name]`, `/home [name]`, `/delhome <name>`, `/homes` (click a name to teleport).
- `/home [name]` first shows the home, the fee and your balance with a **[Confirm]** button; nothing is charged and nobody moves until it is clicked. The button runs `/home <name> confirm <token>`; the token works once and expires after 30s, so a double click can't charge twice. The home, cooldown and balance are checked before the button is shown and again on confirm. Clicking a name in `/homes` goes through the same confirmation. With the fee set to 0 there is no confirmation. A home named "confirm" works like any other.
- Defaults: 3 homes, 100c per teleport (refunded if the teleport fails), 30s cooldown. Changing the default only affects new config files: an existing `marketplace-synced.toml` keeps its `teleportFee`. Teleporting across dimensions is allowed. Everything is configurable, and homes can be disabled for servers that use another homes mod.

## 12. Coin Acceptor (v0.2)

- A block that emits a redstone pulse (signal 15) when paid. The price is set by its owner (default 10c; 0 makes it a plain button).
- Paying uses the coins or pouch in your hand if they cover the price, with change given back. Otherwise the price comes from your balance. Payments go to the owner's balance. The owner can trigger it for free.
- The owner opens the settings with sneak + right-click and an empty hand: price, pulse length (0.1s–60s), and total earned.
- Only the owner or an admin can break it. It is very blast-resistant. Placing one needs `marketplace.acceptor.place`.

## 13. Server funds (v0.3)

- Players chip in toward a goal for a reward for the whole server. Several funds can be open at once. `/fund` opens a menu: amount buttons add up a pending amount, and nothing is taken until **Confirm**. `/fund give <name> <amount>` does the same from chat. A contribution is capped at what the fund still needs, and a fund that has met its goal takes no more.
- Admins (`marketplace.admin.fund`) create funds, save reward commands, and run them. Commands are parse-checked when added. They run only when an admin triggers them after the goal is met, as that admin (their permissions, their position), then the fund closes. Triggering needs confirmation: `/fund run <name>` and the chat **[Run reward]** button list the commands (or say plainly that there are none, so confirming only closes the fund) with a **[Confirm]** button that runs `/fund run <name> confirm`, and the menu's **Run reward** needs a second click. The console runs them with full permission at world spawn.
- Cancelling refunds every contributor exactly what they gave, to their balance (works offline, with a message on next login).
- The goal being met is always announced; individual contributions are announced unless `funds.announceContributions` is false. Saved in `world/data/marketplace/funds.dat`.

## 14. Admin panel (v0.4)

- `/mpadmin` (`marketplace.admin.panel`, OP 2 by default) opens a server-side chest menu, so no client code is needed. It has menu shortcuts (shop, sell, auction house, mail, funds, and ready funds when there are any), a command reference by category, server stats, and quick actions.
- The command reference is checked against the live command tree: a viewer only sees commands they can use, and the Plots and Aircraft categories only appear with Marketplace Plots and Marketplace Aircraft installed. Entries either open a menu, run and close the panel (the answer is in chat), or close the panel and send a chat button that types the command to finish.
- Quick actions are named commands (`/mpadmin action add|remove|list|run`), parse-checked when added and saved in `world/data/marketplace/admin_actions.dat`. In the panel they need two clicks. Everything runs as the admin who clicks, with their permissions, at their position.

## 15. Items that can't be sold (v0.5.1)

- `SaleCheckEvent` lets another mod keep an item out of `/ah`, `/trade` and chest shops, with a message for the player. Marketplace Aircraft uses it for aircraft that have an owner, since the buyer couldn't place them.

## Later
- Plot/marketplace-area mod (`marketplace.md`, repo `minecraft-marketplace`), which will use this API
- Auction: cancel own listing, search/sort
- KubeJS script events (the JSON datapacks already work with KubeJS)
- Coin Acceptor accepting coins from hoppers
