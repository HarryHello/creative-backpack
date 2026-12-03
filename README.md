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
  page arrows appear if they do not fit. The saved-hotbar tab is a finite-stock
  preview, not a creative save/load or item-copy shortcut.

Client and dedicated server must both use the same build. Existing stock data
is unchanged by the new UI and networking.
Stacks differing in data components are separate records. Storage survives
logout/restart and is attached to a world/player identity, not to an item stack.

## Source layout

- `common/`: platform-independent inventory arithmetic and storage scopes.
- `minecraft/`: shared screen, keyboard adapter logic, server inventory transfers,
  persistence, and packet models using Mojang mappings.
- `fabric/`, `forge/`, `neoforge/`: loader initialization, key binding and networking.

The default adapter opens `player/<uuid>`. Future item and block adapters can
resolve an authorized scope of their own or reference that scope. The alpha
packages the key adapter with the core; standalone item/block add-ons and a
stable entry-point API are not included yet.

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
- Forge and NeoForge entry points: source included; full builds and game
  smoke tests are still required. Do not use on an important world yet.

For an in-game smoke test, first use a disposable world: deposit and withdraw
ordinary and modded stacks, check two distinct damaged tools, fill all 36
inventory slots and verify a withdrawal still goes to the cursor, then relaunch and check the saved counts.
Repeat with a mod that adds a custom creative tab on each loader. For dedicated
servers confirm the host and client use matching mod builds.
