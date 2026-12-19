# AstraPlay releases

## 1.6.4 · Minecraft Java 1.21.11

- Try `/astra goal follow me in a straight line` in an active Astra group or use **J → Goal → Send to Astra** from a Local group. Describe a shape, spacing and optional duration. Bots can follow in single file, rows, a circle, a V, a grid, diagonals or a custom arrangement. Use `/astra goal clear` to cancel.
- **Run locally** works after an unknown prompt. Edit and retry without closing the panel or sending the prompt to a planner.
- Use **J → Goal → Web build** or `/astra goal web build a European bee-eater` to look up a public subject. Each opt-in request sends only your prompt through the host’s signed-in Codex CLI. Search terms may reach search providers. Only one colored blueprint is accepted. Search stays off for other plans.
- AstraPlay sets no request-count cap on manual `/astra goal` prompts, **Send to Astra** or **Web build**. Manual requests leave the automatic strategy budget untouched. Only automatic strategy is capped at 12 requests per team or one per duel. The host’s account usage and provider limits still apply to all Astra calls.
- Detailed designs such as `build me a duck` wait for a Creative builder. Use `/astra gamemode creative` to start or `/astra goal clear` to cancel. Bots keep their game modes until you change them.
- Creative builders can add trim and accents to plain walls, platforms and custom shapes with no fixed material. Blocks already placed stay as they are.

## 1.6.3 · Minecraft Java 1.21.11

- **J → Goal** and `/astra goal` open a blank prompt without autofill. Choose **Run locally** for built-in actions or **Send to Astra** for a custom request from a Local group. Chat also accepts `/astra goal ai` followed by your prompt.
- Creative teams can build a duck with one front-facing pair of eyes, a lit cottage, a castle with roofed turrets or a watchtower locally. Custom Creative designs support 25 block choices, interiors and overhangs. Save and Quit preserves colors and gaps.
- Builders divide the work and spare helpers move outside the plot to avoid blocking the last few blocks. Survival builds still use real supplies and require support.

## 1.6.2 · Minecraft Java 1.21.11

- Switch a co-op group or a single bot between Creative and Survival from **J → Edit bots → Mode**. The host needs permission to use `/gamemode`. Human players keep their game modes.
- Creative builders can fly and build from an empty pack. They place stone bricks or oak planks without spending shared supplies. Survival builders still gather and use real items.
- Helpers inherit the last group choice. Save and Quit preserves that choice and each bot’s current game mode.

## 1.6.1 · Minecraft Java 1.21.11

- Run plans longer than six actions and build past 420 blocks. Try `/astra goal build me a huge stone castle` or `/astra goal build a 22x20 stone platform then guard me`.
- Chain familiar goals with `then` in Local. Check the current goal and remaining steps with `/astra goal status`. Clear the whole order with `/astra goal clear`.
- A team can use one site up to 64 × 64 blocks and 32 layers. Builders survey large plots over multiple ticks and divide each layer into sections. They still need reachable steps, supplies and a clear plot.
- Active builds use compact column saves. Worlds with existing 1.6.0 builds can resume them.

## 1.6.0 · Minecraft Java 1.21.11

- Type `/astra goal build me a castle` to start a shared build. The team finds a clear site, gathers supplies and reserves individual placements. The current build survives Save and Quit.
- Local patterns include castles, walls, towers and house shells. Try `build a small wooden castle`. An ordinary castle uses 165 blocks.
- In **GPT-6.3 Astra** groups, free-form goals now go to the host’s planner without needing an extra prefix. Astra can sequence up to six actions and design custom layouts. Familiar movement and resource shortcuts still work locally.
- Use `/astra goal status` to check progress and `/astra goal clear` to cancel. Existing blocks remain in place.

## 1.5.5 · Minecraft Java 1.21.11

- Press **J → Goal** or enter `/astra goal` to open a prompt with Tab suggestions. Try `get 8 logs`, `explore north` or `protect me`.
- Check a temporary goal with `/astra goal status`. Cancel it with `/astra goal clear`. Invalid instructions leave the previous goal in place.
- In a GPT-6.3 Astra group, `/astra goal ai` followed by text sends a one-time strategy preference with the next game summary. At the time, these prompts counted toward the session limit. Version 1.6.4 removes that cap for manual prompts.

