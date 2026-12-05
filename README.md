# Creative Backpack

A creative-style catalog backed by finite survival stock, not a new item type.
Minecraft 1.21.1 / Java 21. Prototype: Fabric, Forge and NeoForge source sets.

## Default entry point

Install the mod on both sides, enter Survival, and press **B** (configurable).
Category tabs use the regular creative layout: catalog above, quickbar below.
Search has its own compass tab. The bottom-right chest tab is the actual survival
inventory, with armor, offhand, 2×2 crafting, and the recipe book instead of a
creative deletion slot. They share the real survival cursor.

- With an empty cursor, left-click a catalog item to pick up at most one legal
  stack, or right-click to take one item. The real survival slots keep vanilla controls.
- To store items, pick them up normally and click anywhere in a catalog grid:
  left-click stores the carried stack, right-click stores one. Shift-click a
  quickbar item in a catalog tab as a shortcut. Storage indexes the actual item,
  regardless of which catalog cell is clicked.
- Zero-stock item icons are translucent without altering the slot background;
  nonzero counts appear at the lower right. Labels keep up to one decimal
  digit (truncated, not rounded up), using k/M/B/T and scientific notation
  above the trillions.
  Hover over an item for its exact count. Mod-added tabs populate automatically;
  tab-page arrows appear if the category tabs do not fit. The bookshelf tab shows
  individual modified items (damage, enchantments, custom data, etc.), not
  creative shortcuts. Its field matches the search tab, and the scroll bar
  browses server-paged stock without page-number controls. The main Search tab
  can also find authorized stocked variants. Identical instances may share
  a count on disk, but usually appear in separate slots. A plain book with a
  single max-level stored enchantment shares its catalog slot with exact copies
  of that canonical book. Lower levels, multiple enchantments, custom names and
  other modifications stay in the independent tab and remain searchable.
  Books still leave the backpack in legal single-book stacks.
- By default the registry fallback does not list empty operator-only items.
  Operators can enable Controls → Operator Items Tab to see the catalog.
  Already stored operator items remain searchable inventory; withdrawing one
  does not grant vanilla permissions to use or place it.

Client and dedicated server must both use the same build. Stacks differing
in data components are separate records. Back up the world before upgrading.

## Source layout

- `common/`: platform-independent inventory arithmetic and storage scopes.
- `minecraft/`: shared screen, keyboard adapter logic, server inventory transfers,
  persistence, and packet models using Mojang mappings.
- `fabric/`, `forge/`, `neoforge/`: loader initialization, key binding and networking.

## Container sidebar and transfer key

On supported vanilla screens, press **B** or click the chest button. In
storage screens (chest, barrel, shulker box, hopper, dispenser and dropper),
the catalog replaces the lower inventory area. The actual container slots
stay above and the actual hotbar stays below, with creative tabs on the outer
edges and one shared cursor. The catalog shows fewer rows when vertical space
is tight. Its inventory tab returns to the regular container screen. Crafting
and furnace recipe screens keep the left-side catalog and the recipe-book
switch. The in-menu button avoids registered widgets and slots; B still works
when there is no room. Click stock to withdraw or click the catalog while
carrying an item to deposit.

Survival, creative, and adventure can use the backpack normally when allowed
by server policy. Spectators may browse their authorized stock but cannot
modify it, take items, or deposit them. Automated placement and restock
support stays survival-only.

Hover an ordinary inventory/container slot and press **G** (rebindable) to store
the slot's stack, including from a backpack's survival inventory tab or hotbar. Existing Shift-click behavior is unchanged. An open panel is the
explicit destination; without a panel, the shortcut targets the personal bag
only if direct access is allowed. The server checks the live menu, slot, contents,
and access permissions. Armor, craft inputs/results, furnace output, and custom
menus are not targeted by the G shortcut.

The vanilla Pick Block binding can use finite personal stock if vanilla cannot
find the targeted block item in your inventory. In a backpack view, middle-drag
can fill eligible slots from authorized stock. It honors normal stack limits
and cannot fill take-only slots. Picking or dragging never generates an item.

Pack authors can set `allowDirectAccess=false` in
`config/creative_backpack-server.properties` and restart. This blocks both
opening the personal bag directly and using G without a permitted panel. It does
not block authorized add-on entry points. Use `BackpackAccess.openPanel(...)`
to open a bag attached to an existing supported screen without replacing it.

## Automatic pickup

Press **H** (rebindable) to toggle the personal pickup preference. Fabric
also exposes this setting through the optional Mod Menu integration while in
a world. Mod Menu never edits the server's policy. Auto pickup is off for
each player until enabled and only absorbs ordinary stacks of an item already
stocked in that player's bag. It uses the real pickup event path, never a scan
or increased radius; when disabled, disallowed, or unsuitable, the normal
inventory path is untouched. It never targets whatever shared bag happens
to be on screen.

