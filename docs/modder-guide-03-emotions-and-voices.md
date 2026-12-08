# Emotions and voices

An emotion decides how a line's bubble and text move, and a voice the sound a line makes as it types. This chapter shows Barks's built-in emotions and voices, how a line uses them, and how to make your own in a data file or in Java.

## The nine emotions

An emotion applies to a whole line. It bundles a move for each of the eight kinds of motion (how the bubble arrives and leaves, how its text and letters move, how it reacts to typing, what `<em>` does and what its edge looks like), a typing-speed multiplier and a voice-pitch multiplier. Most mods use the nine built-in emotions and never set the motion themselves.

Each GIF plays a line's whole life, from arriving to leaving. Happy, surprised and excited say shorter lines than their samples, so they fit the frame.

<table>
<tr><th>Emotion</th><th>Feel</th></tr>
<tr><td width="400"><img src="images/emotion-neutral.gif" width="400" alt="“Welcome to the laboratory!” fades in and types out, “laboratory” swells to 1.5 times its size and settles back, and the bubble fades out."></td><td>

**`barks:neutral`** A plain bubble that fades in and out. Nothing moves; `<em>` swells the word to 1.5 times its size.

**Sample line:** Welcome to the `<em>laboratory</em>`!

</td></tr>
<tr><td width="400"><img src="images/emotion-happy.gif" width="400" alt="A puffy bubble pops in and bobs, hopping on each word as “What a HUGEEEE catch!” types with popping letters and a stretched “HUGEEEE”, then its text waves until it pops out."></td><td>

**`barks:happy`** Pops in and bobs. The text waves and each letter pops in. It hops a little on each word, has puffy cloud edges and a slightly higher voice. `<em>` stretches the word wide.

**Sample line:** That was a `<em>HUGEEEE</em>` catch!

</td></tr>
<tr><td width="400"><img src="images/emotion-angry.gif" width="400" alt="A spiky bubble bursts in and shudders, jolting sideways on each word as “Get OUT of my field!” slams down letter by letter with “OUT” stamped, then its text shakes and its spikes crackle until it fades out."></td><td>

**`barks:angry`** Bursts in and shudders, then jolts sideways on each word. The text shakes, letters slam down and the edge is spiky. A bit faster, with a lower voice. `<em>` stamps the word.

**Sample line:** Get `<em>OUT</em>` of my field!

</td></tr>
<tr><td width="400"><img src="images/emotion-sad.gif" width="400" alt="“I lost my favourite hoe...” fades in slowly and types slowly, “favourite” stretched wide, while the text droops, the bubble sags with a drip forming at its bottom, and it sinks away."></td><td>

**`barks:sad`** Fades in slowly and types slowly (0.6x). The text droops, the bubble sags and the bottom edge drips. Lower voice. It sinks away at the end. `<em>` stretches the word slowly and holds it.

**Sample line:** I lost my `<em>favourite</em>` hoe...

</td></tr>
<tr><td width="400"><img src="images/emotion-scared.gif" width="400" alt="A rippling bubble lands squashed and wobbles into shape, then trembles as “W-what was that noise?” types fast with “that” stretched and its letters shivering, until it shrinks away."></td><td>

**`barks:scared`** Lands squashed and wobbles into shape, then trembles. The text shivers and the edge ripples. Fast typing (1.4x) and a higher voice. It shrinks away at the end.

**Sample line:** W-what was `<em>that</em>` noise?

</td></tr>
<tr><td width="400"><img src="images/emotion-surprised.gif" width="400" alt="A bubble with large, still spikes pops in big and fast, “Found DIAMONDS?!” types with each letter popping in hard and “DIAMONDS” swelling to 2.2 times its size, and it fades out."></td><td>

**`barks:surprised`** Pops in big and fast, with large spikes that don't crackle. Letters pop in hard and `<em>` swells the word to 2.2 times its size. Higher voice.

**Sample line:** You found `<em>DIAMONDS</em>`?!

</td></tr>
<tr><td width="400"><img src="images/emotion-excited.gif" width="400" alt="A puffy bubble drops in with a bounce and flutters as each letter of “Going to the NETHER!” drops in, “NETHER” swells to twice its size, and the text hops along until the bubble pops out."></td><td>

**`barks:excited`** Drops in with a bounce and hops along the line, with puffy edges and fast typing (1.3x). Each letter drops in and the bubble flutters with every letter. `<em>` swells the word to twice its size.

**Sample line:** We are going to the `<em>NETHER</em>`!

</td></tr>
<tr><td width="400"><img src="images/emotion-sleepy.gif" width="400" alt="The bubble slowly unfolds upward from its tail and breathes as “Five more minutes...” fades in letter by letter at half speed, “minutes” swells a little, and the text drifts gently until the bubble deflates."></td><td>

**`barks:sleepy`** Unfolds slowly from the tail and breathes. The text drifts gently and the letters fade in. Slow typing (0.5x), a lower voice, and it deflates at the end.

**Sample line:** Five more `<em>minutes</em>`...

