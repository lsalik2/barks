# Custom effects

This chapter is for mod makers who write Java. It shows how a mod adds effects of its own, tags and moves that Barks's built-in ones can't do, with client code that draws them. The Javadoc of `net.slk.barks.api.client` covers the API in full.

## What a custom effect is

A custom effect does what Barks's own moves and tags can't: a twitch for a haunted NPC's words, a crackle of energy round a bubble. It is one of two things:
- a tag around words, such as `<mymod:creep>wrong</mymod:creep>`, which changes the letters inside it;
- a custom move for one part of an emotion, such as its text motion, written `"text_motion": "mymod:sway"` in an emotion file. Barks's own move for that part is its fallback.

<img src="images/custom-effects.gif" width="760" alt="Two villagers say “Something is wrong here”: on the left the letters of “wrong” jump a pixel this way and that and now and then turn into symbols such as % and #, while on the right the same words stay plain.">

On the left, `wrong` is in a jitter tag. On the right is the same line where the effect can't be drawn, so the words show plain (see [Fallbacks](#fallbacks)).

## Registering an effect

An effect has two halves, and a mod registers both:
- **The common half** is a `BarkEffect`, in `net.slk.barks.api`: the effect's id, its kind, the settings it declares and its timing. Register it with `BarkEffects.register` in your `ModInitializer`, so the server knows it too.
- **The client half** is the code that draws it, in `net.slk.barks.api.client`. Register it with `BarkClientEffects` in your `ClientModInitializer`.

The kind decides the factory for the common half and the code for the client half:

| Kind, as an emotion file names the part | Common half | Client half, and its `BarkClientEffects` method |
|---|---|---|
| a tag | `BarkEffect.tag` | `BarkLetterEffect`, `registerLetterEffect` |
| `text_motion` | `BarkEffect.textMotion` | `BarkLetterEffect`, `registerLetterEffect` |
| `letters` | `BarkEffect.letters` | `BarkLetterEffect`, `registerLetterEffect` |
| `emphasis` | `BarkEffect.emphasis` | `BarkLetterEffect`, `registerLetterEffect` |
| `bubble_motion` | `BarkEffect.bubbleMotion` | `BarkBubbleEffect`, `registerBubbleEffect` |
| `on_typing` | `BarkEffect.typingReaction` | `BarkBubbleEffect`, `registerBubbleEffect` |
| `arrival` | `BarkEffect.arrival` | `BarkBubbleEffect`, `registerBubbleEffect` |
| `leaving` | `BarkEffect.leaving` | `BarkBubbleEffect`, `registerBubbleEffect` |
| `edge` | `BarkEffect.edge` | `BarkEdgeEffect`, `registerEdgeEffect` |

Barks calls a letter effect each frame on each typed letter it covers: inside the tag, in the line, or in an `<em>` run. It calls a bubble effect each frame, an arrival or a leaving only while the bubble arrives or leaves, and an edge each time the bubble's outline is painted.

`setting(name, default)` declares a setting, a number, up to 16 of them. `BarkEffects.register` and the `BarkClientEffects` methods throw `IllegalArgumentException` for an id they can't take, such as one already registered, one in the `barks` namespace, or, on the client, one whose common half isn't registered or is of another kind. Their Javadoc has the details.

## A tag effect

A tag that makes its letters twitch and dims them, for a haunted NPC. Its common half declares two settings: `amount`, how far a letter jumps, in pixels, and `every`, how many ticks it stays put between jumps.

```java
package com.example.mymod;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;

public final class MyMod implements ModInitializer {
    public static final BarkEffect CREEP = BarkEffect.tag(Identifier.fromNamespaceAndPath("mymod", "creep"))
            .setting("amount", 1)
            .setting("every", 3);

    @Override
    public void onInitialize() {
        BarkEffects.register(CREEP);
    }
}
```

Its client half:

```java
package com.example.mymod;

import net.fabricmc.api.ClientModInitializer;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.api.client.BarkLetter;

public final class MyModClient implements ClientModInitializer {
    /** The dim grey-green the creep draws its letters in, as 0xRRGGBB. */
    private static final int ASHEN = 0x8A9682;

    @Override
    public void onInitializeClient() {
        BarkClientEffects.registerLetterEffect(MyMod.CREEP.id(), MyModClient::creep);
    }

    /** Dims each letter, and moves it to a new spot every few ticks, its own for each letter and each bubble. */
    private static void creep(BarkLetter letter) {
        float amount = letter.settings().get("amount");
        float every = letter.settings().get("every");
        int step = (int) (letter.ticks() / Math.max(1, every));
        int spot = mix(letter.seed(), letter.index(), step);
        letter.offsetX(letter.offsetX() + (Math.floorMod(spot, 3) - 1) * amount);
        letter.offsetY(letter.offsetY() + (Math.floorMod(spot >> 8, 3) - 1) * amount);
        letter.color(ASHEN);
    }

    /** Mixes three numbers into one that looks random, the same each time for the same three. */
    private static int mix(int a, int b, int c) {
        int h = a * 0x9E3779B1 ^ b * 0x85EBCA77 ^ c * 0xC2B2AE3D;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return h;
    }
}
```

`fabric.mod.json` names both entrypoints:

```json
"entrypoints": {
  "main": [ "com.example.mymod.MyMod" ],
  "client": [ "com.example.mymod.MyModClient" ]
},
"depends": { "barks": ">=1.0.0" }
```

A line then uses the tag as it uses Barks's own, in a translation string or a data file: `"chat.mymod.stranger.wrong": "Something is <mymod:creep>wrong</mymod:creep> here."`.

Each frame, Barks calls the code's `pose` for each typed letter inside the tag, with a `BarkLetter`. Barks moves that one view from letter to letter, so read it during the call and never keep it.
- Its inputs include `index()`, the letter's place in the line; `codePoint()`; `ticks()`, the line's clock; `sinceTyped()`; `leaving()`; `seed()`, the bubble's, the same every frame; and `settings()`.
- Its pose is `offsetX`, `offsetY`, `scale`, `alpha`, `roomX` and `roomY`, each with a getter and a setter. Distances are font pixels, with y pointing down, and a size, opacity or room of 1 is the letter's own.
- A setter replaces what the moves before it left, so add to it, as `offsetX(offsetX() + ...)` does. Then a `<wave>` round the tag still waves.
- `color(rgb)` draws the letter in a colour of the effect's own. It is drawn as written on every style, so pick one that reads on light bubbles and dark.
- A setter refuses a value it can't draw, such as an offset that isn't finite, and `settings().get` refuses a name the effect doesn't declare, other than the built-in `ticks` and `typing_speed` of its kind (see [Timing](#timing)). Either switches the effect off (see [Errors](#errors)).

## A custom move in an emotion

A custom move takes one part of an emotion, with Barks's own move for that part as its fallback. A text motion that sways each letter up and down has a common half, in the same `MyMod`:

```java
public static final BarkEffect SWAY = BarkEffect.textMotion(Identifier.fromNamespaceAndPath("mymod", "sway"))
        .setting("height", 1);

// in onInitialize
BarkEffects.register(SWAY);
```

and a client half, in `onInitializeClient`:

```java
BarkClientEffects.registerLetterEffect(MyMod.SWAY.id(), letter -> {
    float height = letter.settings().get("height");
    letter.offsetY(letter.offsetY() + (float) Math.sin((letter.ticks() + letter.index() * 4) / 6) * height);
});
```

An emotion file names the effect as the kind of its part, here in `data/mymod/barks/emotions/uneasy.json`:

```json
{
  "text_motion": { "kind": "mymod:sway", "height": 2, "fallback": "wave" }
}
```

The same emotion in Java:

