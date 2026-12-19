**Minecraft Java 1.21.11 · Fabric Loader 0.18.4+ · Fabric API · Java 21**

Use **Save and Quit** before updating. Close Minecraft and replace the old AstraPlay JAR in your profile’s mods folder with **AstraPlay-1.21.11-1.6.4.jar** on macOS or Windows.

**Run locally** stays available for any nonblank goal, even after a failed attempt. It only runs built-in actions and patterns. If a goal is unfamiliar, edit the text in place or deliberately choose an online option. Use `/astra goal local build me a duck` to request the built-in design in an Astra group.

### Team formations with Astra

With an active **GPT-6.3 Astra** group, try `/astra goal follow me in a straight line`. In a **Local** group, open **J → Goal**, type `follow me in a straight line` and choose **Send to Astra**. Formations use the host’s signed-in Codex CLI. **Run locally** handles built-in goals only.

Describe the shape in your own words. Try `Walk behind me in a V, three blocks apart, for 45 seconds`. Astra can arrange separate bots in single file, side by side, in a circle, V or grid, along a left or right diagonal, or in a custom pattern. Ask for 1–8 blocks of spacing. The team turns with you. Obstacles and unloaded terrain can split a long line into rows. Use `/astra goal clear` to cancel.

### Look up a public subject with Web build

Start a Follow group in a world you host with `/astra follow 3 full`. Try `/astra goal web build a European bee-eater` or enter `build a European bee-eater` in **J → Goal** and choose **Web build**. An unsupported build may reopen the panel with that option. Other planner requests keep web search disabled.

Each Web build uses one request through the host’s signed-in Codex CLI with GPT-6.3 Astra access. AstraPlay sends only your prompt and omits the game summary. Search terms may reach search providers. **Use public subjects only and leave out private details.** The mod accepts one colored blueprint and rejects gameplay commands. Results vary. See **J → Activity → Astra plans** for decisions.

### Manual goals and automatic strategy

AstraPlay sets no request-count cap on manual `/astra goal` prompts, **Send to Astra** or **Web build**. Manual requests leave the automatic strategy budget untouched. Only automatic strategy is capped at 12 requests per team or one per duel. The host’s account usage and provider limits still apply to all Astra calls.

### Start a design in Creative

Try `/astra goal build me a duck` in a Local group without a Codex account. Leave a flat, clear 13 × 15 area nearby. If your team is in Survival, the design waits for Creative. Run `/astra gamemode creative` to start it or `/astra goal clear` to cancel. You need permission to use `/gamemode`. Bots never change modes automatically.

Creative builders can add trim and accents to uncolored walls, platforms and custom shapes with no fixed material. Switching modes leaves existing blocks untouched. Survival builds still use real supplies.

[Full guide](https://github.com/AidenRTRRgfdm/AstraPlay/blob/v1.6.4/GUIDE.md) · [Changelog](https://github.com/AidenRTRRgfdm/AstraPlay/blob/v1.6.4/CHANGELOG.md)
