# TidyUp

![TidyUp in game](docs/thumbnail.png)

Sort, fill stacks, restock and transfer for inventories and containers, with a **server-side fast path**, **item locks** and **Traveler's Backpack** support. Fabric, Minecraft 26.3. Install it on the client and, for the fast path, on the server.

**Report issues to:** https://github.com/LeivurGargiulo/TidyUp/issues

An independent, from-scratch alternative inspired by the feature set of ClientSort and ItemLocks. It shares no code with either.

**Recommends [LeivurUI](https://github.com/LeivurGargiulo/LeivurUI)** (shared GUI library) on the client for the options and policy screens, tooltips and toasts. Without it TidyUp still works with plain vanilla buttons and messages. The server does not need it. To build from source, put `leivurui-<version>+26.3.jar` in `libs/`.

## How it works
- **Server has TidyUp:** one packet per operation. The server moves everything in one go, all-or-nothing: if item totals do not add up afterwards, the whole operation is rolled back.
- **Server without TidyUp:** the client falls back to ordinary click packets, a few per tick (`packetsPerTick`). Slower, same result.
- **Client without TidyUp:** `/tidyup sort|fill|restock|transfer` work on the menu you have open (no locks apply). Operators get `/tidyup admin reload|show|enabled|cooldown`.

## Features
- **Sort** with the same orders as ClientSort: creative inventory order, quantity, A-Z, item id, plus **custom rules** (`item:`, `tag:`, `mod:`, first match wins) and "always first / always last" item lists
- **Fill stacks** (top up partial stacks), **Restock** (item types the container already has), **Transfer** (everything)
- **Items inside shulker boxes** (option *Use items inside shulkers*, off by default; works with Easy Shulker Boxes because it reads the vanilla container component; needs TidyUp on the server):
  - **Sort**: before sorting, what a shulker holds comes out when the same item is loose among the slots being sorted. Items that do not fit stay in the shulker.
  - **Fill stacks / Restock / Transfer into a container**: your shulkers empty into the container when it already has that item loose, and your loose items go into a container shulker that already holds them (after topping up the container's own loose stacks). Shulkers already inside the container are not emptied by these moves, only by Sort.
  - *Skip full single-item shulkers* (on by default) leaves shulkers completely filled with one item alone. Stacked shulkers (more than one in a slot) are ignored. The click-packet fallback ignores these options.
  - *Fill/restock empties container shulkers* (off by default, 0.3.4): the one exception to "never emptied". Fill stacks / Restock to inventory also pull from the shulkers of the open container, only what fits.
  - Item totals are checked including the contents of every shulker, so the all-or-nothing rollback also protects what is inside them.
- **Hotbar is skipped by default** (never sorted, filled or used as a destination); the *Include hotbar* option turns it on
- Middle-click on a slot sorts that side; Shift / Ctrl / Alt pick the alternative sort orders
- Buttons next to the window, a key for every operation, per-menu **policies**: which operations show a button, work with keys only, or are off; slots to ignore; sort on open
- **Item locks**: hold `C` and left-click one of your slots to lock it. Locked slots cannot be clicked, shift-clicked, swapped, dropped or gathered by a double-click, even by other mods, unless you hold `B`. An empty locked slot is reserved: sorting never fills it. Locks are saved per world or server and sent with every operation, so the server respects them too
- Hold the lock key and click a container slot to make TidyUp ignore it in that menu
- **Traveler's Backpack**: only storage slots are sorted; slots marked unsortable or reserved (memory) in the backpack settings are left alone; the backpack's own sort buttons are hidden while TidyUp replaces them (option)
- Server master list of menus where TidyUp never acts (Create toolbox, Tom's terminals, backpack settings by default)

## Controls
| Key | Action |
| --- | --- |
| Middle click | Sort the side under the cursor |
| `C` (hold) + click | Lock / unlock a slot |
| `B` (hold) | Use locked slots |
| `N` | Open the options |
| unbound | Sort, Fill stacks, Restock, Transfer (rebindable) |

## Config
- Client: `config/tidyup-client.json` (also the options screen: key `N` or Mod Menu). Shulkers (0.3.0): `useShulkers` (items go into shulkers that already hold them, never out), `sortInsideShulkers`, `shulkerExcludeUniform`. Sort puts shulkers last, grouped by content; the new button/op "inventory to shulkers" fills a container's shulkers (matching ones first, then empty). The request packet changed in 0.3.0, so client and server must both be 0.3.0.
- Button placement (0.3.1): `buttonCorner` `GRID` (default) puts the buttons in a grid at an open container's top-left; any other corner (with `buttonsHorizontal` or vertical) puts them in one strip there instead. The lock mark is a circle: `lockMarkColor` (`#RRGGBB`), `lockMarkOpacity` (0-100) and `lockMarkRadius` (1-8), all in the options screen under Locks. Middle click sorts anywhere inside the window (the container side if there is one). Backpacks get an extra sort button on the window's top edge, and button strips are kept on screen. `backpackButtonOffsetX/Y` shift the buttons only while a backpack is open (e.g. to clear its addon toggles).
- Server: `config/tidyup-server.json` (`enabled`, `cooldownTicks`, `blockedMenus`). A broken file is never overwritten.
- Locks: `config/tidyup-locks.json`

## Building
`./gradlew build`; headless server test: `./gradlew runServerTest` (item conservation, locks, ordering, and a 400-run fuzz with shulkers that checks every total including shulker contents).

Not combined with ItemLocks: both use `C` and `B` by default, so remove ItemLocks.

MIT licensed.