</td></tr>
<tr><td width="400"><img src="images/emotion-dizzy.gif" width="400" alt="The bubble lands like jelly and bobs with a rippling edge as “Which way is up again?” slides in from the right, “up” stretched, its letters drifting in circles, until it floats away."></td><td>

**`barks:dizzy`** Lands like jelly. The text drifts in circles, the bubble bobs and its edge ripples, and letters slide in from the right. Slightly slower typing (0.9x). It floats away at the end.

**Sample line:** Which way is `<em>up</em>` again?

</td></tr>
</table>

In Java they are constants of `BarkEmotions`: `NEUTRAL`, `HAPPY`, `ANGRY`, `SAD`, `SCARED`, `SURPRISED`, `EXCITED`, `SLEEPY` and `DIZZY`.

## The four voices

A voice is a sound event, a volume, a pitch, a random pitch spread, and how many typed characters pass between sounds. Voices play in Minecraft's voice sound category. Barks's four use only vanilla sounds:

| Voice | In Java | Sound |
|---|---|---|
| `barks:blip` | `BarkVoices.BLIP` | a short note block hat every 2 characters |
| `barks:deep` | `BarkVoices.DEEP` | a low note block bass every 2 characters |
| `barks:bright` | `BarkVoices.BRIGHT` | a note block chime every 3 characters |
| `barks:villager` | `BarkVoices.VILLAGER` | a villager's mumble every 12 characters |

## Using them on a line

A line has the neutral emotion and no voice unless you set them. In a file, name them by id. A line in a scene or conversation sets its own:

```json
{ "role": "keeper", "text": "<wave>Welcome</wave>, traveller.", "emotion": "barks:happy", "voice": "barks:blip" }
```

