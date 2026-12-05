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
- Client: `config/tidyup-client.json` (also the options screen: key `N` or Mod Menu)
- Server: `config/tidyup-server.json` (`enabled`, `cooldownTicks`, `blockedMenus`). A broken file is never overwritten.
- Locks: `config/tidyup-locks.json`

## Building
`./gradlew build`; headless server test: `./gradlew runServerTest`.

Not combined with ItemLocks: both use `C` and `B` by default, so remove ItemLocks.

MIT licensed.