```java
public static final BarkEmotion UNEASY = BarkEmotion.builder(Identifier.fromNamespaceAndPath("mymod", "uneasy"))
        .textMotion(BarkTextMotion.wave())
        .custom(BarkCustomMove.of(SWAY).setting("height", 2))
        .build();

// in onInitialize, after BarkEffects.register(SWAY)
BarkEmotions.register(UNEASY);
```

The sway at height 2:

<img src="images/custom-sway.gif" width="400" alt="The letters of “Which way is up again?” rise and fall in a slow wave that runs along the line.">

- In a file, every key but `kind` and `fallback` is a setting, by the name the effect declares. A setting left out takes the effect's default. A move with no settings and the default fallback can be just its id: `"text_motion": "mymod:sway"`. A mod's move is always written with its namespace.
- `fallback` is one of Barks's own moves for the part, by name or as an object with its settings, such as `{ "kind": "wave", "height": 1 }`. Without it, the fallback is the neutral emotion's move for the part (see [Motion reference](modder-guide-04-motion-reference.md)).
- In Java the fallback is the builder's own move for the part, here `textMotion(BarkTextMotion.wave())`, or the neutral one if the builder sets none. `BarkCustomMove.of(kind, id)` names an effect without its `BarkEffect`, such as another mod's. The Javadoc of `BarkCustomMove` and `BarkEmotion` has the rest.

The server checks an emotion file's custom moves as the data loads. A move whose effect no mod registered, whose effect is of another kind, or that sets a setting the effect doesn't declare, falls back, and the file has a problem:

```
data/mymod/barks/emotions/uneasy.json (pack "mymod"): text_motion: no mod registered the effect mymod:sway, so the emotion uses its fallback
```

An emotion registered in Java is checked the same way, and its problem is logged as a warning that starts `registered in Java: emotion <id>:`. You get this problem if you register an effect's common half only in a client initializer.

## Tag arguments

A tag's arguments, after colons, fill the settings its effect declares, in the order it declares them. The creep declares `amount`, then `every`, so `<mymod:creep:2>` sets `amount` to 2, and `<mymod:creep:2:6>` sets both. A setting no argument fills takes its default.
- Arguments past the declared settings are ignored.
- Each argument is a number. A tag with one that isn't, such as `<mymod:creep:fast>`, shows as text, with a warning, as any malformed tag does (see [Inline tags](modder-guide-02-text-and-tags.md#inline-tags)).
- The closing tag is the id alone: `</mymod:creep>`.

## Fallbacks