In `config/creative_backpack-server.properties` set `autoPickup=off`,
`autoPickup=player` (default), or `autoPickup=managed`. In managed mode an
add-on registers a `BackpackAccess.registerAutoPickupProvider(id, guard)`
predicate. Upgrade ownership/lifecycle is the add-on's responsibility. The
global off setting cannot be overridden by providers or by client preferences.

## Recipe-book materials

When enabled, the recipe book on the survival inventory, workbench, furnace,
blast furnace, and smoker counts ordinary materials from the authorized bag.
The open backpack panel determines the bag; without a panel, direct access
to the personal bag must be allowed. The client receives bounded item counts,
not a list of item stacks or individual gear. Repeated clicks can add batches
to the matching recipe already in the input grid; an unrelated or incompatible
occupied grid is left to vanilla. Modified gear is never automatically taken
from storage.

The server checks the same unlocked recipe, current menu/bag and slot capacity
before moving anything. It uses the vanilla ingredient matcher, takes ordinary
materials at hand first, and uses the bag for missing items. Result collection
and recipe remainders are still vanilla. Closing a supported menu offers items
to vanilla inventory first. A remainder that would drop can go back into an
authorized backpack; if that isn't possible, vanilla still handles the
remainder. Pack owners can set `allowRecipeBook=false`
in the server policy; players can also turn off recipe inputs in the Fabric
Mod Menu settings when permitted.

## Storage and add-on entry points

The B key opens a personal bag keyed by the player's UUID. Alpha.13 stores
all backpacks in the world's `data/creative_backpack.sqlite3` file. Back up
the world while it is stopped, or use a SQLite-aware backup that includes
in-flight WAL data. Do not copy just the main database file from a busy server.
**Older Creative Backpack .dat inventories are not migrated.** They are left
untouched, but stock in a world first opened with alpha.13 starts empty.
Vanilla inventories are unchanged.

Ordinary stock stores the registry item ID plus an exact decimal quantity.
Unmodified tools can stack here even when vanilla does not stack them.
Independent stock stores the full canonical item NBT, including components,
in a separate table in the same database. Ordinary catalog, recipe checks
and the sidebar's ordinary tabs do not load that table. The independent and
search tabs read individual stock in batches as needed and render each
modified item separately. A direct count
looks up the exact variant. The first mutation of independent stock in a bag
initializes that bag's independent ledger in memory. Large counts of identical
gear are still represented as one quantity and expanded only for display.

A dedicated writer commits coalesced changes across bags at most once per
second of ticking, using SQLite WAL with synchronous FULL. It commits or
rolls back a whole batch; changes remain pending after a failed background
commit. Explicit flushed saves and clean shutdown wait for persistence.
Game interactions remain on the logical server thread. SQLite cannot commit
in the same transaction as Minecraft's player, block or other mod saves.

Server-side add-ons can call `BackpackAccess.create(server)` and store the
resulting shared UUID in a block or item. They reconstruct the address using
`BackpackId.shared(uuid)` and call `BackpackAccess.open(player, id, guard)` on
interaction. To target the player's B-key bag instead, use
`BackpackId.personal(player.getUUID())`. Multiple access points may reference
the same shared UUID. Store the ID only, never the stock, in a block entity
or component. Removing an access point doesn't erase the bag.

The ID grants no permission. On the logical server thread the add-on supplies
a guard checking the actual access point, loaded chunk, dimension, distance
and any ACL. The guard is checked when opening and again on each storage action
and shared-stock notification. The personal namespace also enforces its UUID
owner. Clients send actions for their current server-issued session only; they
cannot choose an arbitrary storage ID. The API does not force-load chunks and
does not include a block, recipe, removal API or permission system.

### Multi-source views and operator commands

`BackpackAccess.openView(player, view, entryGuard)` opens the full creative-style
backpack from the normal inventory menu. Provide an ordered list of up to 16
distinct `BackpackView.Source` entries (ID, optional display alias, permission
callback) and an optional default deposit ID. The first occurrence wins on
duplicate IDs. Sources may be personal, item-bound, or shared; a personal
source is optional and can only belong to the viewing player. The server sends
only visible stock and source labels. The tooltip distinguishes view-only
quantities, and the top-left control cycles through authorized deposit targets.
The view will not silently pick another destination if the current one stops
allowing deposits. Stock is not copied or duplicated into a new store.

Withdrawals use the live stock from extractable sources in the supplied order,
up to one legal stack (one on right-click, or for independent variants). The
server plans the full withdrawal before changing any bag or the cursor.
Access is rechecked at each request and periodically while open. A view is not
used as an aggregate source by recipe books, automatic pickup or item
transport. A SQLite save batch can commit multiple backing bags together; it cannot atomically commit vanilla player data.

