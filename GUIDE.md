# AstraPlay 1.4.9

Minecraft Java **1.21.11** • Fabric • Java 21 • by AnRRgm & Codex

## Start here

1. Quit Minecraft before updating. To keep bots created in 1.4.9 or later, use **Save and Quit** with the groups still present.
2. In Modrinth, open your Fabric 1.21.11 profile and its **mods** folder. Move older AstraPlay JARs out. Keep Fabric API installed. Add **AstraPlay-1.21.11-1.4.9.jar**. Only one copy of AstraPlay should be enabled.
3. Start a fresh survival test world. Press **J** and pick **Separate bot → Helpers → 3 → All Auto → Done → Speedrun**. Stand on clear, solid ground so the team has room to spawn. Use **K → Stop all** to stop all groups.

The bots mine, place blocks, use buckets, eat and fight in your actual world. Stop leaves terrain changes in place. Separate survival bots drop their remaining items where they stop. Practice gear goes away. Use a copy of a world you care about.

## Leave a world and come back

Use **Save and Quit**. Reopen the same world with the same Minecraft account. Active local groups resume after your client loads. If you paused a group, select it in **J → Groups** and press **Resume** when you want it moving again. The bots do no work while the world is closed.

- Bots return to their saved dimensions and positions with their names, skins, armor, offhand, inventory, effects and attributes. **One inventory** keeps a single pack per group and remembers each miner’s pickaxe wear.
- Bots keep their jobs, goals and progress, including furnace batches and partial portals. They check the blocks again and find a fresh path. Breaking a block starts over if you quit mid-swing.
- **Play as me** and **GPT-6.3 Astra** groups return paused. Use **J → Resume** to hand over your controls or allow further planner calls. The call count carries over.
- Manhunt keeps the starting line, chase progress and respawn timers. Only the host returns as a runner. If the host had been eliminated, the hunt returns paused with a fresh start line. Start a new friend hunt to invite guests again. Friend duels and pending invites end on disconnect.
- Choose **K → Stop all** only when you want to remove every group. The next save records that choice. Hosting a world or inviting friends keeps your current teams.

AstraPlay saves during Minecraft saves and when the host leaves. The file is under the world’s `data/astraplay/` folder, named for the host’s UUID. Back up the whole world together. Older versions did not record bots, so groups from a world closed before 1.4.9 cannot be recovered.

## Bot names and skins

Before a game, open **J → Skins → Creator skins**, choose the first name and click **Done**. You can pick a different first bot under **Groups → New group → Skins**. Existing groups keep their selection. Choose **Astra names** to restore the original names. The setting resets when the world closes.

