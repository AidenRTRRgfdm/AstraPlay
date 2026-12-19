# AstraPlay 1.6.4

Minecraft Java **1.21.11** • Fabric • Java 21 • by AnRRgm & Codex

## Start here

1. Quit Minecraft before updating. To keep bots created in 1.4.9 or later, use **Save and Quit** with the groups still present.
2. In Modrinth, open your Fabric 1.21.11 profile and its **mods** folder. Move older AstraPlay JARs out. Keep Fabric API installed. Add **AstraPlay-1.21.11-1.6.4.jar**. Only one copy of AstraPlay should be enabled.
3. Start a fresh survival test world. Press **J** and pick **Separate bot → Helpers → 3 → All Auto → Done → Speedrun**. Stand on clear, solid ground so the team has room to spawn. Use **K → Stop all** to stop all groups.

The bots mine, place blocks, use buckets, eat and fight in your actual world. Stop leaves terrain changes in place. Separate survival bots drop their remaining items where they stop. Practice gear goes away. Use a copy of a world you care about.

## Leave a world and come back

Use **Save and Quit**. Reopen the same world with the same Minecraft account. Active local groups resume after your client loads. If you paused a group, select it in **J → Groups** and press **Resume** when you want it moving again. The bots do no work while the world is closed.

- Bots return to their saved dimensions and positions with their names, skins, armor, offhand, inventory, effects and attributes. **One inventory** keeps a single pack per group and remembers each miner’s pickaxe wear.
- Bots keep their jobs and speedrun progress, including furnace batches and partial portals. They check the blocks again and find a fresh path. Breaking a block starts over if you quit mid-swing.
- **Play as me** and **GPT-6.3 Astra** groups return paused. Use **J → Resume** to hand over your controls or allow further planner calls. The automatic strategy count carries over.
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
| Give Astra your controls | Stand on foot in Survival and choose **J → Play as me → Explore**. Release movement, jump, attack and use while it starts. Press **W** to take control back, or **K** to open the stop confirmation. |
| Explore a treetop | Explore can walk across solid leaves and will try another direction after about a second blocked on foot. If there is no walkable route, take control back and move to a clear spot. |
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

- Open any bot’s inventory or **All packs** to edit the shared slots. Each bot can select a different hotbar slot. When the hotbar is full, a bot bringing up an item tries to leave teammates’ selected tools in place. Everyone sees the same items, including tools, enchantments and custom names. Consumable items are spent once.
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

Runners try to keep two slots free. They combine partial stacks first, then drop clutter such as leaves or seeds and surplus building blocks at their feet. In **One inventory** the whole group shares those two slots. Bots ignore discarded stacks so you can pick them up. Check **J → Activity** to see what they dropped.

Needed obsidian, blaze rods, blaze powder, ender pearls and Eyes of Ender get priority as soon as they’re within pickup range. A full pack can give up duplicate supplies such as extra logs and stacks of Nether bricks. A runner at a drop tries to collect it as soon as the pickup delay ends. It gets a short retry if the shared pack is busy. If a rod disappears from the pack, check for blaze powder or Eyes of Ender. The team crafts both as it goes. As a last resort, a pearl or eye can replace a spare stack of blaze rods or powder if at least 32 of that item remain. Bots keep building supplies in reserve and leave named items, equipment and your own inventory alone. If nothing can safely move, the drop stays on the ground.

## Large groups

Choose **100** in Helpers or Manhunt. The **−10**, **−1**, **+1** and **+10** buttons let you set any count. Helpers are extra, so 100 helpers plus AstraBot makes 101 bots. With **Play as me**, you are the leader instead. The Manhunt count already includes the lead hunter.

Above ten, bots appear in batches on clear, loaded ground. Use an open area with room for everyone. If the area is too cramped the game reports how many fit. **K → Stop all** cancels pending spawns too. Wait for the group to finish spawning before using **All bots** so the edit reaches everyone. Click the current name in **Edit bots** to jump to a bot by page, or use **Prev** from the first bot to reach the last one.

Large groups can slow your computer, especially when runners explore in different directions. Start with a few and increase the count gradually. You can reduce it with **J → Team → Apply team**. Removing a bot can drop its items in the world.

