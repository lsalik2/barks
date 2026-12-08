# Barks

![27 mobs in a 9-by-3 grid, from a villager and a creeper to a frog and an allay, each saying "Barks!" in its own bubble](docs/images/banner.png)

Barks shows what characters say as speech bubbles: over a mob's head, above a block, at a point in the world, or on a player's screen. It's a library mod for Minecraft 26.3 on Fabric. Mods, data packs and modpacks creators use it to make their NPCs talk.

**[Get it on Modrinth](https://modrinth.com/mod/barks)** · [Full showcase](docs/full-showcase.md) · [Guide for makers](docs/modder-guide.md) · [Changelog](CHANGELOG.md) · [Report a problem](https://github.com/lsalik2/barks/issues)

## What it does

- **Bubbles with feeling.** Nine emotions, each with its own way of arriving, moving and leaving. Words can shake, wave or hop, change colour, and show item pictures.
- **Scenes.** Two or more characters take turns, cut each other off and react.
- **Conversations with replies.** An NPC hangs small reply bubbles under its line. You aim at one and click it, and everyone nearby sees what you chose.
- **NPCs that remember.** They know you've met, what you picked and what you've done, so the next visit can start with "Back again?".
- **Eight bubble styles,** and resource packs can add skins of their own.
- **Works for everyone.** A player without Barks still gets every line in chat, with replies as clickable words.

![Nine bubbles in a 3-by-3 grid, one for each emotion, each arriving its own way and moving its text: happy's waves, angry's shakes inside crackling spikes, sad's droops, scared's shivers, excited's hops, sleepy's drifts and dizzy's circles](docs/images/readme-emotions.gif)

Lines can carry colours, item pictures and words that move:

![A bubble over a villager types "Find Mira in the Old Mine and bring three diamonds, but beware the golem!", with "Mira" in green, "Old Mine" in light purple, "diamonds" in aqua with a diamond's picture and "beware the golem" in red](docs/images/colours.gif)

## Bubble styles

Each player picks the style they like:

| Default | Silver |
|---|---|
| ![Default style](docs/images/barks-default-speech.png) | ![Silver style](docs/images/barks-silver-speech.png) |
| **Tooltip** | **Pixel** |
| ![Tooltip style](docs/images/barks-tooltip-speech.png) | ![Pixel style](docs/images/barks-pixel-speech.png) |
| **Panel** | **Parchment** |
| ![Panel style](docs/images/barks-panel-speech.png) | ![Parchment style](docs/images/barks-parchment-speech.png) |
| **Marble** | **Gilded** |
| ![Marble style](docs/images/barks-marble-speech.png) | ![Gilded style](docs/images/barks-gilded-speech.png) |

A resource pack can add a skin of its own, like this sign hung from chains:

![A wooden sign hung from two chains, with Brann's name on its tab, fades in over a villager and types "Bring me three diamonds and I'll forge you a blade."](docs/images/skin-sign.gif)

## Getting it

Install Barks and [Fabric API](https://modrinth.com/mod/fabric-api) next to the mod or modpack that uses it.

- **Needs:** Minecraft 26.3, Fabric Loader 0.19.5 or newer, Fabric API 0.162.0 or newer, and Java 25.
- **Server:** Barks is needed on the server, and in singleplayer. Players can leave it out and get the lines in chat instead.
- **Settings:** [Mod Menu](https://modrinth.com/mod/modmenu) is optional and opens Barks's options. Without it, the same settings are in `config/barks-client.json`.

## Settings

- **Bubble Style:** one of the eight styles, or a resource pack's skin.
- **Bubble Size** and **Bubble Darkness.**
- **Name Tabs:** a speaker's name over its bubble.
- **Show NPC Skins:** skins that a resource pack or a mod gives some NPCs.
- **Distance Fade**, with **Fade Start** and **Far Opacity:** far bubbles fade, so a busy town stays readable.
- **Fade Up Close:** turn it off to keep replies whole and clickable when you stand very close to a speaker.
- **See Through Walls:** bubbles behind blocks show in full instead of faintly, if the server allows it.
- **Copy Lines to Chat:** a copy of every line in chat, to read later.
- **Max Range** and **Bubbles per Speaker:** how far away bubbles show, and how many one speaker stacks.
- **Reduced Motion:** still bubbles. Lines appear whole instead of typing, and nothing shakes, waves or hops.
- The colours used for items, places, characters and other highlighted words.

## Making things with Barks

- **Data packs, no code:** lines, scenes, conversations with replies, and triggers that start them are JSON files. Start with [the guide](docs/modder-guide-00-start-here.md).
- **Mods:** a Java API for all of the above, plus events and your own tags and effects. Add Barks from Modrinth's Maven repository, as [the guide](docs/modder-guide-00-start-here.md) shows.
- **Resource packs:** draw your own bubble with a picture and a small JSON file. See [Skins](docs/modder-guide-09-skins.md).

## Compatibility

Tested with Sodium, Mod Menu, Iris and on a dedicated server. With an Iris shader pack, bubbles take on the pack's haze and lighting, like the rest of the world.

## License

MIT. See [LICENSE](LICENSE).