There are 108 profiles, 18 per page. The included links point to 106 distinct skins. Even bots with **Astra names** get varied skins. Page 1 starts with **DrDonutt**, Jettism, 0823k, Dream, Farex, Pastagamer08 and WiZoX. Use **Next**, **Prev** or scroll for 90 more names on pages 2–6, sorted alphabetically. Those names come from the community [DonutSMP Media Players directory](https://donutsmpstats.net/players). The list is a snapshot. Roles and usernames can change.

Pick any first name. The team follows the list from there and wraps to the beginning. Bots skip skins already in use by other bots when possible. If several groups use the whole pool, skin variety within each group takes priority. A hunter keeps its skin when it respawns. Even a leader with 100 helpers gets 101 different names. Bots have their own IDs and a visible `_Bot` suffix, with a number for repeats. Group prefixes and the 16-character limit can shorten long names. Use the exact label in **Edit bots** to target one bot.

Minecraft downloads the skin images from its texture service. The mod includes a snapshot of signed public skin links. For up to 10 creator names at a time, AstraPlay checks for current skins first and uses the snapshot as a fallback. Larger requests and Astra names use the snapshot directly to avoid rate limits. Those skins may differ from what the players wear today. Every link must pass Minecraft’s signature check. **Start now** skips waiting for live profile checks and uses the signed links when available. Missing skins keep their bot names and use the default Minecraft appearance.

## Quick controls

| Goal | In the J panel |
| --- | --- |
| Give Astra your controls | Pick **Play as me** in Survival. Movement keys take control back. Press **K** to open the stop confirmation. |
| Add workers during a run | **Add bot**, or **Team** to choose a count and apply changes. |
| Have them work together | **All Auto** keeps one leader on the run. Helpers split up to gather missing materials, carry supplies, escort workers and guard the portal. |
| Run extra speedrunners | Choose up to **100** helpers, then **All speedrunners**. They keep their own routes, share nearby workbenches and pass spare supplies when close. For exactly 100 bots including a separate leader, choose 99 helpers. |
| Run PvP somewhere else | Move to the second location. Choose **Groups → New group → Bot match**. Use Groups to switch between them. |
| Have bots hunt you | **Manhunt → 1–100 → Start hunt**. Stand in Survival. Move two blocks from the start or hit a hunter. |
| Share everything between bots | **Link packs → One inventory → Apply** or `/astra link full`. |
| Share materials | **Link packs → Bots only → Apply**. Choose **Bots + me** in Survival to include your own backpack. |
| Manage all packs | **Inventory** opens the group directly. Separate inventories have page controls along the bottom. |
| Inspect or trade | **Edit bots → All 3 bots → bot name → Inventory**. The number depends on the group size. Use **Next** or scroll for more pages. Drag, click or shift-click. Armor and offhand are in the top row. Spectator can only look. Practice equipment is locked. |
| Set a helper's job | **Edit bots → the current name → choose a helper → Jobs**. Choose a job or use **All Auto** or **All run**. |
| Set gear | **Edit bots → Gear** for the leader or **Jobs** for a helper. Auto equips upgrades. Full iron is for runners. Manual leaves your selections in place. |
| Change the whole group | **Edit bots** starts with **All bots** selected. Pick **Effects** or **Attributes**. The world must allow the matching vanilla command. Other groups and the host are excluded. |
| Keep editing | Applying or clearing effects, applying or resetting attributes and changing jobs or gear keep the editor open. Your level and time choices stay selected. **Back** returns to the main panel. |
| Replace a leader | **Edit bots → Gear → Remove leader** when a living helper can take over. A helper also takes over if the leader falls. |
| See decisions | **Activity** lists recent actions. Over ten bots, use **Team status** to see individual jobs. **Astra plans** shows strategy summaries. |
| Stop one group | Select it under **Groups**, then choose **Stop session**. |
| Stop every group | Press **K** and choose **Stop all**. **Cancel** or **Esc** leaves the bots running. Pressing **K** again does not confirm. |

The J panel keeps the world running. Editing an inventory holds that group's actions while you move items. Other groups, mobs and world time continue. Only one activity at once can use your own character or target you as its opponent.

## Connected inventories

New groups and Manhunts use **One inventory** automatically. Duels keep separate equipment. To choose a different mode before you start, open **Helpers** or **Manhunt**, choose **Link packs**, pick a mode and press **Done**. During play, use **J → Link packs**, choose a mode and press **Apply**. The setting belongs to the selected group.

| Mode | What happens |
| --- | --- |
| **Separate** | Bots gather and carry their own supplies. Helpers can still deliver materials to a nearby leader. |
| **Bots only** | The bots can use food and ordinary materials from each other’s packs, even at a distance. They can split a recipe across several inventories. |
| **Bots + me** | Your 27 Survival backpack slots also supply the group. Your hotbar, armor and offhand stay private. In Manhunt this lets hunters use your supplies. Other players’ inventories stay private. |
| **One inventory** | The default. All bots in this group share the same 36 storage and hotbar slots, four armor slots and offhand. Human players keep their own inventories. |

### One inventory

- Open any bot’s inventory or **All packs** to edit the shared slots. Each bot can select a different hotbar slot. Everyone sees the same items, including tools, enchantments and custom names. Consumable items are spent once.
- Each miner tracks its own uses of each shared pickaxe. For instance, if 100 bots each mine two stone blocks with one fresh stone pickaxe, each has 129 of 131 uses left. A worn pickaxe starts with its actual remaining uses. Once a bot runs out it can use a spare. Other miners can finish their own uses.
- To check an individual bot, open **J → Edit bots**, click the group count, choose its name, open **Inventory** and hover over the cyan pane beside the armor slots. The normal item bar shows the most wear by any one miner, keeping one use until the last miner is done. Taking the tool out or unlinking gives you one physical pickaxe with that bar.
- When you switch an existing group, the bots combine their items. Extra armor goes into storage. If everything cannot fit, the old mode stays active and nothing moves. Free some slots and try again.
- New helpers and returning hunters join automatically. Armor settings apply to every bot in the group. Losing one bot keeps the items with the survivors. On unlink, the lead bot keeps the single set of items. In **Play as me**, the first bot keeps them. Stopping the group drops only one set.
- Start a run with `/astra run 3 full` or invite runners with `/astra manhunt 6 with Alex,Steve full`. To switch a live group, use `/astra link full` and `/astra link off`.

### Materials only

With **Bots only** or **Bots + me**, each item stays in one real slot. The link shares ordinary food and materials for gathering, crafting, building and smelting. Tools, equipment, named items and enchanted items stay personal unless moved by hand. One group at a time can use your backpack. Automatic access to your supplies pauses while you use another container. Sparring and practice matches keep their own gear. **Play as me** still pilots your character normally.

### Moving items

**All packs** works even with **Separate** selected. Occupied slots appear first. Move items with normal clicks, split a stack with a right click, drag across slots, or shift-click between a bot and your inventory. The navigation row stays out of the storage area.

* The chest shows all items first and refreshes the sort. The head shows one bot per page. Hover over the compass to see the current page.
* Arrows move one page. Paper jumps ten. The outer buttons jump to the first or last pack. You can hold an item on your cursor while switching pages to move it between bots.
* Use the individual bot screen for armor and offhand. Only the selected group pauses while you edit. Spectator is view-only.

### When a bot fills its pack

It combines partial stacks first. With links on, a stack can split across several bots’ spare slots. If it still needs room for a useful item, it can drop ordinary seeds, rotten flesh or surplus common building blocks at its feet. It waits for the new item to be available for pickup before dropping anything. It keeps a building reserve and leaves custom items, equipment and valuables alone. Bots ignore discarded stacks so you can pick them up. This cleanup never drops items from your own character. If nothing can safely move, the new item may stay on the ground.

## Large groups

Choose **100** in Helpers or Manhunt. The **−10**, **−1**, **+1** and **+10** buttons let you set any count. Helpers are extra, so 100 helpers plus AstraBot makes 101 bots. With **Play as me**, you are the leader instead. The Manhunt count already includes the lead hunter.

Above ten, bots appear in batches on clear, loaded ground. Use an open area with room for everyone. If the area is too cramped the game reports how many fit. **K → Stop all** cancels pending spawns too. Wait for the group to finish spawning before using **All bots** so the edit reaches everyone. Click the current name in **Edit bots** to jump to a bot by page, or use **Prev** from the first bot to reach the last one.

Large groups can slow your computer, especially when runners explore in different directions. Start with a few and increase the count gradually. You can reduce it with **J → Team → Apply team**. Removing a bot can drop its items in the world.

## One team, one speedrun

Choose **All Auto** to send everyone after the same goal. Open **J → Activity → Team status** in a large group to check assignments. The team checks its stock about once a second. A few helpers gather timber, food, iron, stone, coal and flint. Others cover workers, recover leftover drops and spread out to guard the camp. You can still assign jobs by hand.

Miners check below the block for lava and fire, including across air gaps. They can still harvest obsidian on a solid shelf over lava. Portal builders wait if a dropped item is in the way of a lava pour. Items can still burn if they bounce off a ledge or get swept into lava.

When gathering flint, bots avoid Silk Touch and prefer the highest available Fortune level. Without a suitable tool they can dig gravel by hand. For iron, coal and diamonds they prioritize Fortune on a pickaxe that can harvest the ore.

Nearby teammates look for a real crafting table before building one. One bot builds while the others wait. A separate group, a distant mine or a blocked path can require another table. Existing tables stay in the world. **Separate** packs still allow handoffs. Choose **Link packs → Bots only** for shared materials without the trip back.

## When a leader falls

In a separate Speedrun, Follow, Guard or Explore group, a living teammate takes over. The other bots keep their names, health and items. A helper who takes a long detour can return to the group. When no one survives, that group ends.

If a nearby leader dies during a portal build, the successor tries to collect the dropped materials, including supplies another helper picked up. It can finish the original frame or continue a bucket pour. Gear that burned in lava or went to another player needs replacing. The builder can mine more supports, and the other helpers stay clear until it crosses.

Use **J → Edit bots → Gear → Remove leader** for a handoff without typing. With commands enabled, use `/kill AstraBot` to kill just that bot. `/kill @e` kills every entity, including players and teammates. Manhunt has its own respawn rules. A two-bot PvP match ends when one opponent loses.

## Set up the optional planner

Anyone can use **Local**. For the model option, the world host installs the [Codex CLI](https://learn.chatgpt.com/docs/codex/cli) for macOS or Windows, runs `codex` in Terminal or PowerShell and signs in with ChatGPT. Use `/model` to check whether GPT-6.3 Astra is available. The JAR includes no shared account or access key.

Restart the launcher. Choose **J → GPT-6.3 Astra** before starting your mode. Each group uses the host’s own account. Guests need no Codex setup. For a custom installation, point `ASTRAPLAY_CODEX` at the absolute executable path. Windows requires the native `codex.exe`. The CLI runs in a temporary directory with a restricted response schema. No model-generated commands are executed.

## How the bots play

* **Local** uses Java behavior rules, pathfinding and Minecraft's server ticks. Start with two or three helpers if you get lag. Try 12 chunks of render distance, 6 simulation distance and a 60 FPS cap. More groups and generated terrain cost more CPU and memory.
* **GPT-6.3 Astra** optionally asks your signed-in Codex CLI for strategy. It sends a short game-state summary such as health, armor, nearby enemy count, resources and progress. It omits chat, player names, world seed and exact coordinates. Minecraft handles movement and actions locally. Each group can use up to 12 Codex requests, or one for a duel. Requests can count toward your usage. An unavailable planner falls back to Local. These are temporary Codex runs, so the sidebar will not show a separate conversation.
* Auto workers hand over supplies, use different targets and guard the portal builder. Once the frame lights and the leader heads in, helpers use the whole doorway together. They walk to it and wait for the normal portal timer. Distance and terrain can stagger arrivals. Runners can split iron across two furnaces and use the wait to craft or mine nearby. A worker that stalls for about five seconds tries a new approach. Longer stalls can change the target. Slow block breaks and active smelting count as progress.
* A runner with water and enough building blocks checks for a sufficiently large exposed lava pool with a dry bank. It can cast ten obsidian with one bucket, recover the water, light the frame and enter. When that route is unsuitable it can mine obsidian with a diamond pickaxe. Speedrun is an experimental modded route with loaded-block searches and stronghold guidance. Terrain, combat and resource shortages can still defeat it.
* In the Nether, teammates back out of crowded corners toward separate patches of safe ground. Runners can walk around fences, clear a short passage inside a fortress or sneak along an edge to place blocks across a gap of up to 12 blocks. Bridging needs an open path, a solid landing and enough spare blocks. A fortress wall built or repaired by a player can look like natural fortress blocks to a bot.
* For short, straight water crossings, bots look for a safe opposite bank and an empty boat. They can also launch a regular boat from their pack. They leave it in the water when they get out. Keep boats you want left alone named or leashed.
* Bots can open wooden doors and fence gates in their path. At iron doors they check for a reachable button or lever attached to the door or a neighbouring block. Complex redstone puzzles can still block a route.
* In Manhunt, the lead hunter can race toward the dragon while the others pursue you. Each fallen hunter returns to its original camp after about five seconds if spawn space is safe. **Knockout** leaves the runner at one heart on a lethal hunter hit. Other damage can still kill you. **Survival death** uses normal death rules.
* Combat uses original rules for reading equipment, spacing, shields and timing, tuned using aggregate fight statistics. It keeps local statistics in `config/astraplay/combat-learning.json`.

## Late game

Runners can pack their own workbench for a long dig and use spare stone picks to conserve iron. On the stronghold route they can craft a bow and arrows from materials they have. In the End they can bridge across gaps, dig through overhangs, dodge dragon breath, aim through gaps in crystal cages and move toward the dragon when it lands. Bring food, armor and arrows to improve their chances. None of this equipment is spawned for a survival run. The End fight has been tested separately with supplies. A win from a fresh world is still experimental.

## Playing with friends

Host your own integrated world with Essential. Current groups keep their bots, inventory and pause state when hosting starts or friends join. Press **J → Enable for this world** to create new groups and invite friends. The host controls the bots. A friend can accept or decline a sparring invitation. Using `/astra share off` explicitly stops all groups and disables hosted play. A remote server you join cannot run these bots through your client.

### Run together in Manhunt

1. Have your friends join your hosted world. Enable AstraPlay for the world. Start together in Survival in the same dimension with PvP enabled.
2. In **J → Manhunt**, pick a hunter count and choose **Knockout** or **Survival death**. Select **Add friends**, click the names you want or **Select all**, then **Done → Invite runners**. You are already a runner. For a solo run, leave the list empty.
3. Each invited player clicks **Accept** in chat or types `/astra accept`. The hunt starts after everyone replies or 30 seconds pass. Only friends who accept join. If nobody accepts, the invite is cancelled.
4. When the hunters are ready, any runner can move two blocks from their own starting point or hit a hunter to release the pack. Bystanders cannot trigger the chase.

Hunters split as evenly as possible. For three runners, choose six hunters to get two per runner. With fewer hunters than runners, the hunters rotate targets every ten seconds. When someone is knocked out or dies, the remaining runners keep playing. All runners must go down for a hunter victory by elimination. A dragon kill by any runner wins for the team. A guest runner can use `/astra stop` to end the hunt.

To invite two friends directly, type `/astra manhunt 6 with Alex,Steve` using their exact usernames, separated by commas without spaces. Add `survival` for normal death rules. The optional `bots`, `all` or `full` pack setting comes last. Friends' backpacks always stay private. Minecraft's chat length limits the number of names in one invite. The selector warns you if you need to pick fewer friends.

## Optional chat shortcuts

`/astra run 3 bots` starts a team with linked bot packs. `/astra link all` includes your backpack in Survival. `/astra link bots` shares between bots. `/astra link off` disconnects packs. `/astra inv all` opens the combined view.

`/astra run 3` starts a team with one inventory. Use `/astra run 3 off` for separate packs. `/astra run 100 speedrunner` starts a leader and 100 extra runners. `/astra team 3 auto` resizes the selected team. `/astra manhunt 100` starts a hunt. `/astra inv 100` opens helper slot 100. `/astra inv Astra_2` opens one inventory. `/astra log` shows activity. `/astra stop` stops the selected group. `/astra stop all` stops everything.

## Vanilla commands

With commands enabled, **`@a` includes you, your guests and bots in every group**. This also applies to commands like `/kill @a`. AstraPlay gives each bot the `astraplay` tag when it spawns.

| Goal | Type in chat |
| --- | --- |
| Bring all bots to you | `/tp @a[tag=astraplay] @s` |
| Give everyone Speed for one minute | `/effect give @a minecraft:speed 60 0` |
| Give Speed only to players without the bot tag | `/effect give @a[tag=!astraplay] minecraft:speed 60 0` |
| Check each bot’s movement speed | `/execute as @a[tag=astraplay] run attribute @s minecraft:movement_speed base get` |
| Highlight the nearest bot | `/effect give @a[tag=astraplay,sort=nearest,limit=1] minecraft:glowing 30 0` |

For a single bot, use its exact name, for example `/effect give Astra_2 minecraft:speed 60 0`. Creator names can look like `Dream_Bot`. Later groups use prefixes like `G2_`. Check **Edit bots** for the current leader’s name after a handoff.

Tested on Fabric Loader 0.20.1, Fabric API 0.141.7, Essential 1.5.3 and Lithium 0.21.4 in an isolated local client. The guest in the host test was simulated. The mod requires Loader 0.18.4 or later and Fabric API for 1.21.11. No Minecraft files, world saves, account credentials or third-party clients are included.
