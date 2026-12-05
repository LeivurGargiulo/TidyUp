# Changelog

## 0.3.5
- Network channel ids now end in `_v2`. Clients on an older jar no longer share a channel with the server, so the mod stays inactive for them instead of causing a decode error. Client and server must both be 0.3.5.

## 0.3.4
- New opt-in option "Fill/restock empties container shulkers" (off by default): Fill stacks and Restock to inventory also take items out of the shulkers in the open container, only what fits and with the same rules as loose stacks (fill = top up partial stacks, restock = types you already carry). Boxes never move; "skip full single-item shulkers" applies. The request packet gained a flag, so client and server must both be 0.3.4. Everything else still never empties a shulker

## 0.1.6
- Fix: hold C + left-click did not lock slots (it checked the left-arrow key instead of the left mouse button, so the click just picked up the item). Client-only

## 0.1.5
- Fix: the keybinding category showed the raw key `key.category.tidyup.main` in Controls; the lang key was misnamed (`key.categories...`). Client-only, compatible with 0.1.4 servers

## 0.1.4
- New option "Use items inside shulkers": stack fill, restock and transfer into a container also empty your shulkers (and the container's) into it when it already holds that item loose, and put your loose items into a container shulker that already holds them. Works with EasyShulkerBoxes (vanilla container component)
- New option to leave shulkers completely filled with one item alone
- Needs TidyUp 0.1.4 on both client and server (the request packet gained two flags); the client click fallback ignores these options

## 0.1.3
- Buttons now sit at the bottom-right of the window by default (inventory, chests, backpack)
- New options: button corner (4 choices) and X/Y offset, next to the existing horizontal toggle

## 0.1.1
- Sort buttons can be moved, hidden or reset with LeivurUI 0.2.0 (needs LeivurUI >= 0.2.0 on the client)
- Hotbar is skipped by default; "Include hotbar" turns it on
- Mod icon and contact data in fabric.mod.json

## 0.1.0
- First version: server-side sort, fill stacks, restock and transfer with rollback, client click fallback
- Item locks (per world/server) with bypass key, enforced at the lowest click level
- Custom sort rules, per-menu policies, ignored slots, sort on open
- LeivurUI options, policy and rule screens (optional)
- Traveler's Backpack support: unsortable and reserved slots respected, own sort buttons hidden