## 1.5.4 · Minecraft Java 1.21.11

- **Play as me → Explore** can walk on solid leaves. When your feet straddle a gap in the canopy, it crouches onto a supporting leaf before turning. If you stay blocked on foot for about a second, Explore tries another direction.
- Bots approach a live End portal in separate lanes and stop pushing each other near the frame. Helpers look for the active portal even if the leader entered from a corner.
- Runners can take the stairs beside the spawner or spend up to three blocks to build steps from a low side aisle. They need solid ground, headroom and a clear place to put each block.
- Bots can build with more materials, including raw deepslate from Silk Touch, tuff and stronghold stone bricks. They use blocks they already carry before requesting team supplies.

## 1.5.3 · Minecraft Java 1.21.11

- Runners heading to a distant stronghold now aim for nearby steps in separate lanes. At a tight crossing, teammates briefly stop pushing each other.
- If a wall blocks the way, runners can dig through natural terrain. At a short gap, one runner can build a bridge when the far landing is safe and the team has enough blocks.
- Nearby runners can share a stronghold search. They save the destination and check the terrain again when you reload the world.

## 1.5.2 · Minecraft Java 1.21.11

- When a large group runs out of time in a tick, the first helper kept waiting gets the next turn.
- Runners can drop surplus Nether bricks to collect blaze rods. They try the pickup as soon as the rod is in reach, before another miner can fill the slot. The team turns rods into blaze powder as it goes.
- With structures enabled, the host uses Minecraft’s built-in fortress search. Nearby runners in the same group share the result or explore locally if the search fails. The world seed stays on the host and never goes to Astra. Runners still have to walk, dig and bridge, so terrain can block the route.
- Blocked speedrunners try a new approach after about 60 ticks without progress. Teammates’ pickups in **One inventory** no longer reset the timer. Slow block breaks still count as progress. Bots steer more smoothly on tight steps.
- When the shared hotbar is full, bots try to leave other miners’ picks in place.
- Miners prefer Efficiency V iron over plain diamond for ordinary digging, portal supports and smeltable iron, even with Silk Touch. They favor Fortune without Silk Touch for better drops and choose suitable picks for obsidian, coal, diamonds and cobblestone.

## 1.5.1 · Minecraft Java 1.21.11

- Fixed a furnace handoff in **One inventory** that could spend extra iron and fuel. If a runner gets interrupted, a teammate can finish the same batch when all its furnaces are loaded and within 18 blocks in the same dimension.
- Added a test that interrupts the first runner for 50 ticks and checks that the team smelts exactly one ingot for a one-ingot goal.

## 1.5.0 · Minecraft Java 1.21.11

- Bots surface for air, swim toward a bank they can climb and resume work on land.
- Miners can choose an Efficiency V iron pick over plain diamond for speed. They still use a suitable pick for obsidian and ore drops. They smelt Silk Touch iron ore and can craft a backup pick for cobblestone.
- Runners try to keep two inventory slots free. Needed obsidian, rods, powder, pearls and eyes get priority. Bots can drop clutter and extra logs. As a last resort, they can drop a surplus stack of blaze rods or powder for a pearl or eye, keeping at least 32 of that item.
- With 10 obsidian and flint and steel in the shared pack, one builder starts the portal before the team searches for lava.
- Runners can dig stairs into a fortress below them before chasing distant blazes. At 13 Eyes of Ender they head back to the portal.
- Only bots get temporary protection from shoving during crossings. They share a bridge off the End platform using their own blocks, including Nether bricks.
- Bots spread out while waiting for the dragon to perch. When they have no shot, up to four miners can gather a reserve of 24 End stone, with a limit of eight each.

## 1.4.9 · Minecraft Java 1.21.11

- Choose **Save and Quit** to keep your bots. Reopen the same world with the same account to resume active local groups. Paused groups stay paused.
- Bots keep their identities, positions, jobs, speedrun progress, effects and gear. Shared packs keep each miner’s pickaxe wear. Furnace batches and portal builds can continue after loading.
- **K → Stop all** still dismisses the bots. They stay gone on the next visit.
- **Play as me** and **GPT-6.3 Astra** require **J → Resume** after loading. Manhunt returns with the host alone. Start a new friend hunt to invite guests again.
- Saving begins with 1.4.9. Bots do no work while the world is closed.

