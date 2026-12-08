# Reference

This chapter is for pack makers and mod makers alike. It covers the `/bark` command, the configuration files and reduced motion, what players without Barks or on another version of it see, the values that may grow, and making Barks optional.

## The /bark command

Everything but `/bark reply` needs permission level 2. `/bark` shows in every player's command suggestions, and only `reply` is usable without it.

- `/bark say <targets> <text> [options]` makes each target entity say the text, a text component in the `/tellraw` format.
- `/bark sayblock <pos> <text> [options]` makes the block at `pos` say the text, in the command source's level. The position must be in the world and loaded, or the command fails as `/setblock` does.
- `/bark saypoint <pos> <text> [options]` makes the exact point `pos` say the text, in the command source's level. Coordinates may be fractional and relative, such as `~ ~1.5 ~`. As in `/summon` and `/tp`, a whole-number x or z means the middle of that block, so `/bark saypoint 12 64 -3` is the point 12.5, 64, -2.5.
- `/bark stop <targets>` stops the targets' lines and clears their queues. A target in a scene or conversation ends it, as `CANCELLED`.
- `/bark stopblock <pos>` and `/bark stoppoint <pos>` stop the lines there and clear their queues. `stoppoint` stops only a point at that same exact position.
- `/bark talk <conversation> <player> [roles]`, `/bark play <scene> at <pos> [roles]`, `/bark play <scene> near <player> [roles]` and `/bark info <kind> <id>` start data files and say where they came from (see [Starting and looking up files](modder-guide-08-data-packs.md#starting-and-looking-up-files)).
- `/bark fire`, `/bark memory`, `/bark mark` and `/bark triggers` fire events, show and change what NPCs remember, and list an NPC's triggers (see [The trigger commands](modder-guide-07-triggers-and-memory.md#the-trigger-commands)).
- `/bark reply <set> <index>` is what a click on a reply in chat runs (see [Replies in chat](modder-guide-06-conversations.md#replies-in-chat)). The server decides it as strictly as a hit. It is not meant to be typed.

The text of the block and point forms is resolved against the command source. Screen spots have no command form.

`options` is an SNBT compound, the same for the `say`, `sayblock` and `saypoint` forms. An unknown key or invalid value fails the command, and every target is checked before any of them speaks.

| Key | Value | Meaning |
|---|---|---|
| `shape` | `"speech"`, `"thought"`, `"shout"` or `"whisper"` | bubble shape |
| `emotion` | string id, e.g. `"barks:angry"` | emotion (must be registered) |
| `voice` | string id, e.g. `"barks:blip"` | typing voice (must be registered) |
| `duration` | ticks | fixed hold time |
| `thinking` | ticks | thinking pause |
| `typing_speed` | characters per second | typing speed |
| `interrupt` | number: 0 off, otherwise on (`1b`) | interrupt |
| `chat` | number: 0 off, otherwise on (`1b`) | also in chat |
| `speaker_name` | string | name on the bubble's tab and in chat; an empty one means none |
| `tint` | int, or `"#RRGGBB"` | bubble fill colour |
| `skin` | string id, e.g. `"mypack:wood_sign"` | the skin the line asks for |
| `range` | blocks | overrides the shape's range |

Each option works as its builder method does (see [Bark options](modder-guide-01-lines-and-speakers.md#bark-options)): `chat` is `alsoInChat`, and the rest are the same names in camel case.

```mcfunction
/bark say @e[type=villager,limit=1] {"text":"Hello <wave>there</wave>!"} {shape:"shout",emotion:"barks:happy",tint:"#3366FF",chat:1b}
/bark sayblock 12 64 -3 {"text":"Who goes there?"} {shape:"shout"}
/bark saypoint ~ ~2 ~ {"text":"Psst... over here."} {shape:"whisper",duration:80}
/bark stopblock 12 64 -3
```

## Configuration

Both files are JSON in the `config` folder. A file that fails to load is copied to `<name>.broken` and the defaults are used. Saves are atomic, and a save that fails is logged, never thrown. Invalid values, `NaN` and infinite numbers included, are clamped or reset to defaults.

`config/barks-server.json`:

| Key | Default | Meaning |
|---|---|---|
| `ranges.speech` | 24 | range in blocks |
| `ranges.thought` | 24 | range in blocks |
| `ranges.shout` | 64 | range in blocks |
| `ranges.whisper` | 8 | range in blocks |
| `allowSeeThrough` | true | whether clients may show bubbles through blocks, faint or in full; false shows none through them. Sent to clients when they join |
| `joinNotices` | true | whether joining players get a note in chat: those without Barks, that the server uses it, and those with an older Barks, that some bubbles will look plainer until they update (see [Players without Barks](#players-without-barks)). Sent to clients when they join |

`config/barks-client.json`, which the options screen edits with Mod Menu installed:

| Key | Default | Meaning |
|---|---|---|
| `style` | `DEFAULT` | `DEFAULT`, `SILVER`, `TOOLTIP`, `PIXEL`, `PANEL`, `PARCHMENT`, `MARBLE` or `GILDED`. A style Barks doesn't know loads as `DEFAULT` |
| `skin` | `""` | the player's skin, by id, such as `mypack:wood_sign`, worn over `style`; empty for none. A skin whose pack is gone leaves the style (see [Skins](modder-guide-09-skins.md)) |
| `darkness` | 0.35 | fill opacity of the Default style, 0 to 1. The other styles ignore it: they are opaque or nearly so |
| `bubbleSize` | 0.75 | how big bubbles over speakers, and their replies, are drawn, 0.5 to 1.5, where 1 is a name tag's size ("Bubble Size", 50% to 150% in steps of 5%). A line wraps into the same rows at any size. A screen spot's bubbles follow the GUI scale instead |
| `nameTabs` | true | show a speaker's own name on a tab over its newest bubble, and hide its vanilla name tag meanwhile ("Name Tabs"; see [The name tab](modder-guide-01-lines-and-speakers.md#the-name-tab)) |
| `npcSkins` | true | let packs' rules and lines' requests choose a bubble's skin; off, every bubble wears the player's own ("Show NPC Skins") |
| `seeThroughWalls` | false | show whole bubbles through blocks at full opacity, if the server allows it. Off, the part of a bubble behind a block shows faint (see [Bubbles behind blocks](modder-guide-01-lines-and-speakers.md#bubbles-behind-blocks)) |
| `distanceFade` | true | fade bubbles over speakers as they get farther away ("Distance Fade"; see [Range and fading](modder-guide-01-lines-and-speakers.md#range-and-fading)) |
| `fadeStart` | 8 | how far away a bubble starts to fade, in blocks, 4 to 32 ("Fade Start", in steps of 1) |
| `farOpacity` | 0.35 | how faint a bubble gets by the edge of its range, 0.1 to 1 ("Far Opacity", 10% to 100% in steps of 5%) |
| `fadeUpClose` | true | fade bubbles and replies out as the camera comes close. Off, replies stay whole and clickable however close, so a conversation can always go on, as for a player stuck in their speaker's block ("Fade Up Close") |
| `copyToChat` | false | copy every bubble line to chat ("Copy Lines to Chat") |
| `bubblesPerSpeaker` | 3 | 1 to 10 |
| `maxRange` | 0 | your own maximum display range; 0 means the server's range. It only ever shortens it |
| `reducedMotion` | false | calm everything down (see [Reduced motion](#reduced-motion)) |
| `kindColors` | aqua, gold, yellow, green, red, light purple | each kind's colour (`item`, `achievement`, `quest`, `character`, `danger`, `place`), one of the 16 names in capitals, such as `LIGHT_PURPLE` |

The options screen edits a copy of the client settings and applies it when you close it. It greys out Fade Start and Far Opacity while Distance Fade is off, and See Through Walls on a server that doesn't allow it.

Styles: DEFAULT, SILVER, PARCHMENT, MARBLE and GILDED centre their rows; TOOLTIP, PIXEL and PANEL left-align them. In every style the text sits in the middle of a box widened for a name tab, its rows aligned as the style aligns them. PIXEL, PANEL, PARCHMENT and MARBLE are light, and named colours take their deeper shades there; the others are dark. A skin says both for itself, with `centered` and `light`. A bubble holding checklist marks (`<task:…>`) starts every row at the left of its text, so the marks line up. A bubble's tint replaces any style's fill colour.

### Reduced motion

With `reducedMotion` on, a player gets a still bubble, whatever the emotion says:

- The line appears whole instead of typing.
- Nothing moves: no text motion, letter moves, bubble motion, typing reactions or move tags.
- Arriving is a 3-tick fade and leaving a 10-tick fade. Interrupted and pushed-out lines keep their 4-tick fade.
- Edges are drawn, but wobbly edges and crackling spiky edges hold still. An animated skin holds its first frame.
- A flinch, a bubble's wobble and a shout over's grow-and-knock hold still, with the same timing. A cut line goes straight to its text up to the cut, plus the dash.
- Bold text stays bold.
- A rainbow stands still, and obfuscated text shows fixed scrambled letters, whether it comes from `<obf>` or from a line's own `Component` (`§k` or `withObfuscated`).
- An emphasised word stays big but doesn't move. With `stretch` or `swell`, it is drawn at its full emphasised size for the bubble's whole life, and the box is sized to fit. With `stamp`, it shows at its normal size.
- A mod's effect is drawn only if it says it handles reduced motion. In place of one that doesn't, its fallback draws, or for a tag nothing (see [Effects under reduced motion](modder-guide-10-custom-effects.md#effects-under-reduced-motion)).

Here angry's sample line plays twice, on the left with reduced motion off and on the right with it on:

<img src="images/reduced-motion.gif" width="800" alt="Side by side, the villager says “Get OUT of my field!” twice: on the left the spiky bubble bursts in, its letters slam down, “OUT” is stamped and the text shakes as the spikes crackle, while on the right the bubble fades in with the whole line at once and holds still, and both leave at the same moment.">

The server's timing doesn't change, because the setting belongs to each player.

## Players without Barks

When the server decides who sees a line, each player is checked for Barks. A player without it gets the line in chat, as a system message `Name: line`: the speaker name if the line sets one, otherwise the entity's or the block's display name. A point or a screen spot has no name, and a line with no name is just its words. A Barks client never gets both the bubble and a server chat message for one line.

- **Too far away.** A player with Barks who is too far away to have an entity speaker loaded gets the line in chat too, since a bubble needs the entity on their client. That happens when the speaker is beyond their view distance or its type's tracking range, as with a shout or a large `range(...)` at a low render distance, and always for markers, which clients never load. A block or a point needs no entity, so a player in range gets its bubble.
- **Replies** come in chat as clickable words, one message per set (see [Replies in chat](modder-guide-06-conversations.md#replies-in-chat)).
- **A line with `<next>` parts** comes once, as the whole line, its parts joined with spaces.
- **Each player's own values** are written in as they were when the line was sent: a countdown shows the time left at that moment and doesn't tick, a task's mark is the same character in the same bright colour, and a markup value is written in as its tags look in chat. Nobody sees another player's values. "Copy Lines to Chat" and `alsoInChat` give each player their own too.

A line with tags is sent as the server's own translation, with the tags turned into chat's own colours and styles, and effect tags dropped, a mod's own included. It keeps:
- colours and styles in their bright shades, as on a dark bubble. The kinds take their default colours, and rainbow and gradient become one still colour per letter;
- `<key:...>` as Minecraft's own key text, which shows the player's key;
- a word-less `<item:.../>` as the item's translatable name;
- nothing of a picture: chat has none.

In a copied or fallback line, a key's name or a word-less item's name stays one piece, in its first letter's colour, even inside a rainbow or gradient.

A vanilla client translates a line itself, so the server can't translate it for them:
- If the server's own translation of the line has no tags, the line is sent unchanged and reaches the player in their own language.
- If it has tags, the server sends its own translation, rebuilt as above. On most servers that is English, but a key's name and an item's name still reach the player in their own key and language.
- A value tag counts as a tag here, and so does an escaped `<` (`\<`, as `BarkText.escape` writes it): a line holding either reaches them as the server's own translation.
- A player whose client lacks your mod's language files sees raw translation keys on the unchanged path.

A player without Barks also gets a note in chat each time they join: "This server shows speech bubbles with the Barks mod. Without it, you'll see what characters say in chat. Get it at modrinth.com/mod/barks." It is a translatable text with that English as its fallback, since a client without Barks has no Barks language file. It is teal, so it stands apart from the server's other chat lines, and the address is a link to Barks's Modrinth page, which Minecraft asks the player to confirm before opening. The server setting `joinNotices` turns it off.

If the server lacks Barks, nothing happens on a client that has it: there is no client-only mode.

### Players on another Barks version

When a player joins, their client and the server tell each other which Barks they have, and the server sends each player only what both versions know. So a player whose Barks is older than the server's keeps their bubbles and loses only what is newer:
- Formatting their Barks doesn't know, such as a newer tag, is dropped quietly, and its words show plain.
- Something extra a line carries that their Barks doesn't know is skipped, and they see the line as their own version shows it.
- A line their Barks can't draw at all comes in chat instead, as for a player without Barks, and so do replies it can't show, as clickable words.
- A tag that neither the client nor the server knows still shows as text, with a one-time warning, so a typo stays visible.

A player whose Barks is older gets a note in chat when they join, when the server's Barks sends things theirs can't read, not merely when its version number is higher: "This server uses Barks ‹server's version› and you have ‹theirs›. Some speech bubbles will look plainer or show in chat until you update Barks at modrinth.com/mod/barks." It comes from Barks's language file and, like the note for players without Barks, is teal and links to the Modrinth page. `joinNotices` turns it off.

A client newer than the server works, and gets no note: the server only sends what both know, and a newer client draws only what its server sends.

## Values that may grow

`BarkShape`, `BarkOutcome`, `BarkEffect.Kind`, `BarkClientReplies.Result`, `BarkLiveSource.Kind` and the `Move` enums of the eight motion kinds (`BarkArrival`, `BarkLeaving`, `BarkTextMotion`, `BarkLetters`, `BarkBubbleMotion`, `BarkTypingReaction`, `BarkEmphasis` and `BarkEdge`) may gain values in 1.x. A `switch` over one of them that names every value goes wrong when a newer Barks adds one: a `switch` expression throws a `MatchException`, and a `switch` statement silently skips the new value. So give every such `switch` a default branch:

```java
String mood = switch (outcome) {
    case FINISHED -> "done";
    case INTERRUPTED, CANCELLED -> "cut off";
    case SPEAKER_GONE -> "lost";
    default -> "ended"; // a later Barks may add an outcome
};
```

`BarkValue` is a sealed interface whose kinds may grow too. A `switch` that names every kind compiles without a default branch, and then throws a `MatchException` on a kind a newer Barks adds. Give it a default branch as well:

```java
String plain = switch (value) {
    case BarkValue.Text text -> text.text().getString();
    case BarkValue.Number number -> Long.toString(number.value());
    default -> "?"; // a later Barks may add a kind
};
```

The kinds of `BarkSpeaker` and of `BarkScene.Step` may grow as well, though neither has anything to switch over. A new kind of speaker may answer empty to all of `entity()`, `block()`, `point()` and `screen()`, and a new kind of step to all of `turn()`, `waitingStep()`, `timeoutTicks()` and `replies()`. Code that asks them in turn needs a fallback for when all four are empty.

## Making Barks optional

Put every reference to `net.slk.barks.api` in one class, and only touch that class when Barks is loaded:

```java
public final class BarksHook {
    private BarksHook() {}

    public static void say(Entity speaker, Component text) {
        Barks.say(speaker, text);
    }
}

// elsewhere
if (FabricLoader.getInstance().isModLoaded("barks")) {
    BarksHook.say(npc, text);
} else {
    player.sendSystemMessage(text);
}
```

Use `"suggests"` instead of `"depends"` for `barks` in your `fabric.mod.json`. Barks is MIT licensed, so you may also include it in your jar.

`"suggests"` allows any version of Barks, so a player may have one older than the one you built against, where API you call is missing. Check the version before you touch such API, and keep those calls in the hook class:

```java
Optional<ModContainer> barks = FabricLoader.getInstance().getModContainer("barks");
boolean hasBarks;
try {
    hasBarks = barks.isPresent()
            && barks.get().getMetadata().getVersion().compareTo(Version.parse("1.0.0")) >= 0;
} catch (VersionParsingException e) {
    hasBarks = false; // can't happen for this literal
}
if (hasBarks) {
    BarksHook.registerListeners(); // registers BarkEvents listeners, builds emotions and voices
}
```

`ModContainer`, `Version` and `VersionParsingException` are in `net.fabricmc.loader.api`. You can catch `LinkageError` around the hook call instead, since a Barks without a method or class you call fails with `NoSuchMethodError` or `NoClassDefFoundError`.

Keep emotion and voice constants, such as a `public static final BarkEmotion`, in a class you load only after the version check, not in the class that says lines. If such a constant sits in the hook class and its builder is missing, the class's static initializer fails, the class is marked broken, and from then on even the plain `say` calls throw `NoClassDefFoundError`.

Previous: [Events](modder-guide-11-events.md) · [Contents](modder-guide.md)
