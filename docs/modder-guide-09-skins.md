# Skins

This chapter is for resource-pack artists. It shows how to draw a bubble skin, a picture and a small JSON file with no code, how a pack gives a skin to some kinds of NPC, and which look a player sees.

Barks fits a skin's picture to every line, as it fits its own styles: any length of text, the shapes, the emotions' edges, the name tab and the replies. A player picks a skin as they pick a style, a pack can give one to some kinds of NPC, and a mod can ask for one for its lines. A mod's resources are a resource pack too, so a mod can ship skins.

<img src="images/skin-sign.gif" width="400" alt="A wooden sign hung from two chains, with Brann's name on its tab, fades in over the villager, types “Bring me three diamonds and I'll forge you a blade.” with a diamond's picture after “three”, and fades out.">

The sign above is the example pack in [docs/examples/assets/mypack](examples/assets/mypack): the skin, its picture and a rule, which load as written. The guide's animations show bubbles at a Bubble Size of 100%. A player's game draws them at 75% by default (`bubbleSize`, see [Configuration](modder-guide-12-reference.md#configuration)).

## The skin file

A skin is `assets/<namespace>/barks/skins/<path>.json`, with its picture under `assets/<namespace>/textures/`. Its id is the namespace and the path, without `.json`, so `assets/mypack/barks/skins/wood_sign.json` is `mypack:wood_sign`.

```
mypack/
  pack.mcmeta
  assets/mypack/
    barks/skins/wood_sign.json      -> the skin  mypack:wood_sign
    barks/skin_rules/traders.json   -> a rule
    textures/skins/wood_sign.png    -> its picture  mypack:skins/wood_sign
    lang/en_us.json                 -> its name in the style list
```

`wood_sign.json` has every part a skin can have:

```json
{
  "texture": "mypack:skins/wood_sign",
  "box": { "x": 0, "y": 0, "width": 13, "height": 18, "corner": { "left": 4, "top": 9, "right": 4, "bottom": 4 } },
  "outline": { "left": 0, "top": 5, "right": 0, "bottom": 0 },
  "tail": { "x": 37, "y": 21, "width": 7, "height": 4, "overlap": 1 },
  "tab": { "x": 24, "y": 21, "width": 12, "height": 9, "corner": 3, "inset": 6, "overlap": 4, "text": "#F3E2C0" },
  "text": { "color": "#3B2410", "shadow": false, "light": true, "centered": true },
  "padding": 5,
  "shapes": {
    "thought": {
      "box": { "x": 14, "y": 0, "width": 15, "height": 20, "corner": { "left": 5, "top": 10, "right": 5, "bottom": 5 } },
      "tail": { "x": 45, "y": 21, "width": 7, "height": 9, "overlap": 0 }
    },
    "shout": {
      "box": { "x": 30, "y": 0, "width": 15, "height": 20, "corner": { "left": 5, "top": 10, "right": 5, "bottom": 5 } }
    },
    "whisper": {
      "box": { "x": 0, "y": 21, "width": 11, "height": 16, "corner": { "left": 3, "top": 8, "right": 3, "bottom": 3 } }
    }
  },
  "edges": {
    "spiky": {
      "box": { "x": 46, "y": 0, "width": 14, "height": 19, "corner": { "left": 5, "top": 10, "right": 5, "bottom": 5 } }
    },
    "droopy": {
      "box": { "x": 61, "y": 0, "width": 13, "height": 20, "corner": { "left": 4, "top": 9, "right": 4, "bottom": 6 } }
    }
  },
  "reply": {
    "box": { "x": 12, "y": 21, "width": 11, "height": 16, "corner": { "left": 3, "top": 8, "right": 3, "bottom": 3 } },
    "band": 1
  },
  "player_choice": true,
  "name": "skin.mypack.wood_sign"
}
```

Only `texture`, `box`, `tail` and `text` are required. For each part a skin leaves out, Barks draws its own from the parts the skin has (see [The optional parts](#the-optional-parts)). So the smallest skin has four keys:

```json
{
  "texture": "mypack:skins/plain_sign",
  "box": { "x": 0, "y": 0, "width": 13, "height": 13, "corner": 4 },
  "tail": { "x": 15, "y": 0, "width": 7, "height": 4 },
  "text": { "color": "#3B2410", "light": true }
}
```

A skin file is strict: a key it can't have, a missing key or a value of the wrong kind is a problem (see [When a skin is wrong](#when-a-skin-is-wrong)). `skin.schema.json` checks a file as you write it (see [Checking files in VS Code](modder-guide-08-data-packs.md#checking-files-in-vs-code)).

## The sheet

The picture is a sheet of pieces. Each piece is a rectangle on it: `x` and `y` from the picture's top left, and `width` and `height` in pixels, each at most 256. One pixel of the picture is one font pixel of the bubble, the size Barks draws its own styles at, so the art stays as sharp as they are. Shouts, whispers, older bubbles in a stack and replies are scaled as the styles are.

- `texture` is the picture, as an id: `mypack:skins/wood_sign` is `assets/mypack/textures/skins/wood_sign.png`.
- `box` is the bubble's box. Its `corner` says how far the corners reach in from each side: one number for every side, or `{ "left": …, "top": …, "right": …, "bottom": … }`. The corners are drawn exactly as they are. The edges between them, and the middle, repeat to fit the line, and are never stretched. The corners must leave at least one pixel of middle across and down. A line's tint multiplies the colours of the middle, and nothing else.
- `tail` hangs from the middle of the box's bottom. Its top `overlap` rows (default 1) lie over the box's bottom rows, so it can join the outline.
- `text` is the text's `color`, whether it has a `shadow` (default no), and whether its rows are `centered` (default yes). Either way, when the box is wider than the text, as under big corners or a long name tab, the text sits in its middle. Set `light` on light art: named colours, such as `<gold>`, then take the darker shades they have on Parchment, and stay readable. Colours are `"#RRGGBB"`, or `"#AARRGGBB"` with the alpha first.
- `padding` is the space between the text and the box's outline: one number, or one per side, each at most 64. Without it, each side's padding is the biggest corner on that side, less the outline, among the box, each shape's and edge's box and the reply's box, so the text never sits on a corner. The tab's corners don't count. The example sets 5, so every bubble has the same space round its text whatever box it draws. Without it, the bottom would be 6, from the droopy edge's box.

## The outline and overhang

`outline` says how far in from each side of the box's art the outline sits: one number, or one per side, each at most 64. It is 0 by default, so the art's outer ring is the outline. Anything outside the outline is overhang: a drawn shadow, a margin or, in the example, the chains the sign hangs from, 5 rows above its box. Overhang is drawn as it is, fixed to the box, and no edge ever bends it.

- Barks measures from the outline: the box's size and padding, where an emotion's edge is cut in, where the tail joins, and where a reply's gold band sits.
- Overhang lies in the corners: no side's outline may be deeper than that side's corner. The edges between the corners repeat, so any overhang in them repeats too. The example's chains are in its top corners, and its top edge is clear above the outline.
- The outline holds for every box the skin draws: its shapes', its edges' and its reply's too. A box with nothing to hang there leaves those rows clear.
- Art above the box takes room in a stack, as a name tab does, so an older bubble's chains never run into the bubble above. On the HUD, a screen spot's bubble keeps room for its overhang on every side.

## The optional parts

For each part a skin leaves out, Barks draws its own from the parts the skin has:

| Part | What the skin draws | Without it |
|---|---|---|
| `tab` | The name tab, a box cut in nine like the box, round the name. It sits `inset` pixels in from the box's left (default 6, at most 64) and over its top `overlap` rows (default 4). The name is in its `text` colour (default white) | Barks's own tab, in the skin's colours: the box art's outline colour round its middle's, with the name in the skin's text colour |
| `shapes.thought` | A thought's own box and tail, such as a cloud and its dots | The skin's box, with Barks's round dots under it, in the box art's outline and middle colours |
| `shapes.shout`, `shapes.whisper` | A shout's or a whisper's own box and tail | The skin's box and tail, with Barks's jags cut into a shout's outline |
| `edges.spiky`, `edges.puffy`, `edges.wobbly`, `edges.droopy` | An emotion's edge, as a box and tail drawn with that edge | Barks cuts the edge into the skin's outline |
| `reply` | The `box` of reply bubbles, which have no tail, and how far inside the outline the aimed reply's gold `band` sits (default 1) | The skin's box, with no tail, and the band 1 pixel in |
| `animation` | Frames that loop: `frames` of them stacked down the picture, as vanilla's animated textures are, each shown for `frame_time` ticks (default 1). Every piece is on the first frame, and every part moves together | A still picture |
| `player_choice` | Whether the skin joins the player's style list (default yes). A mod's skin meant only for its own NPCs sets `false` | |
| `name` | A translation key for the skin's name in the style list, which the pack's language files give | The skin's id |

A sign with `"animation": { "frames": 4, "frame_time": 3 }` moves its grain:

<img src="images/skin-animated.gif" width="400" alt="The wood grain in a sign's picture shifts every few ticks behind “The grain in this sign moves!”, while the words keep still.">

How the parts fit together:
- A shape's or an edge's part draws a box, a tail or both, and what it leaves out is the skin's own. A thought whose part has a box but no tail gets the skin's tail, not Barks's dots.
- When a line's shape and its edge both have art, the edge's box and tail are drawn, and what only the shape draws is the shape's. A shout whose edge has art has no jags.
- Art replaces what Barks would add. A drawn spiky edge gets no spikes from Barks on top, and a drawn wobbly or droopy edge doesn't bend: it moves only through the skin's frames. A drawn thought, shout or whisper replaces Barks's dots or jags.
- Sizes and fading apply to art too, because they say how loud a line is: a shout is 25% bigger, and a whisper 20% smaller and fainter.
- An edge Barks cuts in follows the art. Each pixel the edge adds or moves takes the art of the box's nearest side, as deep from the outline as it is. So a spike's tip is the outline's colour, and a ripple carries the bands with it. Wobbly and droopy edges move every tick, as they do on the styles.
- A reply is drawn in the `reply` box, or the skin's box, never a shape's or an edge's. Until it is aimed at, it is at half strength. The aimed reply is lit with Barks's gold band, and the picked one is shaded all over, its overhang too.
- A screen spot's bubble has no tail, in a skin too.
- Under [reduced motion](modder-guide-12-reference.md#reduced-motion), an animated skin holds its first frame.

Barks paints each look of a bubble once and keeps it, so a moving edge or an animated skin is painted once for each picture it shows, not each tick. Bubbles that look the same share one, so a crowd saying the same line is painted once. Each frame, a skinned bubble costs no more to draw than a plain one, whatever its grain and shading. Barks keeps up to 64 MiB of looks, for every style and skin, and past that drops those drawn least lately, painting them again when next shown. A crowd takes the most: 30 bubbles in an animated sign, each saying its own dizzy line, keep about 35 MiB.

## When a skin is wrong

A skin that can't be used is logged as a warning, with its file, its pack and the field, and is skipped:

```
Barks skin problem, so the file is skipped: assets/mypack/barks/skins/wood_sign.json (pack "file/mypack"): tail.piece: 7x4 at 37, 21 goes past the picture, which is 40x37
```

The bubbles it would have drawn take the next look down (see [Who wins](#who-wins)). The problems are:
- a key the file can't have, a missing one, a value of the wrong kind, or a number past its maximum;
- a missing picture, or one that can't be read;
- a piece that goes past the picture, or past its first frame in a skin with `animation`, or frames that don't divide the picture's height;
- corners that leave no middle, an outline deeper than a corner, or a tail or tab that overlaps more rows than it has;
- a skin in Barks's own namespace that isn't named after one of the eight styles (see [Redrawing a style](#redrawing-a-style)).

Skins and rules load with the resource packs, and again on F3+T. Like a texture, each skin is read from the highest pack that has it, and only that copy, so a pack above can redraw another pack's skin with a file of the same id.

## Redrawing a style

A skin in Barks's own namespace, named after one of the eight styles, redraws that style for everyone with the pack: `assets/barks/barks/skins/default.json` is `barks:default`, and redraws Default. The names are `default`, `silver`, `tooltip`, `pixel`, `panel`, `parchment`, `marble` and `gilded`. A redraw shows wherever its style does: as the player's pick, or as a rule's or a line's look. In the style list it is that style, never a skin of its own.

## Rules

A pack gives a skin, or one of the styles, to some kinds of NPC with a rule file, `assets/<namespace>/barks/skin_rules/<path>.json`. `assets/mypack/barks/skin_rules/traders.json` dresses every wandering trader and villager in the sign:

```json
{
  "skin": "mypack:wood_sign",
  "entities": [ "minecraft:wandering_trader", "minecraft:villager" ]
}
```

- `skin` is the look: a skin's id, or a style's, `barks:` and its name, such as `barks:parchment`. So a pack can give its villagers Parchment without redrawing Parchment for everyone.
- `entities` lists entity type ids, and entity type tags with a `#` in front, such as `#minecraft:raiders`. Tags are data: a rule can name a tag that the game, a data pack or a mod defines, but a resource pack can't define one.
- Rules are tried from the highest pack down, and within a pack by id, by namespace and then by path. The first rule whose list holds the speaker's type, or one of its tags, gives its look. If the player lacks that look, the next step of [Who wins](#who-wins) decides, not a rule further down.
- A higher pack switches a rule off with a file of the same id whose `entities` is empty.
- Rules hold only entities. A block, a point or a screen spot wears a skin only when its line asks for one, or as the player's pick.
- `skin_rule.schema.json` checks a rule file.

## A mod's request

A line can ask for a skin, or for a style, with `skin`. In data files it is a line option, as `emotion` is: in a lines file by translation key, and on a line in a scene, a conversation, a trigger or an interruption, such as `{ "role": "trader", "text": "Fresh wares!", "skin": "mypack:wood_sign" }`. `/bark say` takes it too. In Java it is `skin(Identifier)`:

```java
Barks.say(trader, Bark.of(Component.translatable("chat.mymod.trader.wares"))
        .skin(Identifier.fromNamespaceAndPath("mypack", "wood_sign")));
```

A mod that wants a skin on every line of its NPCs sets it in a lines file, or in a `BeforeSay` listener. A request can name a style, such as `barks:marble`, which every player has.

The server sends only the id, and each player's client decides what the bubble looks like (see [Who wins](#who-wins)), so a request isn't a promise. A reply wears the look of the line it hangs under.

## Who wins

Each bubble wears the first of these looks the player has:
1. the look of a pack's rule that holds the speaker, while Show NPC Skins is on;
2. the look the line asks for, while Show NPC Skins is on;
3. the player's skin;
4. the player's style, which they always have.

So a pack's rule wins over a mod's request, and both win over the player's pick. A skin the player's packs don't give is passed over for the next step down, so a player without the pack sees their own pick. A style named at any step shows a pack's redraw of it, if there is one.

## Show NPC Skins

Players pick a skin from the Bubble Style option, where the skins of their packs that have `player_choice` come after the eight styles. **Show NPC Skins**, a client option that is on by default (`npcSkins` in `barks-client.json`), lets rules and requests choose a bubble's look. With it off, every bubble wears the player's own pick. A player whose chosen skin's pack is gone sees the style beneath it (see [Configuration](modder-guide-12-reference.md#configuration)).

## Known limits

A skin is drawn as one flat picture, ordered against its own text and the bubbles around it. So a skin behind a nearer bubble shows through it, and a see-through skin in front shows the bubble behind. A few overlaps can't be sorted that way:
- **Bubbles through walls.** With bubbles shown through walls (`seeThroughWalls`), a farther bubble's box, text and item pictures are drawn over a nearer skin. So is the faint part of a farther bubble behind a block: its box, its text and the item pictures a block hides (see [Bubbles behind blocks](modder-guide-01-lines-and-speakers.md#bubbles-behind-blocks)).
- **Three bubbles deep.** A skin faded behind a nearer bubble can cut out a plain bubble farther behind it.
- **A bubble on the move.** A bubble knocked aside by a shout over, or a speaker's new line arriving over its own older skinned line, shows cut out while it passes over the skin.
- **Two skins under a third bubble.** Two skins that a third, nearer bubble covers are drawn in no set order between themselves, so a see-through one in front may hide the one behind.

A skinned bubble is at most 512 by 512 pixels. One whose picture would be wider or taller, such as a very long line in a skin with a big padding, is drawn in the player's own style instead, and Barks logs a warning once for that skin:

```
Barks skin mypack:big_sign would paint a 530×540 bubble, over 512×512; drawn in the player's style
```

Previous: [Data packs](modder-guide-08-data-packs.md) · [Contents](modder-guide.md) · Next: [Custom effects](modder-guide-10-custom-effects.md)