## One team, one speedrun

Choose **All Auto** to send everyone after the same goal. Open **J → Activity → Team status** in a large group to check assignments. The team checks its stock about once a second. A few helpers gather timber, food, iron, stone, coal and flint. Others cover workers, recover leftover drops and spread out to guard the camp. You can still assign jobs by hand.

Miners check below the block for lava and fire, including across air gaps. They can still harvest obsidian on a solid shelf over lava. Portal builders wait if a dropped item is in the way of a lava pour. Items can still burn if they bounce off a ledge or get swept into lava.

Bots prefer an Efficiency V iron pick over a plain diamond pick for ordinary digging, gathering portal supports and mining iron they can smelt, even with Silk Touch. Where Fortune improves drops, a suitable Fortune pick without Silk Touch takes priority. Bots need a diamond or netherite pick for obsidian. For coal, diamonds or cobblestone they look for a suitable pick without Silk Touch. For flint they can dig gravel by hand.

Bots can smelt iron ore blocks collected with Silk Touch, including deepslate iron ore. They can craft a backup pick without Silk Touch for cobblestone. With a suitable pick they can place and mine stored stone, coal ore or diamond ore to get the drops they need.

With **One inventory**, a runner that stops tending the furnace for 45 server ticks can pass the batch to a teammate. The new runner must be in the same dimension and within 18 blocks of every furnace in the batch. All those furnaces must still be loaded. The new runner uses the ore and fuel already inside, and the first runner steps aside.

Nearby teammates look for a real crafting table before building one. One bot builds while the others wait. A separate group, a distant mine or a blocked path can require another table. Existing tables stay in the world. **Separate** packs still allow handoffs. Choose **Link packs → Bots only** for shared materials without the trip back.

## When a leader falls

In a separate Speedrun, Follow, Guard or Explore group, a living teammate takes over. The other bots keep their names, health and items. A helper who takes a long detour can return to the group. When no one survives, that group ends.

If a nearby leader dies during a portal build, the successor tries to collect the dropped materials, including supplies another helper picked up. It can finish the original frame or continue a bucket pour. Gear that burned in lava or went to another player needs replacing. The builder can mine more supports, and the other helpers stay clear until it crosses.

Use **J → Edit bots → Gear → Remove leader** for a handoff without typing. With commands enabled, use `/kill AstraBot` to kill just that bot. `/kill @e` kills every entity, including players and teammates. Manhunt has its own respawn rules. A two-bot PvP match ends when one opponent loses.

## Set up the optional planner

