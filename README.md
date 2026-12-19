# <img src="src/main/resources/assets/astraplay/icon.png" width="40" height="40" alt="AP"> AstraPlay

Build with Creative bots, run a Survival team, practice PvP or start a Manhunt in a Minecraft world you host. Press **J** to manage your bots while the game keeps running. Press **K → Stop all** to end every group. Choose **Cancel** or press **Esc** to keep playing.

**Minecraft Java 1.21.11** · **Fabric** · **macOS and Windows** · **Java 21**

[Published releases](https://github.com/AidenRTRRgfdm/AstraPlay/releases/latest) · [Full controls and commands](GUIDE.md) · [Release notes](CHANGELOG.md)

## Install and play

1. In Modrinth, open a **Fabric 1.21.11** instance. Use Fabric Loader **0.18.4 or later** and [Fabric API for 1.21.11](https://modrinth.com/mod/fabric-api/versions?g=1.21.11).
2. With Minecraft closed, put **AstraPlay-1.21.11-1.6.4.jar** in that instance’s `mods` folder. Keep just one version of AstraPlay installed. The same JAR works on Mac and Windows.
3. Open a new Survival world, stand on clear ground and press **J → Follow me**. One bot will join you. Pick **J → Add bot** to invite another.

Start with a copy of a world you care about. Survival bots mine blocks, use real items, pour buckets and fight. Stopping them leaves those changes in the world.

**Keep your bots between sessions.** Use Minecraft’s **Save and Quit** while the bots are still running. Open the same world with the same account to pick up where you left off. Paused groups stay paused. Use **J → Resume** for Play as me or GPT-6.3 Astra. **K → Stop all** dismisses the bots permanently.

<p align="center">
  <img src="art/controls.png" width="48%" alt="J panel with Local, GPT-6.3 Astra, Speedrun, Duel me, Bot match, Follow me and Manhunt">
  <img src="art/skins.png" width="48%" alt="DonutSMP media page in the creator picker">
</p>

## Choose a challenge

| Goal | In the J menu |
| --- | --- |
| Start a team | **Helpers → 3 → All Auto → Done → Speedrun**. One leader runs. Helpers share workbenches, gather missing supplies, deliver them and guard the team. |
| Race the hunters | **Manhunt → choose a count → Start hunt**. Move two blocks or hit a hunter to start the chase. |
| Run with friends | **Manhunt → Add friends → select names → Done → Invite runners**. Each friend clicks **Accept** in chat. Six hunters can chase three runners in pairs. |
| Start a second group | Move to another location. Choose **Groups → New group → Bot match** to run a duel while the first team keeps working. |
| Share one entire inventory | New teams and Manhunts start with **One inventory**. The bots in each group use the same hotbar, backpack, armor and offhand. Each bot tracks its own pickaxe durability. Unlinking leaves one set of items with the lead bot. |
| Make several edits | **Edit bots** stays open for effects, attributes, jobs and gear. **All bots** is selected by default. |
| Move items | **Inventory** opens the group pack. To pick one bot, choose **Edit bots**, click the group count, select its name, then choose **Inventory**. |
| Customize the roster | Before starting, choose **Skins → Creator skins → first name → Done**. Return to **Astra names** to switch back. |
| Let a bot play your character | Choose **Play as me** in Survival. Movement keys return control to you. **K** asks before stopping all teams. |

You can choose up to 100 helpers in addition to the leader, or up to 100 hunters including the leader. Start with a few. Large teams can slow down the host. A speedrun is an attempt, and terrain or combat can end it early.

## Team formations with Astra

With an active **GPT-6.3 Astra** group, try `/astra goal follow me in a straight line`. In a **Local** group, open **J → Goal**, type `follow me in a straight line` and choose **Send to Astra**. Formations use the host’s signed-in Codex CLI. **Run locally** handles built-in goals only.

Describe the shape in your own words. Try `Walk behind me in a V, three blocks apart, for 45 seconds`. Astra can arrange separate bots in single file, side by side, in a circle, V or grid, along a left or right diagonal, or in a custom pattern. Ask for 1–8 blocks of spacing. The team turns with you. Obstacles and unloaded terrain can split a long line into rows. Use `/astra goal clear` to cancel.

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

<p align="center">
  <img src="art/duck.png" width="48%" alt="Yellow duck built with an orange bill, webbed feet and gold wings">
  <img src="art/cottage.png" width="48%" alt="Timber cottage with a brick roof, chimney and covered porch">
</p>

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

## Survival builds and longer plans

Try a castle in a flat area of a private Survival world.

1. Start **Follow** with three helpers and **One inventory**, or enter `/astra follow 3 full`.
2. Open **J → Inventory** and give them 42 ordinary oak logs for a quick start. They can also look for trees.
3. Type **`/astra goal build me a castle`**. Check progress with `/astra goal status`. Use `/astra goal clear` to stop. Blocks already placed stay in the world.

The default Survival castle takes **165 blocks**. It has four towers, steps, a courtyard and an open gate. Leave a flat, empty 13 × 13 area with six blocks of headroom nearby. Survival builders use real items and must reach each placement. Try a smaller project with `/astra goal build a wooden wall`.

Try `/astra goal build me a huge stone castle` for a 41 × 41 castle. Leave 43 × 43 flat blocks clear. It takes 472 blocks, so eight stacks of stone bricks cover the full build. To choose your own width, try `/astra goal build a 25x25 castle`.

In Survival, **Local** understands castles, towers, walls, platforms and simple house shells without an account. Join supported actions with `then`. For example, `/astra goal build a 22x20 stone platform then guard me` uses 440 blocks and puts the leader on guard duty when the team finishes.

Enter a single line of up to 240 characters. Astra can combine supported actions and design builds up to 64 × 64 blocks and 32 layers. Plans can run past six steps and builds can exceed 420 blocks. The game checks the plan before starting. Survival builders need solid support under each column, supplies and access to every row.

## Explore and speedruns

- **Play as me → Explore** can walk on solid leaves. When your feet straddle a gap in the canopy, it crouches onto a supporting leaf before turning. If you stay blocked on foot for about a second, Explore tries another direction.
- Bots approach a live End portal in separate lanes and stop pushing each other near the frame. Helpers look for the active portal even if the leader entered from a corner.
- Runners can take the stairs beside the spawner or spend up to three blocks to build steps from a low side aisle. They need solid ground, headroom and a clear place to put each block.
- Bots can build with more materials, including raw deepslate from Silk Touch, tuff and stronghold stone bricks. They use blocks they already carry before requesting team supplies.
- Runners heading to a distant stronghold now aim for nearby steps in separate lanes. At a tight crossing, teammates briefly stop pushing each other.
- If a wall blocks the way, runners can dig through natural terrain. At a short gap, one runner can build a bridge when the far landing is safe and the team has enough blocks.
- Nearby runners can share a stronghold search. They save the destination and check the terrain again when you reload the world.
- Runners can drop surplus Nether bricks to collect blaze rods. They try the pickup as soon as the rod is in reach, before another miner can fill the slot. The team turns rods into blaze powder as it goes.
- With structures enabled, nearby runners in a group share a Nether fortress location from Minecraft’s own search on the host. The world seed stays on the host. If the search fails, bots explore locally. They still have to walk, dig and bridge to reach the fortress.
- A blocked runner tries a new approach after about 60 ticks without progress, even if teammates are picking up items. Bots steer more smoothly on tight steps and keep working on slow block breaks.
- With **One inventory**, bots try to keep other miners’ picks in place when the hotbar fills up. They can use an Efficiency V iron pick with Silk Touch for fast digging and smelt the iron ore it collects. See the [speedrun guide](GUIDE.md#one-team-one-speedrun) for tool choices and teamwork.

## Call your bots over

With commands enabled, type `/tp @a[tag=astraplay] @s` in chat to bring bots from every group to you. Plain `@a` now includes you, your guests and your bots. Use `@a[tag=!astraplay]` to leave bots out.

## Local or GPT-6.3 Astra

**Local** is the default. Java code makes decisions and handles movement, crafting and combat. It works without Codex or an OpenAI account.

**GPT-6.3 Astra** is optional and only the host sets it up.

1. Install the [Codex CLI](https://learn.chatgpt.com/docs/codex/cli) for macOS or Windows. Open Terminal or PowerShell, run `codex` and sign in with ChatGPT.
2. Enter `/model` in Codex to check whether [GPT-6.3 Astra is available on your account](https://learn.chatgpt.com/docs/models). Restart your launcher after installing the CLI.
3. For ongoing strategy, select **J → GPT-6.3 Astra** before starting a group. To send individual prompts, use **Send to Astra** in a Local group. Open **J → Activity → Astra plans** to see the decisions. The calls use temporary CLI sessions and do not create a sidebar chat.

For ordinary planning, the host’s CLI receives a short snapshot of gameplay, including health, resource counts and nearby threats. The automatic summary omits chat, player names, seed and exact coordinates. **Send to Astra** includes the text you enter, even from a Local group. **Web build** sends only the prompt and enables search for that one request. Astra can combine supported actions and design bounded layouts. The game continues locally if the CLI or model is unavailable. The download includes no account, key or model access.

AstraPlay sets no request-count cap on manual `/astra goal` prompts, **Send to Astra** or **Web build**. Manual requests leave the automatic strategy budget untouched. Only automatic strategy is capped at 12 requests per team or one per duel. The host’s account usage and provider limits still apply to all Astra calls.

## Multiplayer and skins

Use your own single-player world or host it with Essential. Existing groups stay in the world when you start hosting or a guest joins. Press **J → Enable for this world** to start new groups while hosting. Guests can see the bots and accept or decline Manhunt and sparring invitations. Only the host can start groups or turn on their own autopilot. A client joining someone else’s server cannot spawn these bots there.

Bots get different skins even with Astra names. The roster has 108 profiles with 106 distinct skin textures, including 90 additional usernames from the [DonutSMP Media Players directory](https://donutsmpstats.net/players). Browse with **Next**, **Prev** or the scroll wheel. Small groups with creator names check for current skins. Large groups and Astra names use a snapshot of signed skin links. The game skips duplicate textures where possible, including across simultaneous groups. Minecraft verifies the signatures and downloads the images from its texture service. Creator bot names end in `_Bot` or a numbered variant, and each has a separate local ID. A missing skin falls back to Minecraft’s default. No skin images ship in the mod. The usernames identify public profiles and imply no endorsement.

## Troubleshooting and removal

- **J does nothing** — Check the game version, Fabric API and the AstraPlay key binding in Minecraft’s controls. Use a world you host. Look in your instance’s `logs/latest.log` for startup errors.
- **The planner stays local** — Run `codex --version`, then `codex` and `/model`. For a custom installation, set `ASTRAPLAY_CODEX` to the absolute path of the CLI executable before starting the launcher. On Windows use the native `codex.exe`.
- **The host starts lagging** — Use **J → Team** to reduce the count. Try two helpers, six simulation chunks and a frame cap before scaling up.
- **To uninstall** — Choose **K → Stop all**, save and quit, then remove AstraPlay from the profile’s `mods` folder. Local combat statistics live in `config/astraplay/combat-learning.json`.

## Build and test

Use JDK 21 and Gradle 9.3.0 at the project root. The first build downloads the required development dependencies.

```sh
gradle --no-daemon remapJar platformCheck gameCheck
```

The mod is in `build/libs/`. Platform checks cover executable discovery, bot identities, offline fallback and planner response validation. Fabric GameTest checks crowd movement on building sites, Creative flight, material-free building, saved game modes, movement, fences, doors, mining above lava, tool selection, armor, full shared inventories, independent pickaxe wear, multi-runner Manhunt, command selectors and shared crafting in an isolated world. Furnace tests cover split batches, handoffs between runners and resuming a saved job. Set `ASTRAPLAY_TEST_CLI=true` to also check a local Codex CLI with `exec --help`. The checks make no model requests.

## Credits

AstraPlay by AnRRgm. The AP logo uses two vector paths and a border. No image generator was used. Built with Fabric Loader, Fabric API, Fabric Loom and Mojang mappings. Minecraft and associated assets belong to their respective owners. This independent mod has no affiliation with Mojang, Microsoft, OpenAI or the listed creators.

The JAR is available for play. No separate open-source license has been granted for the code or artwork.