Operator commands require permission level 3. Use a direct namespaced command,
such as `/creative_backpack:create Public`. An unclaimed short name such as
`/create` is also available after other mods have registered their commands.
An existing name like `/list` is never replaced. The old `/creativebackpack create`
syntax remains as a compatibility alias when that root is free. A shared bag
is addressed by its UUID; a personal bag uses `player-<uuid>`.

- `list [page]`, `inspect <bag> [page]`, `count <bag> <item>`
- `create [name]`, `rename <bag> <name>`, `clearname <bag>`
- `add|remove|set <bag> <item> <amount>` (vanilla item argument, including
  data components; remove refuses an insufficient count)
- `delete <bag> confirm`, `restore <bag>` (archive and restore; the ID,
  ACL and contents are preserved)
- `grant <bag> <player> read|insert|extract|both`,
  `revoke <bag> <player>`, `permissions <bag> [page]`
- `view <source> [source ...]`: for an in-game survival operator, opens a
  view that honors the operator's stored permissions. Use `personal` for
  your own bag. The first source is the default deposit target if it allows insertion.

For example, use `/creative_backpack:create Public`, then use the returned UUID
in `/creative_backpack:add <uuid> minecraft:stone 60`,
`/creative_backpack:grant <uuid> @s both`, and
`/creative_backpack:view personal <uuid>`.
ACL grants are opt-in for
add-ons: use `BackpackAccess.storedPermission(player, id)` in your source
callback, in addition to your own live possession/block/side checks.
They do not override the permissions of other independently defined entry points.

### Automation (add-on API)

A block opening a backpack is not automatically an item transport endpoint.
An add-on can expose its own input, output, or filtered side through its
loader's item transport API. Bind it to an **existing shared** backpack ID;
player-personal bags are not available through this automation API. As with
opening the UI, check the live block and its configured ID, the already-loaded
chunk and the access policy. Use an input or output guard appropriate to the
specific side and operation. Do not trust any ID sent by a client.

On the logical server thread, use
`BackpackAccess.beginTransfer(server, id, guard)` within one tick:

- `getCount(sample)` reads an exact `BigInteger` count for that item and its
  complete data components, including changes staged in this transfer.
- `insert(offered)` stages up to one legal stack and returns what was not
  accepted, without modifying the argument.
- `extract(sample, requested)` stages up to one legal stack of the precise
  variant, or returns an empty stack. Individually stored variants move one at
  a time. An output endpoint chooses which variant to offer.
- Scope a transfer with try-with-resources. Closing without `commit()` makes
  it a preview or rollback. A false commit result means nothing was applied
  (the guard changed, the tick ended, or an observed stock count changed).
  Publish the result only after commit. No API sets arbitrary counts.

For example, a controlled input endpoint can begin a transfer with the
side's input guard, stage the offered stack, call `commit()`, and report the
original stack intact on failure or the staged remainder on success. In a
simulation, return the prospective remainder without committing and repeat
the checks during the real call. Only the real caller may deduct the amount
accepted. For output, do not hand out a staged result on a failed commit.

This is a loader-neutral staged operation for one backpack, not a transaction
over another mod's inventories or disk files. An adapter must coordinate both
ends of the move; in particular, an adapter participating in Fabric Transfer
API transactions must honor their final commit and rollback. Do not commit
the backpack on a simulated call or on a nested Fabric transaction that can
still abort. Do not use a late fallible commit after another inventory has
committed irreversibly. Loader-specific endpoints and their transaction
bridges are not included in the base mod. This API uses the same world storage backend as player interactions.

### Optional recipe viewers

On Minecraft 1.21.1, hover a backpack catalog item, an independent item, or a
stack in the container side panel, then use your installed viewer's **Show
Recipes** or **Show Uses** key. Zero-stock catalog entries can still be looked
up. The vanilla hotbar and inventory already use the viewer's normal slot
handling. These integrations only supply a copy of the displayed item for
lookup; they do not allow recipe transfer from the backpack or change its stock.

JEI 19.23.0 or newer in the 1.21.1 series, REI 16.x and EMI 1.1.x use their
native plug-in discovery. Install the relevant viewer build for your loader;
no viewer is required to run Creative Backpack. Test one viewer at a time.
The compatibility paths do not add their own hotkeys.

### Optional inventory and material-list integrations

- **Item Scroller (Fabric 1.21.1):** hold its **Move Stack** modifier (default
  Shift) and scroll over a catalog item or a supported live slot while the
  backpack is open. Up sends one stack from the hovered side to the other;
  down pulls one matching stack from the other side. Its reverse-stack-scroll
  setting is honored. Its **Move Matching** modifier (default Left Alt)
  instead transfers all identical stacks that fit, still distinguishing
  different names and other components. Plain wheel still browses the catalog.
  The cursor must be empty; the server validates the active bag, destination
  and stock, and leaves excess in storage.