Anyone can use **Local**. For the model option, the world host installs the [Codex CLI](https://learn.chatgpt.com/docs/codex/cli) for macOS or Windows, runs `codex` in Terminal or PowerShell and signs in with ChatGPT. Use `/model` to check whether GPT-6.3 Astra is available. The JAR includes no shared account or access key.

Restart the launcher. For ongoing strategy choose **J → GPT-6.3 Astra** before starting your mode. To send individual prompts, use **Send to Astra** in a Local group. Each group uses the host’s own account. Guests need no Codex setup. For a custom installation, point `ASTRAPLAY_CODEX` at the absolute executable path. Windows requires the native `codex.exe`. The CLI runs in a temporary directory with a restricted response schema. No model-generated commands are executed.

## How the bots play

* **Local** uses Java behavior rules, pathfinding and Minecraft's server ticks. Start with two or three helpers if you get lag. Try 12 chunks of render distance, 6 simulation distance and a 60 FPS cap. More groups and generated terrain cost more CPU and memory.
* **GPT-6.3 Astra** optionally asks your signed-in Codex CLI for strategy. It sends a short game-state summary such as health, armor, nearby enemy count, resources and progress. The automatic summary omits chat, player names, world seed and exact coordinates. **Send to Astra** includes the text you enter, even from a Local group. **Web build** sends only the prompt and enables search for that one request. Minecraft handles movement and actions locally. An unavailable planner falls back to Local. These are temporary Codex runs, so the sidebar will not show a separate conversation.
* AstraPlay sets no request-count cap on manual `/astra goal` prompts, **Send to Astra** or **Web build**. Manual requests leave the automatic strategy budget untouched. Only automatic strategy is capped at 12 requests per team or one per duel. The host’s account usage and provider limits still apply to all Astra calls.
* Auto workers hand over supplies, use different targets and guard the portal builder. Once the frame lights and the leader heads in, helpers use the whole doorway together. They walk to it and wait for the normal portal timer. Distance and terrain can stagger arrivals. Runners can split iron across two furnaces and use the wait to craft or mine nearby. A blocked speedrunner tries a new approach after about 60 ticks of checking for progress. A teammate picking up items in **One inventory** leaves that timer running. Slow block breaks and active smelting still count as progress. Bots steer more smoothly on tight steps.
* With 10 obsidian and flint and steel in **One inventory**, one builder gets priority to build the frame before anyone searches for lava. Otherwise runners can cast a frame at a large lava pool with water, support blocks and a dry bank, or mine obsidian with a diamond pick.
* With structure generation enabled, the host uses Minecraft’s built-in structure search and the world seed to locate a Nether fortress. Nearby runners in the same group share the result. The mod keeps the seed out of the summary. If the search is unavailable or finds nothing, runners explore locally. A location gives them a direction, and terrain can still block the route.
* In the Nether, runners walk, dig and bridge to reach the fortress. They can dig stairs toward a fortress or spawner below them before chasing distant blazes. They can get around fences and bridge gaps of up to 12 blocks with enough supplies and a safe landing. They may mine player-built fortress walls. Once they have 13 Eyes of Ender, they head back to the portal.
* Bots swim up for air, look for a bank they can climb and resume their task on land. For short, straight crossings they can use a nearby empty boat or launch a regular boat from their pack. They leave it in the water when they get out. Keep boats you want left alone named or leashed.
* Bots can open wooden doors and fence gates in their path. At iron doors they check for a reachable button or lever attached to the door or a neighbouring block. Complex redstone puzzles can still block a route.
* In Manhunt, the lead hunter can race toward the dragon while the others pursue you. Each fallen hunter returns to its original camp after about five seconds if spawn space is safe. **Knockout** leaves the runner at one heart on a lethal hunter hit. Other damage can still kill you. **Survival death** uses normal death rules.
* Combat uses original rules for reading equipment, spacing, shields and timing, tuned using aggregate fight statistics. It keeps local statistics in `config/astraplay/combat-learning.json`.

## Late game

On the way to a stronghold, nearby runners share a search and take separate paths. If they get stuck, they can cut stairs through natural blocks or bridge a short gap to a visible, solid landing. Give the group picks and spare building blocks. The route can still fail at deep ravines or lava. The bots remember the destination when you save and quit.

Runners can pack their workbench, use spare stone picks to conserve iron and craft a bow and arrows on the stronghold route. Bring food, armor, arrows and spare building blocks.

At an active End portal, the team fans out across the frame. Bots can take the stairs beside the spawner or build steps from a low side aisle with up to three blocks per lane. Watch **J → Activity** for **Building End portal steps**. The bots need clear space on a solid floor. If they lack supplies, add blocks through **J → Inventory**. Cobblestone, raw deepslate, tuff and ordinary stronghold stone bricks all work.

Bots get temporary protection from shoving during crowded crossings. This applies only to bots. They sneak off the End platform along one shared bridge and use blocks from their packs. If **J → Activity** shows **Need blocks for End bridge**, add cobblestone or Nether bricks through **J → Inventory**.

On the island, bots dodge dragon breath and aim through gaps in crystal cages. They spread out while waiting for the dragon to perch. With no clear shot and safe ground, up to four miners can gather End stone toward a reserve of 24 blocks, with a limit of eight per miner. The End fight has been tested separately with supplies. A win from a fresh world is still experimental.

## Playing with friends

Host your own integrated world with Essential. Current groups keep their bots, inventory and pause state when hosting starts or friends join. Press **J → Enable for this world** to create new groups and invite friends. The host controls the bots. A friend can accept or decline a sparring invitation. Using `/astra share off` explicitly stops all groups and disables hosted play. A remote server you join cannot run these bots through your client.

### Run together in Manhunt

1. Have your friends join your hosted world. Enable AstraPlay for the world. Start together in Survival in the same dimension with PvP enabled.
2. In **J → Manhunt**, pick a hunter count and choose **Knockout** or **Survival death**. Select **Add friends**, click the names you want or **Select all**, then **Done → Invite runners**. You are already a runner. For a solo run, leave the list empty.
3. Each invited player clicks **Accept** in chat or types `/astra accept`. The hunt starts after everyone replies or 30 seconds pass. Only friends who accept join. If nobody accepts, the invite is cancelled.
4. When the hunters are ready, any runner can move two blocks from their own starting point or hit a hunter to release the pack. Bystanders cannot trigger the chase.

Hunters split as evenly as possible. For three runners, choose six hunters to get two per runner. With fewer hunters than runners, the hunters rotate targets every ten seconds. When someone is knocked out or dies, the remaining runners keep playing. All runners must go down for a hunter victory by elimination. A dragon kill by any runner wins for the team. A guest runner can use `/astra stop` to end the hunt.

To invite two friends directly, type `/astra manhunt 6 with Alex,Steve` using their exact usernames, separated by commas without spaces. Add `survival` for normal death rules. The optional `bots`, `all` or `full` pack setting comes last. Friends' backpacks always stay private. Minecraft's chat length limits the number of names in one invite. The selector warns you if you need to pick fewer friends.

## Creative bots

1. Enable commands in a world you host. Start a **Local** co-op group with `/astra follow 3 full`.
2. Use `/astra gamemode creative` or **J → Edit bots → Mode → Creative**. You need permission to use Minecraft’s `/gamemode`. **All bots** changes the selected group and future helpers. Pick a name first to change just one bot.
3. Open **J → Goal** or enter `/astra goal`. The panel starts blank with no autofill. Type `build me a duck` and choose **Run locally**. You can also type `/astra goal build me a duck` directly in chat.

Try these built-in designs without a Codex account. The clear area includes a one-block border on level ground. Leave open sky above it.

| Local goal | Clear area | What the group builds |
| --- | --- | --- |
| `build me a duck` | 13 × 15 | A yellow duck with gold wings, an orange bill and a single pair of eyes on the front |
| `build me a house` | 13 × 13 | A timber cottage with a pitched roof, glass windows, a lit entrance and room to walk inside |
| `build me a castle` | 19 × 19 | Four roofed towers, gold flags, an open gate and a patterned courtyard |

Creative builders fly to their own sections and place blocks without supplies. Spare helpers spread out beyond the plot to keep the next placements clear. A colored build needs at least one Creative bot in the leader’s dimension. Survival teammates stay clear of that project.

**Waiting for Creative?** If you ask a Survival team to `build me a duck`, the group keeps the detailed design until a Creative builder is available. Run `/astra gamemode creative` to start it or `/astra goal clear` to cancel. You don’t need to send the prompt again. A goal never changes a bot’s game mode on its own.

Return the group to Survival with `/astra gamemode survival` or change one bot with `/astra gamemode survival Astra_1`. You, your guests and other groups keep your own modes. New groups start in Survival. **Save and Quit** preserves the group setting and individual modes. Use Survival for gathering and speedruns because Creative mining drops no resources.

### Custom designs with Astra

Try `Build a red and white lighthouse with glass windows, a blue roof and a glowstone beacon` and choose **Send to Astra**. The chat equivalent is `/astra goal ai build a red and white lighthouse with glass windows, a blue roof and a glowstone beacon`. You can send individual requests from a Local group. If Local doesn’t recognize a goal, it offers the text for review before you send it.

The host needs a signed-in Codex CLI with GPT-6.3 Astra access. **Send to Astra** shares your prompt and a gameplay summary, uses the host’s account and leaves a Local group in Local mode. Keep private details out of prompts. Check **J → Activity → Astra plans** for decisions.

Creative designs can leave gaps for rooms, arches and overhangs. The **25-block palette** includes all 16 concrete colors, stone bricks, oak planks, glass, oak logs, spruce planks, bricks, cobblestone, gold blocks and glowstone.

If a Creative wall, platform or custom shape arrives without colors or a fixed material, AstraPlay adds trim and accents without changing its shape. It can use colors named in the prompt. The default palette uses oak, spruce, stone bricks and glowstone. Switching to Creative leaves placed blocks untouched. For a fresh design, clear the old goal and ask again on an empty plot.

**Run locally** stays available for any nonblank goal, even after a failed attempt. It only runs built-in actions and patterns. If a goal is unfamiliar, edit the text in place or deliberately choose an online option. Use `/astra goal local build me a duck` to request the built-in design in an Astra group.

### Web build

For an unfamiliar public subject, try `/astra goal web build a European bee-eater`. Or open **J → Goal**, enter `build a European bee-eater` and choose **Web build**. Use a Follow or Speedrun group you host. If a build request comes back without a design, the panel may reopen with your text and the Web build option. A search starts only when you choose it or use the `web` prefix.

**Use public subjects only.** Each Web build uses one request through the host’s signed-in Codex CLI. AstraPlay sends only your prompt and omits the gameplay summary. Search terms may reach search providers. Leave out private details. All other planner requests keep web search disabled.

Astra looks up the subject’s appearance. The mod accepts a single colored blueprint and rejects gameplay commands or extra steps. Results vary, and a search may return no design. Try a more specific public name or describe the shape and colors with **Send to Astra**.

## Give a goal

Try a castle in a flat area of a private Survival world.

1. Start **Follow** with three helpers and **One inventory**, or enter `/astra follow 3 full`.
2. Open **J → Inventory** and give them 42 ordinary oak logs for a quick start. They can also look for trees.
3. Type **`/astra goal build me a castle`**. Check progress with `/astra goal status`. Use `/astra goal clear` to stop. Blocks already placed stay in the world.

The default Survival castle takes **165 blocks**. It has four towers, steps, a courtyard and an open gate. Leave a flat, empty 13 × 13 area with six blocks of headroom nearby. Survival builders use real items and must reach each placement. Try a smaller project with `/astra goal build a wooden wall`.

Try `/astra goal build me a huge stone castle` for a 41 × 41 castle. Leave 43 × 43 flat blocks clear. It takes 472 blocks, so eight stacks of stone bricks cover the full build. To choose your own width, try `/astra goal build a 25x25 castle`.

In Survival, **Local** understands castles, towers, walls, platforms and simple house shells without an account. Join supported actions with `then`. For example, `/astra goal build a 22x20 stone platform then guard me` uses 440 blocks and puts the leader on guard duty when the team finishes.

Enter a single line of up to 240 characters. Astra can combine supported actions and design builds up to 64 × 64 blocks and 32 layers. Plans can run past six steps and builds can exceed 420 blocks. The game checks the plan before starting. Survival builders need solid support under each column, supplies and access to every row.

### How the team builds

- In Follow, Speedrun, Explore or Guard, the selected group shares one project. Workers in the same dimension reserve different blocks and can finish each other's placements. Spare helpers move away from the plot so they don’t block the final placements. Helpers resume their jobs when the build ends. Manhunt and duels keep their game rules.
- A plot needs level solid ground and a one-block border. The team checks nearby loaded areas and skips obstructed plots. It will not flatten a hill or clear a building for you. Give the workers space and stay nearby.
- For Survival builders, supply ordinary planks or stone blocks in a shared pack, or give each builder supplies in separate mode. Without a material preference they use available planks or stone, then try to gather logs and craft planks. Say `build a stone tower` to limit them to stone materials. They need exposed rock or a supply of blocks, and wood for tools if they have no pick. Distant resources, obstructed routes and inaccessible high blocks can stop work.
- Use **J → Pause** to hold work in place. Save and Quit preserves the current blueprint or the design waiting for Creative. The team checks placed blocks when it resumes. Later steps in an AI plan and pending prompts end on reload. The project stops after two minutes of play without a placement.
- In a group started with **GPT-6.3 Astra**, pressing Enter in a new goal panel handles familiar movement, gathering and combat shortcuts locally. Free-form requests and building goals go to the planner. Choose **Run locally** to use only built-in patterns. **Send to Astra** explicitly asks the planner for help.
- Each Astra plan uses one request. Enter up to 240 characters. With **Send to Astra**, the planner can combine supported actions and use filled boxes for custom designs. There is no separate cap on action count, box count or block count. The mod validates the entire reply before starting and accepts up to 128 KiB of plan data. Use `/astra goal status` to see how many actions remain.
- Give tall Survival builds stairs and support every Survival column from the ground up. Leave at least six clear blocks overhead. For taller builds, allow the full building height plus two blocks for colored designs or one for plain designs. Preset widths run from 5 through 64. Platforms can be rectangular, with either side from 1 through 64. Separate build actions use separate plots.
- The team checks large plots over multiple game ticks and preserves the colors and gaps of active Creative builds when you save. Keep the site loaded. A blocked path or missing material can still interrupt a plan. See **J → Activity → Astra plans** for decisions. Minecraft may keep commands in its history.

### Team formations with Astra

With an active **GPT-6.3 Astra** group, try `/astra goal follow me in a straight line`. In a **Local** group, open **J → Goal**, type `follow me in a straight line` and choose **Send to Astra**. Formations use the host’s signed-in Codex CLI. **Run locally** handles built-in goals only.

Start **Follow** with a few helpers on open ground. Formations also work with separate bots in Speedrun, Explore and Guard. The host can type a request in their own words. Try any of these goals.

| Goal | What to look for |
| --- | --- |
| `Walk behind me in single file, three blocks apart` | A line that turns with you |
| `Form a circle around me for 45 seconds` | A moving ring centered on you |
| `Follow me in a V for 30 seconds, then form a grid` | A timed change of shape |
| `Walk in two staggered lines behind me` | A custom layout that Astra designs for the team |

You can also ask for a side-by-side row or a diagonal trailing left or right. Request 1–8 blocks of spacing. The usual spacing is two blocks. A final formation normally lasts until canceled. For a timed formation, specify 1–3,600 seconds. Include a duration if another action follows.

Astra interprets the request once. Minecraft updates the bots’ positions as you move and turn. Bots look for safe footing and can wait or step aside. Large teams may split into parallel rows near the edge of loaded terrain. Custom patterns can repeat behind the first row. For the closest match, start with a small group on flat ground.

Check `/astra goal status` or use `/astra goal clear` to cancel the formation and any remaining steps. Changing dimensions ends the formation. **Save and Quit** preserves an active formation and its remaining time. Later steps in the plan end on reload.

### What you can ask for

Only the host can give orders. Select a group with **J → Groups**. In Speedrun, Follow, Explore and Guard, the leader handles individual goals and the team handles construction and formations. In **Play as me**, the order controls your character. Press a movement key to take over. Paused groups wait for **Resume**.

| Try this after `/astra goal` | What happens |
| --- | --- |
| `get 8 logs`, `find food`, `mine 3 iron`, `mine 16 stone`, `mine 2 diamonds` | Gather 1–64 more items. The count tracks the increase in available supplies, so shared packs count and spending items can slow progress. Mining requires an appropriate pickaxe. Stone and diamonds need one without Silk Touch. |
| `go to 100 64 -30` | Walk toward absolute X Y Z coordinates in this dimension. Replace the example with a reachable spot. In Follow, stay within 125 blocks of the host. |
| `explore northwest`, `protect me`, `follow me` | Explore in a compass direction, guard against nearby threats or follow the host. Following requires a separate bot. |
| `beat the game`, `progress`, `scout`, `stock_wood`, `forage`, `defend` | Use a speedrun priority in Speedrun or Manhunt. Hunters still chase nearby runners. |
| `balanced`, `rush`, `counter`, `flank`, `retreat` | Choose a combat stance. Duels accept stances, status and clear. |

Orders for gathering and coordinates run for up to two minutes of play. The individual Explore, Guard and Follow shortcuts run for 30 seconds. The leader then returns to the usual mode. These temporary tasks end on world reload or a change of leader. A valid new order replaces the previous one. An unrecognized request leaves it in place.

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