and a lines file gives them to every line with a translation key, wherever it is said from (see [Line settings by translation key](modder-guide-01-lines-and-speakers.md#line-settings-by-translation-key)).

In Java, set them on the `Bark` (see [Bark options](modder-guide-01-lines-and-speakers.md#bark-options)):

```java
Barks.say(farmer, Bark.of(Component.translatable("chat.mymod.farmer.angry"))
        .emotion(BarkEmotions.ANGRY)
        .voice(BarkVoices.DEEP));
```

with `"chat.mymod.farmer.angry": "Get <em>OUT</em> of my field!"`.

- Put `<em>` where the line wants emphasis. The emotion decides what it does.
- The emotion's typing-speed multiplier applies on top of the line's typing speed, and its voice-pitch multiplier on top of the voice's pitch.
- An emotion id that is not registered is treated as neutral on the server, and logged once.

## Making your own

Write an emotion or a voice as a data file, with no Java, or register it from a mod. Either way the server sends its emotions and voices to each player as they join and after each `/reload`, so a mod or pack that is only on the server is enough, and a player sees an emotion without having its file, a pack's version of a built-in such as `barks:happy` included. A file replaces a Java registration with the same id, and the server logs it (see [Overrides](modder-guide-08-data-packs.md#overrides)).

An emotion sets one move for each of eight kinds. Each kind links to its moves, with their settings, defaults and GIFs:

| Kind | File key | Builder method | Moves |
|---|---|---|---|
| [Arriving](modder-guide-04-motion-reference.md#arriving) | `arrival` | `arrive(BarkArrival)` | `fade`, `pop`, `rise`, `drop`, `unroll`, `unfold`, `jelly`, `burst`, `puff` |
| [Leaving](modder-guide-04-motion-reference.md#leaving) | `leaving` | `leave(BarkLeaving)` | `fade`, `pop_out`, `shrink`, `float_away`, `sink`, `roll_up`, `deflate` |
| [Text motion](modder-guide-04-motion-reference.md#text-motion) | `text_motion` | `textMotion(BarkTextMotion)` | `still`, `wave`, `hop`, `shake`, `shiver`, `droop`, `wobble`, `pulse` |
| [Letters appearing](modder-guide-04-motion-reference.md#letters-appearing) | `letters` | `letters(BarkLetters)` | `instant`, `fade`, `drop`, `rise`, `pop`, `slam`, `slide` |
| [Bubble motion](modder-guide-04-motion-reference.md#bubble-motion) | `bubble_motion` | `bubbleMotion(BarkBubbleMotion)` | `still`, `bob`, `breathe`, `shake`, `shiver`, `sink` |
| [Reacting to typing](modder-guide-04-motion-reference.md#reacting-to-typing) | `on_typing` | `onTyping(BarkTypingReaction)` | `nothing`, `hop_each_word`, `hop_each_letter`, `squash_each_word`, `jolt_each_word` |
| [Emphasis](modder-guide-04-motion-reference.md#emphasis) | `emphasis` | `emphasis(BarkEmphasis)` | `nothing`, `stretch`, `swell`, `stamp` |
| [Edge](modder-guide-04-motion-reference.md#edge) | `edge` | `edge(BarkEdge)` | `plain`, `spiky`, `puffy`, `wobbly`, `droopy` |

A kind you leave out takes the neutral emotion's move, and both multipliers are 1. A kind can also take a mod's move, with one of Barks's own as its fallback (see [A custom move in an emotion](modder-guide-10-custom-effects.md#a-custom-move-in-an-emotion)).

### An emotion file

`data/mypack/barks/emotions/stern.json`:

```json
{
  "arrival": { "kind": "unroll", "ticks": 12, "overshoot": 0.1 },
  "leaving": "shrink",
  "text_motion": { "kind": "shake", "amount": 0.4, "every_ticks": 3 },
  "letters": { "kind": "slam", "start_size": 1.6 },
  "bubble_motion": "still",
  "on_typing": { "kind": "jolt_each_word", "amount": 0.5 },
  "emphasis": { "kind": "stretch", "width": 2, "until_it_goes": true },
  "edge": { "kind": "spiky", "size": 5, "flicker": true },
  "typing_speed_multiplier": 0.8,
  "voice_pitch_multiplier": 0.8
}
```

- Every key is optional. Each kind is a move's name (`"leaving": "shrink"`) or an object with a `kind` and the move's settings.
- A file writes the Java names in snake case: the move `popOut()` is `"pop_out"`, the setting `everyTicks` is `"every_ticks"`, and `untilItGoes()` is `"until_it_goes": true`, which works on the `stretch` and `swell` emphases only.
- [docs/schemas/emotion.schema.json](schemas/emotion.schema.json) lists every setting, and an editor can check a file against it (see [Checking files in VS Code](modder-guide-08-data-packs.md#checking-files-in-vs-code)).

### A voice file

`data/mypack/barks/voices/low.json`:

```json
{
  "sound": "minecraft:entity.villager.ambient",
  "every_characters": 3,
  "volume": 0.5,
  "pitch": 0.7,
  "pitch_spread": 0.05
}
```

- Only `sound` is required: a sound event's id. The rest default to `every_characters` 2, `volume` 0.6, `pitch` 1 and `pitch_spread` 0.08.
- The sound can be one a resource pack adds in its `sounds.json`, which the server doesn't need to know. Only players with that resource pack hear it. The server logs a note for such a voice each time the data loads, in case the id is misspelled.
- A `sound` that isn't an id at all, such as `"Low Hum"`, makes the file a problem (see [When a file is wrong](modder-guide-08-data-packs.md#when-a-file-is-wrong)).

### In Java

Register emotions and voices in your `onInitialize`. The server is enough. Registering on both sides also works, and the server's definition wins on the client.

Here is an emotion for a haughty shopkeeper, whose bubble rises in, bobs and floats away, and whose `<em>` keeps a word big until the bubble goes, and a voice that grunts:

```java
public static final BarkEmotion HAUGHTY = BarkEmotions.register(BarkEmotion.builder(
                Identifier.fromNamespaceAndPath("mymod", "haughty"))
        .arrive(BarkArrival.rise().ticks(10).distance(12f))
        .leave(BarkLeaving.floatAway().distance(14f))
        .textMotion(BarkTextMotion.wave().height(1f).speed(0.6f))
        .letters(BarkLetters.rise().distance(3f))
        .bubbleMotion(BarkBubbleMotion.bob().amount(0.75f))
        .onTyping(BarkTypingReaction.hopEachWord())
        .emphasis(BarkEmphasis.swell().size(2f).untilItGoes())
        .edge(BarkEdge.puffy().size(4))
        .typingSpeedMultiplier(0.9f)
        .voicePitchMultiplier(1.05f)
        .build());

public static final BarkVoice GRUNT = BarkVoices.register(BarkVoice.builder(
                Identifier.fromNamespaceAndPath("mymod", "grunt"), SoundEvents.PIG_AMBIENT)
        .volume(0.6f)
        .pitch(0.8f)
        .pitchSpread(0.1f)
        .everyCharacters(3)
        .build());
```

- What you leave out takes the same defaults as in a file.
- `register` throws `IllegalArgumentException` for an id already taken, and `get(Identifier)` looks one up.
- An emotion has a getter for each kind: `arrival()`, `leaving()`, `textMotion()`, `letters()`, `bubbleMotion()`, `typingReaction()`, `emphasis()` and `edge()`.
- `custom(BarkCustomMove)` puts a mod's move in one kind, and `removeCustom(part)` takes it out (see [A custom move in an emotion](modder-guide-10-custom-effects.md#a-custom-move-in-an-emotion)).

Any emotion, built-in or yours, can be the starting point for another. `toBuilder(Identifier)` copies every setting under a new id, and you change only what you want:

```java
public static final BarkEmotion GLOOMY_SAD = BarkEmotions.register(
        BarkEmotions.SAD.toBuilder(Identifier.fromNamespaceAndPath("mymod", "gloomy_sad"))
                .leave(BarkLeaving.sink().ticks(24))
                .emphasis(BarkEmphasis.stretch().width(1.3f).untilItGoes())
                .typingSpeedMultiplier(0.5f)
                .build());
```

Previous: [Text and tags](modder-guide-02-text-and-tags.md) · [Contents](modder-guide.md) · Next: [Motion reference](modder-guide-04-motion-reference.md)