A player sees a mod's effect only where it can be drawn. Anywhere else a custom move draws its fallback, and a tag shows its words plain. That covers a player:
- without the mod's client half, or with a version of it that has no code for the effect;
- who reduces motion, unless the effect handles reduced motion itself (see [Effects under reduced motion](#effects-under-reduced-motion));
- whose copy of the effect threw, until they rejoin or reload resources (see [Errors](#errors)).

In a reply's box, which keeps still, a tag effect's words show plain. Players without Barks get the line in chat, with a tag's words plain (see [Players without Barks](modder-guide-12-reference.md#players-without-barks)).

The server needs the mod too: a client draws only the effects the server names as it joins. So a mod with effects goes on the server and on each client that should see them. Without the mod on the server, `<mymod:creep>` is an unknown tag and shows as text, and an emotion that names `mymod:sway` falls back.

## What each kind draws

### Letter effects

A tag, a text motion, letters and emphasis all pose letters, through the `BarkLetter` described under [A tag effect](#a-tag-effect). Each frame, Barks poses a letter in this order, and each step sees the pose the steps before it left: the emphasis, then the text motion and Barks's own tags such as `<wave>`, then the tag effects round the letter, outermost first, then how the letter appears.

A letters effect times itself by `sinceTyped()`, as Barks's pop and slam do. An emphasis waits for its whole run with `sinceEmphasisTyped()`, makes room for a bigger word with `roomX` and `roomY`, and can drop the whole bubble with `jolt(px)`, as stamp does.

### Glyph swaps

`letter.glyph(codePoint)` draws another character in the letter's place this frame, in the letter's style, as `<obf>` does. The letter keeps its own room in the line, so a wider character may touch its neighbours. Swap at a steady pace, such as once every few ticks, not every frame. An item's picture, whose `codePoint()` is U+FFFC, can be moved but is neither swapped nor recoloured.

A jitter tag that swaps letters for symbols on one tick in six, and knocks them a pixel this way and that too:

<img src="images/custom-jitter.gif" width="400" alt="In “Something is wrong here”, the letters of “wrong” jump a pixel this way and that, and now and then one turns into a symbol such as % or # for a moment.">

### Extras

A letter effect can also draw extras round its letters, such as ghost copies or sparks, in `extras(BarkLetter, BarkExtras)`. Barks calls it each frame, for each letter the effect posed, once every effect has posed it. The letter's pose can be read there but not changed. `BarkExtras` draws in pixels from the letter's drawn top-left, with y pointing down:
- `glyph(codePoint, x, y, argb)` draws a character, in the letter's style;
- `fill(x0, y0, x1, y1, argb)` draws a rectangle.

A glow: a tag that colours its letters gold and rings each with faint copies a pixel out. Its common half is `BarkEffect.tag(Identifier.fromNamespaceAndPath("mymod", "energy"))`, registered as `CREEP` is, and its client half, in `onInitializeClient`, is:

```java
BarkClientEffects.registerLetterEffect(MyMod.ENERGY.id(), new BarkLetterEffect() {
    @Override
    public void pose(BarkLetter letter) {
        letter.color(0xFFE066); // gold
    }

    @Override
    public void extras(BarkLetter letter, BarkExtras extras) {
        int glyph = letter.codePoint();
        if (glyph == ' ' || glyph == 0xFFFC) {
            return; // a space has nothing to ring, and a picture no character to copy
        }
        int halo = 0x50FFD000; // faint gold, as 0xAARRGGBB
        extras.glyph(glyph, -1, 0, halo);
        extras.glyph(glyph, 1, 0, halo);
        extras.glyph(glyph, 0, -1, halo);
        extras.glyph(glyph, 0, 1, halo);
    }
});
```

A line then says `Full of <mymod:energy>energy</mymod:energy>!`:

<img src="images/custom-glow.gif" width="400" alt="“Full of energy!” types out, and “energy” comes up gold with a faint gold rim round each letter.">

Extras sit behind the line's letters, so this halo rings each letter without tinting it, and they fade and scale with the bubble. An extra may draw past the box's border, but one that doesn't fit is left out while the box opens or closes, so keep extras near their letter. The Javadoc of `BarkExtras` has the details.

### Bubble effects

A `BarkBubbleEffect` poses the whole bubble, through a `BarkBubble`, a view that is valid only during the call:
- Its inputs are `ticks()`, `progress()`, `leaving()`, `seed()`, `reducedMotion()` and `settings()`. A typing reaction also reads `words()` with `wordStart(i)`, and `letters()` with `letterStart(i)`, to move as each word or letter starts.
- Its pose is `alpha`, `scaleX` and `scaleY`, round the tail, `offsetX` and `offsetY`, and the box's shape (see [Reshaping arrivals and leavings](#reshaping-arrivals-and-leavings)), each with a getter and a setter. As with letters, add to what the steps before it left.

Each frame, Barks poses the bubble in this order: the arrival, while the bubble arrives; the bubble motion; the typing reaction; then the leaving, once the bubble leaves. Each step is the custom move where the emotion has one, or else Barks's own. A bubble that leaves quickly, as an interrupted line's does, fades instead of leaving its emotion's way, custom or not.

A bubble motion can set the bubble's `alpha` too. This flicker dims the whole bubble every few ticks:

<img src="images/custom-flicker.gif" width="400" alt="The bubble holding “Is the lamp flickering?” dims and brightens again and again, quickly, like a failing lamp.">

### Reshaping arrivals and leavings

An arrival or a leaving can do what Barks's unroll, unfold and puff do, with four more parts of the pose:
- `openWidth(open)` opens the box sideways from the tail, as unroll does, and `openHeight(open)` opens it upward, as unfold does. 1 is fully open and 0 as shut as it goes. Values up to 2 leave room to overshoot and settle back. Letters that don't fit a part-open box are left out.
- `bodyHidden(true)` hides the box and its text, leaving only the tail, and `tailReveal(share)` then shows that share of the tail, from 0 to 1, from its tip up, as puff grows its dots from the speaker's head.

An arrival times itself by `progress()`, which runs from 0 toward 1 over the arrival's ticks. Once they end, the bubble is at rest: fully open, solid, at its own size and in its own place. So end an arrival at that rest pose, or the bubble jumps to it. A leaving's `progress()` runs from 0 to 1 as the bubble leaves.

A static arrival, which shows only the tail for its first quarter, then opens the box upward in steps, shaking less as it opens. Its text waits until it has arrived:

```java
public static final BarkEffect STATIC = BarkEffect.arrival(Identifier.fromNamespaceAndPath("mymod", "static"))
        .ticks(16)
        .opensBeforeTyping(true);

// in onInitialize
BarkEffects.register(STATIC);

// in onInitializeClient
BarkClientEffects.registerBubbleEffect(MyMod.STATIC.id(), bubble -> {
    float progress = bubble.progress();
    bubble.bodyHidden(progress < 0.25f);
    bubble.tailReveal(Math.min(1, progress * 4));
    bubble.openHeight((float) Math.floor(progress * 4) / 4);
    int side = Math.floorMod((int) bubble.ticks() + bubble.seed(), 2) == 0 ? -1 : 1;
    bubble.offsetX(bubble.offsetX() + side * 2 * (1 - progress));
});
```

<img src="images/custom-static.gif" width="400" alt="Only the bubble's tail shows at first, then the box opens upward in steps, a flat bar jumping left and right less and less as it grows, and once it stands still “Can you hear me now?” types out.">

### Timing

The server times each line's typing, so a mod's arrival, leaving or emphasis gives its timing in its common half:
- `ticks(n)` on an arrival or a leaving is its length in ticks, at least 1: 8 for an arrival and 10 for a leaving unless set.
- `opensBeforeTyping(true)` on an arrival makes the text wait until the arrival's ticks are over, as unroll's does. It is false unless set.
- `typingSpeed(factor)` on an emphasis types emphasised words at that factor of the line's speed, where 0.5 is half speed. It is 1 unless set.

One use of a move can set its own length or speed with the built-in settings `ticks` and `typing_speed`, which no effect declares: `"arrival": { "kind": "mymod:static", "ticks": 12, "fallback": "pop" }` in a file, or `BarkCustomMove.of(STATIC).setting(BarkEffect.TICKS, 12)` in Java. The code reads either as it reads any setting, such as `bubble.settings().get(BarkEffect.TICKS)`.

A player whose client can't draw the mod's move still gets the server's timing: the fallback draws, but the text starts and types when the mod's move would have it. So give a custom arrival or emphasis a fallback whose timing is close to its own.

### Edges

A `BarkEdgeEffect` reshapes the bubble's outline, pixel by pixel, as Barks's spiky, puffy, wobbly and droopy edges do. Barks lays out the box and the tail as for a plain edge, then calls `shape` with a `BarkOutline`:
- `width()` and `height()` are the box's size, as far as it is open. `(0, 0)` is the box's top-left pixel, one per font pixel, with x growing to the right and y down.
- The effect may draw in the box and `reach()` pixels round it on every side.
- `filled(x, y)` tells whether a pixel is part of the body or the tail. `fill(x, y)` adds a pixel to the body, and `clear(x, y)` cuts one from it. Neither touches the tail.
- `ticks()` counts whole ticks since the bubble showed, for an animated edge.

Barks then clears what the effect added round the tail's mouth, and the style paints the new shape as it paints its own edges.

A crackling edge: a sawtooth of teeth one to three pixels deep along the box's top and sides, which crawls along a pixel each tick:

```java
BarkClientEffects.registerEdgeEffect(MyMod.CRACKLE.id(), new BarkEdgeEffect() {
    @Override
    public void shape(BarkOutline outline) {
        int width = outline.width();
        int height = outline.height();
        int tick = outline.ticks();
        for (int x = 0; x < width; x++) {
            int teeth = Math.floorMod(x - tick, 3) + 1;
            for (int out = 1; out <= teeth; out++) {
                outline.fill(x, -out);
            }
        }
        for (int y = 0; y < height; y++) {
            int teeth = Math.floorMod(y + tick, 3) + 1;
            for (int out = 1; out <= teeth; out++) {
                outline.fill(-out, y);
                outline.fill(width - 1 + out, y);
            }
        }
    }

    @Override
    public int reach() {
        return 3;
    }

    @Override
    public boolean animated() {
        return true;
    }
});
```

`CRACKLE` is `BarkEffect.edge(Identifier.fromNamespaceAndPath("mymod", "crackle"))`, registered as `CREEP` is.

<img src="images/custom-crackle.gif" width="400" alt="A fine sawtooth fringe along the top and sides of the bubble holding “Careful, it's charged!” crawls along a pixel each tick.">

- `reach()` is 4 unless the effect says otherwise, and is held between 0 and 16. Stacked bubbles keep that many pixels apart.
- Barks paints each look once and keeps it, and bubbles that look the same share it. So `shape` runs once for each distinct look, not once for each bubble, and an edge with a random pattern, from `Math.random()` say, gives every bubble with that look the one pattern. Keep `shape` to what its `BarkOutline` gives it. An edge whose `animated()` is true has a new look each tick.
- Barks asks `reach()` and `animated()` once for each line, so answer with a constant.

## Effects under reduced motion

A player who reduces motion (see [Reduced motion](modder-guide-12-reference.md#reduced-motion)) gets a still bubble, and a mod's effect is called then only if its `handlesReducedMotion()` returns true. In place of one that doesn't:
- a letter effect draws its fallback, or for a tag nothing;
- a bubble effect leaves the bubble to arrive and leave by a short fade, and keep still in between;
- an edge draws the fallback edge.

An effect that handles reduced motion is called with `reducedMotion()` true, and should then keep still. A letter's `sinceTyped()` may be negative then, as a letter shows before it types, and an edge is shaped once, at tick 0. The creep can keep its colour and drop its twitch, registered in place of the `registerLetterEffect` call above, since an id takes code once:

```java
BarkClientEffects.registerLetterEffect(MyMod.CREEP.id(), new BarkLetterEffect() {
    @Override
    public void pose(BarkLetter letter) {
        letter.color(ASHEN);
        if (!letter.reducedMotion()) {
            twitch(letter);
        }
    }

    @Override
    public boolean handlesReducedMotion() {
        return true;
    }
});
```

where `twitch` moves the letter as `creep` did. Answer `handlesReducedMotion()` with a constant: Barks may ask it at any time.

## Errors

An effect that throws doesn't take the game down. It is logged once, with its stack, and switched off: its fallback draws from the next frame, or for a tag the words plain, until the player rejoins a server or reloads resources. The same happens to an effect that passes a setter a value it refuses. The log reads:

```
Barks switched off the effect mymod:creep: it threw, so it falls back until you rejoin or reload resources
```

## Performance

- Barks calls an effect on the client thread while it draws a frame, for each letter or bubble in front of the camera, so keep the code quick, and make no new objects, strings or lambdas in a call.
- Read each setting once in a call, into a local, as the creep does.
- Pick a fallback that moves about as far as the mod's move. Stacked bubbles keep room for the fallback's bubble motion and typing reaction, not the mod's, so a mod's move that goes further may touch the bubble above.

Previous: [Skins](modder-guide-09-skins.md) · [Contents](modder-guide.md) · Next: [Events](modder-guide-11-events.md)
