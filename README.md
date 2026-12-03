# Creative Backpack

A creative-style catalog backed by finite survival stock, not a new item type.
Minecraft 1.21.1 / Java 21. Prototype: Fabric, Forge and NeoForge source sets.

## Default entry point

Install the mod on both sides, enter Survival, and press **B** (configurable).
The upper grid uses the registered creative tabs, including tabs added by mods.
Click your inventory below to deposit; click an upper slot to withdraw.
Left click transfers up to one normal stack; right click transfers one item.
Zero-stock entries are dimmed; nonzero counts appear at the lower right.
Hover over a catalog item for the exact count. An inventory that cannot accept
the entire withdrawal leaves the remainder in storage.

The screen uses vanilla creative sprites and a custom survival interaction layer.
This is not a replacement for the actual creative-mode screen. No creative give
or clone actions are available. Modded entries supplied by creative tabs follow
those tabs; search also includes enabled item defaults and stored variants.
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
inventory slots and try withdrawing, then relaunch and check the saved counts.
Repeat with a mod that adds a custom creative tab on each loader. For dedicated
servers confirm the host and client use matching mod builds.