- **Sorting:** the independent page's **A–Z** control sorts the view by item
  type and then name; it does not merge stacks, move items or reorder storage.
  With Item Scroller's Sort Inventory option enabled, its configured
  binding (default R) does the same over that page, and continues to sort real slots elsewhere. A view with more
  than 1,024 distinct variants keeps its original order and reports the limit.
  Other sorters can opt into the display action via `BackpackPanel.sortIndependent`
  instead of trying to swap virtual items as though they were vanilla slots.
- **Litematica (Fabric 1.21.1):** use
  `/creativebackpack enable_litematica_read_backpack set true` (or `set false`).
  Omit `set true` to check the current value. The same switch is under
  **Mod Menu → Creative Backpack → Configure**. Off by default. The command and
  switch save a client preference, not a server rule; only the subsequent query
  for ordinary **personal** backpack stock goes to the server and still requires
  direct access. This does not auto-withdraw items.
- **Automatic material fetch (Fabric 1.21.1):** supported for Litematica
  0.19.61 Easy Place and Litematica Printer 3.5.0-sakura.7. Enable
  `/creativebackpack enable_placement_backpack_fetch set true`.
  Only when no matching block is carried, the server can withdraw up to one
  legal stack from your personal backpack into an empty inventory slot.
  Easy Place may need another click; Printer can retry on its next scan.
  The backpack never sends a placement or changes the companion's checks.
- **Tweakeroo (Fabric 0.21.61):** enable
  `/creativebackpack enable_tweakeroo_backpack_restock set true` and
  Tweakeroo's own hand-restock function. It refills a still-empty hand only
  after the normal carried-inventory lookup fails. Only unmodified stackable
  items qualify; pre-restock, tool swapping and elytra switching are not
  included. Other sorters do not automatically gain virtual sorting shortcuts.
- The two auto-fetch switches are also in **Mod Menu → Creative Backpack →
  Configure**. Both default off, and a world or server admin must also set
  `allowCompatAutoFetch=true` in `config/creative_backpack-server.properties`
  and restart. The server setting authorizes a limited no-GUI withdrawal from
  the player's personal backpack, not proof that a particular client mod made
  the request. Packs with `allowDirectAccess=false` cannot use it.

## Build / verify

Install JDK 21 and Gradle 8.10.2. Run from the root:

```sh
bash scripts/test-core.sh
gradle -p fabric build
gradle -p forge build
gradle -p neoforge build
```

Build artifacts, if the builds pass, are under the individual loader's
`build/libs/`. Fabric also requires Fabric API for 1.21.1.

### Initial validation

- Pure Java core: oversized stock, stack cap, partial and rejected transfers,
  zero balances, distinct components and independent/shared storage scopes.
- Shared Minecraft code and Fabric entry points: compiled against official
  Minecraft 1.21.1 mappings and released Fabric APIs.
- The alpha.13 CI build packaged Fabric, Forge, and NeoForge. Its Fabric 1.21.1
  dedicated server passed save, stop, and restart checks for ordinary and modified stock.
  Use a disposable world to verify gameplay on your own loader and modpack.

For an in-game smoke test, first use a disposable world: deposit and withdraw
ordinary and modded stacks, check two distinct damaged tools, fill all 36
inventory slots and verify a withdrawal still goes to the cursor, then relaunch and check the saved counts.
Repeat with a mod that adds a custom creative tab on each loader. For dedicated
servers confirm the host and client use matching mod builds.

### Optional item debt integration

Register one server-side `BackpackDebt` provider during add-on initialization.
The provider owns persistence and the policy that assigns per-player balances
by registered item type (all component variants of the same item share that
balance). Creative Backpack ships no ledger and does nothing without a
provider. Only the affected player's open view receives their balances. Call
`BackpackDebt.refresh(player)` on the server thread after any changes outside
the pickup callback.

While an item has a positive debt, its balance is displayed separately, and
the player's Creative Backpack withdrawals and backpack-funded recipe-book
use are blocked, including in shared views. An eligible item-entity pickup
offers only the smaller of the debt and the stack count to the provider.
The provider commits the repayment and returns the consumed amount; the
backpack shrinks the real stack and passes the remainder to the usual pickup
path. This operates before, and independently of, the normal automatic
pickup setting and never credits the paid items to backpack stock.

The provider must not mutate the item entity or inventory, nor throw after
committing a repayment. Player-wide restrictions on vanilla operations,
loans, and non-player automation remain add-on responsibilities. Depositing
from the cursor or a slot is not a repayment.