## 1.4.8 · Minecraft Java 1.21.11

- Opening your world to friends and guests joining no longer stop existing groups or empty their inventories. Press **J → Enable for this world** before starting new groups while hosting.
- New teams and Manhunts use **One inventory** automatically. **Edit bots** opens with **All bots** selected. **Inventory** opens the current group’s pack. Pick **Separate** in **Link packs** or use `/astra run 3 off` for individual packs.
- **One inventory** tracks pickaxe wear separately for each bot. Hover over the cyan pane in a bot’s inventory to check its uses.
- **Edit bots** stays open for effects, attributes, jobs and gear. You can apply several changes to one target or a whole group.
- Teammates head for a lit Nether portal together, use its width and spread out at the exit. They look for safe positions around fortress walls and can bridge short gaps with blocks from their packs.
- Bots can row a nearby empty boat or launch a boat from their inventory for a short water crossing. They can open doors and gates and use a reachable button or lever beside an iron door.
- Miners skip blocks whose drops would fall into lava or fire. Portal builders check for loose items before pouring lava.
- Bots avoid Silk Touch when digging for flint. They prefer Fortune for gravel and for mining diamonds, iron and coal with a suitable pickaxe.
- **K** asks before stopping every group. Choose **Cancel** or press **Esc** to keep playing.

## 1.4.7 · Minecraft Java 1.21.11

- **Link packs → One inventory** gives a group of bots a single shared inventory, including armor, offhand, tools and the hotbar.
- Open any bot or **All packs** to edit it. The group keeps its items after a leader change. Unlinking leaves the items with the lead bot.
- Existing separate and material-sharing modes remain available. Human players keep their own items in One inventory mode.

## 1.4.6 · Minecraft Java 1.21.11

- Invite one or more friends to be runners in the same Manhunt. Any runner can start the chase. Hunters divide their targets and keep chasing after a knockout.
- Bots use different signed skin textures with Astra names and creator names. The picker shows the full count of 108 profiles across six pages.
- The GitHub release workflow checks builds on macOS and Windows and compares the rebuilt JAR with the local checksum before publishing.

## 1.4.5 · Minecraft Java 1.21.11

- Vanilla `@a` commands now include active AstraPlay bots across groups alongside human players.
- Use `/tp @a[tag=astraplay] @s` to bring all bots to you. Use `@a[tag=!astraplay]` to exclude them.

## 1.4.4 · Minecraft Java 1.21.11

- Corrected the third creator to **0823k** and updated the signed skin link for large teams.

## 1.4.3 · Minecraft Java 1.21.11

- Corrected **DrDonutt** and added 90 profiles from the [DonutSMP Media Players directory](https://donutsmpstats.net/players). Choose among 108 names over six pages.
- Large groups use signed public skin links so they can start without a profile lookup for every bot. Small groups check for current skins first.
- **All Auto** supports one expedition at every team size. Helpers check the leader's supplies and divide mining, food, wood, delivery, escort and guard work.
- Nearby teammates reuse crafting tables and reserve a single builder. Helpers avoid competing for the same trees, dropped supplies and food animals.
- **All speedrunners** remains available. Nearby runners can pass spare materials and use the leader's portal.

## 1.4.2 · Minecraft Java 1.21.11

- Added **J → Skins** with Astra names and an optional roster of 18 public Minecraft profiles. Pick the first bot and let the rest cycle through the roster.
- Kept bot identities separate from player accounts. Each new group remembers its own look. Manhunt respawns keep their appearance and original bot names still work in commands.
- Added non-blocking skin loading, a start-now option and default appearances when offline.
- Expanded Codex CLI discovery on Windows and macOS, including native Windows installations and a redirected Modrinth home directory.
- Updated the name to **AstraPlay** and added a simple green AP icon.
- Included platform checks and four Minecraft GameTests in the source tree.

## 1.4.1

- Added a combined inventory view, shared resources for bots or the host backpack, and safer handling of full packs.
- Improved recovery after losing a leader, including handoffs during portal construction.

## Earlier releases

- Added independent groups, up to 100 helpers or hunters, Manhunt, individual inventory editing, group effects and attributes, automatic armor, and a live J panel.
- Added coordinated survival jobs, parallel furnaces, stall recovery, portal casting, PvP practice and optional Codex strategy.
