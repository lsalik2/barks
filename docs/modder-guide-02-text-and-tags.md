# Text and tags

This chapter is for anyone who writes a line's words. It covers the tags that colour words, move them, show item pictures and fill in values for each player, and how a mod adds tags and values of its own.

## Inline tags

Tags go in a line's text. They work inside translation strings too, because Barks reads them after translation.

| Tag | Effect |
|---|---|
| `<b>...</b>` | bold, Minecraft's own: each letter is drawn twice, a pixel apart, and takes a pixel more room |
| `<i>...</i>`, `<u>...</u>`, `<st>...</st>` | italic, underlined, struck through |
| `<obf>...</obf>` | obfuscated: letters scramble, as Minecraft's own obfuscated text does |
| `<enchanted>...</enchanted>` | the words in the enchanting-table alphabet, which no one can read |
| `<black>...</black>` and the other 15 | one of Minecraft's 16 colours, by name in lower case: `black`, `dark_blue`, `dark_green`, `dark_aqua`, `dark_red`, `dark_purple`, `gold`, `gray`, `dark_gray`, `blue`, `green`, `aqua`, `red`, `light_purple`, `yellow`, `white` |
| `<#rrggbb>...</#rrggbb>` | an exact colour: `#` and six hex digits, in either case. The closing tag names the same colour |
| `<rainbow>...</rainbow>` | letters take the colours of a rainbow, which move along the line |
| `<gradient:a:b>...</gradient>` | the colour runs from `a` at the first letter to `b` at the last. Each end is a colour name or `#rrggbb` |
| `<item>`, `<achievement>`, `<quest>`, `<character>`, `<danger>`, `<place>` | the six kinds, each with its own colour so players spot them in every mod: item aqua, achievement gold, quest yellow, character green, danger red, place light purple. A player can change each colour in the options |
| `<item:namespace:path>...</item>` | the words in the item kind's colour, then the item's picture, one letter tall. `:large` after the path makes the picture twice that size, and `:small` keeps it letter height for an item a mod made large by default |
| `<item:namespace:path/>` | the item's name in the reader's language, in the item kind's colour, then its picture |
| `<key:mapping>` | the name of the reader's key for a mapping, such as `<key:key.inventory>`: "E" by default, or whatever they rebound it to |
| `<player>` | the plain name of the player reading the line, without team colours, so it takes the look around it |
| `<count:namespace:path>`, `<count:namespace:path:goal>` | how many of the item the reader carries, or `2/3` against a goal. It counts the hotbar, main slots, off hand and armour, whatever the items' data, but not an ender chest or what is inside a bundle or shulker box |
| `<kills:namespace:path>`, `<kills:namespace:path:goal>` | how many of that mob the reader has ever killed: Minecraft's own statistic |
| `<stat:type_namespace:type_path:stat_namespace:stat_path>`, and the same with `:goal` | any of Minecraft's statistics, such as `<stat:minecraft:mined:minecraft:iron_ore:20>`. Distances show in whole blocks, times in seconds, and damage (which Minecraft stores in tenths, like `damage_dealt`) in whole points, rounded down; goals use the same units |
| `<score:objective>`, `<score:objective:goal>` | the reader's score in a scoreboard objective, 0 if they have none. The name may hold letters, digits, `.`, `+`, `-` and `_`, but not `:` |
| `<level>`, `<level:goal>` | the reader's experience level, or `12/30` against a goal |
| `<achievement:namespace:path/>` | an advancement's title in the reader's language, in the achievement kind's colour |
| `<value:namespace:path>` | a mod's value (see [Values for each reader](#values-for-each-reader)) |
| `<task:count:namespace:path:goal>`, `<task:kills:...:goal>`, `<task:stat:...:goal>`, `<task:score:objective:goal>`, `<task:level:goal>`, `<task:achievement:namespace:path>`, `<task:namespace:path>` | a [task mark](#task-marks). A number form needs a goal, and is done once the number reaches it. The `achievement` form is done once the reader has the advancement. The last form reads a mod's value, which must be progress or done/not done |
| `<em>...</em>` | emphasis: does what the emotion's [emphasis](modder-guide-04-motion-reference.md#emphasis) says |
| `<wave>`, `<hop>`, `<shake>`, `<shiver>`, `<droop>`, `<wobble>`, `<pulse>`, each closed as `</wave>` and so on | the letters inside make the [text motion](modder-guide-04-motion-reference.md#text-motion) of that name. `<tremble>` is another name for `<shiver>` |
| `<pause:N>` | stop typing for N ticks (a whole number) |
| `<speed:X>` | multiply the typing speed by X (0.01 to 100) until the next speed tag or the line's end |
| `<next>` | ends the bubble here and carries the rest on as the speaker's next bubble (see [Lines that continue](modder-guide-01-lines-and-speakers.md#lines-that-continue)) |
| `<cut>` | marks where a cut in or shout over stops this line: the text after it never shows. It does nothing if no turn cuts the line (see [Where a cut lands](modder-guide-05-scenes.md#where-a-cut-lands)) |

`<key:...>`, `<player>`, the value and task tags, `<pause:N>`, `<speed:X>`, `<next>` and `<cut>` have no closing tag: `</player>` is not a tag. `<item:.../>` and `<achievement:.../>` close themselves. `\<` writes a literal `<`.

A client setting, reduced motion, calms all of this down (see [Reduced motion](modder-guide-12-reference.md#reduced-motion)).

### Colours and styles

- Tags nest. The innermost open colour wins, and styles add up: `<b>` inside `<i>` is bold italic. A span may cross parts of the text with different styles, such as a translation argument, and a span left open runs to the end of the line.
- `<b>` changes only the look: bold letters type at the line's speed and move like the rest. The wrap counts their extra width.
- `<enchanted>` is only a look, as `<obf>` is. It takes colours and styles, and types and wraps like plain text.
- A colour tag colours text that brought its own colour. A `Component`'s own colours are drawn exactly as given and never shaded, so prefer tags to Java colours.
- **Shades.** Barks draws each named colour in a shade that reads on the bubble. On the dark styles (Default, Silver, Tooltip and Gilded) and in chat, a colour that is too dark, such as `<black>`, is lightened. On the light styles (Pixel, Panel, Parchment and Marble) a colour that is too light is darkened, and `<white>` is drawn in the style's own text colour, so it looks like plain text. No two named colours share a shade, and the greys keep Minecraft's order, in even steps: on the dark styles and in chat `<black>` is #8A8A8A, `<dark_gray>` #B0B0B0, `<gray>` #D7D7D7 and `<white>` white; on the light styles `<black>` is black, `<dark_gray>` #1F1F1F and `<gray>` #373737. The rainbow has its own version for the light styles. A gradient shades its named ends and leaves an exact end as written.
- An exact colour, `<#rrggbb>`, is never shaded: it is drawn as written on every style, so making it readable on the light styles is up to you.

### Moving words

Here `<shake>`, `<wave>` and `<tremble>` are each on one word:

<img src="images/effect-tags.gif" width="400" alt="In “Angry happy scared”, the letters of “Angry” jitter rapidly, “happy” bobs in a smooth wave and “scared” trembles with the odd flinch.">

- Move tags nest, and `<em>` runs too. Each `<em>` run acts on its own.
- A move tag adds its move to the letters inside it, on top of the line's text motion. It uses the move's default settings, or the emotion's own settings when the emotion's text motion is that same move.
- With an emphasis of `nothing`, the line types at its normal speed, the `<em>` tags don't show and nothing grows. In a word emphasised with `stamp`, the stamp replaces the letters move.
- A mod's tag effect, such as `<mymod:creep>...</mymod:creep>`, changes the letters inside it with the mod's own code, and its arguments fill the effect's settings in order, as in `<mymod:creep:2>`. Where it can't be drawn, its words show plain (see [Custom effects](modder-guide-10-custom-effects.md)).

### Pauses and speed

Here `<pause:12>` follows each comma:

<img src="images/typing-pauses.gif" width="400" alt="“Well, I suppose, yes.” types out, stopping for a moment after each comma.">

A `<pause:N>` with nothing typed after it is dropped. To hold the bubble longer at the end, use `duration(...)` (see [Bark options](modder-guide-01-lines-and-speakers.md#bark-options)).

### Item pictures

- `/>` is only for the word-less item tag, `<item:namespace:path/>`. An item needs its namespace: `minecraft:diamond`, not `diamond`. `</item>` closes the innermost open item span.
- An unknown item shows its words, or its id for the word-less form, and Barks logs a warning (see [Mistakes and limits](#mistakes-and-limits)).
- A picture types like one letter, moves with its letters and stays with the word before it when the line wraps. A row holding a `large` picture centres its letters on the picture. A mod can make an item's picture large by default (see [Mod tags and picture sizes](#mod-tags-and-picture-sizes)).
- A picture is its item's model, which Minecraft can't fade, so it pops in and out at half fade instead of fading with its bubble.
- Behind a block, or with "See Through Walls" on, a picture shows as its item's flat sprite, which fades as its letters do (see [Bubbles behind blocks](modder-guide-01-lines-and-speakers.md#bubbles-behind-blocks)). An item whose model has no particle texture has no sprite: with "See Through Walls" on it is drawn as its model, so a block in front hides it and its bubble's box is drawn over it, and behind a block it doesn't show faint. Barks checks at most 32 of a speaker's pictures for blocks each tick, in its bubbles newest first and then its replies, and a picture past those doesn't show faint behind a block.
- Block pictures shade slightly differently in the Nether, as do items with special models.
- A key's name is looked up when the line arrives, so a rebind while a bubble is showing takes effect on the next line.

### Values

The value tags, `<player>`, `<count:...>`, `<kills:...>`, `<stat:...>`, `<score:...>`, `<level>`, `<achievement:.../>` and `<value:...>`, are worked out for each player who reads the line, so each sees their own.

- A value takes the look around it, as `<key:...>` does: `<danger><count:minecraft:diamond:3></danger>` is red.
- A value is never read as tags, except a [markup value](#markup-values). A text value of `<danger>` shows the characters `<danger>`, so a player's text can't carry a tag into your line through a value. A text value keeps the colours the mod gave it.
- Past its goal a count stays at the goal: carrying 7 of 3 shows `3/3`. Numbers aren't grouped, so 12345 shows as `12345`, and there are no plurals, so `<count:...>` can show "1 energy fruits". A mod that needs plurals gives a text value.
- A countdown shows `m:ss`, and `h:mm:ss` from an hour up. It ticks once a second while the bubble shows, from the moment the bubble arrives, and stays at `0:00` once it reaches zero. It counts as one letter in typing and wrapping, and the bubble keeps its starting width. Every other value, and a task's state, is taken when the line starts.
- A value tag that names something that doesn't exist, gets a value of the wrong kind for it or has a broken argument shows as text, and Barks logs a warning. An `<achievement:.../>` whose advancement doesn't exist or has no title, such as a recipe unlock, shows the advancement's id in the achievement colour instead. A task whose value is missing shows as pending.
- A translator keeps the same value tags in their translation. The server works out values for the tags in its own translation of the line, so a value tag that appears only in a translation has no value, and shows `?` with a warning.
- At most 64 values are looked up for one line; the rest show `?`.

Here a countdown that starts at 4:32 ticks down:

<img src="images/countdown.gif" width="400" alt="“Next fruit in 4:32” types out, and the time ticks down once a second to 4:29 while the bubble keeps its width.">

### Task marks

A `<task:...>` tag shows one of three marks:

| State | Mark | Colour |
|---|---|---|
| done | `✔` | green |
| under way | the count, like `2/5` (and `0/5`) | yellow |
| pending | `○` | gray |

A counted task shows its count until it is done, and the circle is for a task with no count. A mark keeps its own colour inside a coloured span. A mark is only the mark: write the task's words after it, and start each task on its own row with a line break. Here `<task:mymod:rift_stalkers>` is a mod value that returns `BarkValue.progress(...)`, and `<task:mymod:rift_boss>` one that returns `BarkValue.done(...)`:

```json
"chat.mymod.rift.tasks": "Here's what I still need from the rift:\n<task:mymod:rift_stalkers> Defeat 3 <danger>rift stalkers</danger>\n<task:count:mymod:rift_stone:5> Bring back <item:mymod:rift_stone>rift stone</item>\n<task:mymod:rift_boss> Defeat the <danger>Time Warden</danger>"
```

### Mistakes and limits

- An unknown or malformed tag shows as plain text, so mistakes are visible, and Barks logs a warning once on a server, from joining it to leaving it. A server's lines get at most 100 warnings in that time, of unknown tags, unknown items and value tags with no value together.
- A line has three limits, so a long line can't stall a player's game. Each part of it, as `<next>` cuts it, is held to them on its own:
  - A part shows at most 4,096 letters, a picture, mark or countdown counting as one, and drops the rest, in bubbles and in chat.
  - At most 64 tags can be open at once. A tag that would open one more shows as text, as its closing tag does.
  - A bubble shows at most 32 rows, and a longer line ends in `…` where it is cut. Its copy in chat isn't cut there.

### Text you don't control

Tags are read in the whole translated line, translation arguments included. So text a player controls, such as an item renamed in an anvil, sign text or a chat message, can carry tags into your line: `<pause:2000000000>` stalls the speaker's queue for years, and move tags or `<em>` make the line shake or swell. Escape such text with `BarkText` before you use it, and its tags show as plain text:

```java
Barks.say(merchant, Component.translatable("chat.mymod.merchant.likes",
        BarkText.literal(item.getHoverName().getString())));
```

`BarkText.escape(raw)` puts a `\` before every `<`. Text that ends in a `\` also gets a zero-width non-joiner after it, which shows as nothing, so the `\` can't escape a tag that comes after the text. `BarkText.literal(raw)` is `Component.literal(BarkText.escape(raw))`. Your own tags, in your translation strings, still work.

## Mod tags and picture sizes

A mod can add its own tag, and choose which items get a large picture by default. Call both from the mod's initializer on the server; a common initializer works. The server sends its definitions to every client that joins, and a client draws only from what the server sent, so a mod needs no client code for them:

```java
BarkTags.register(BarkTag.builder(Identifier.fromNamespaceAndPath("mymod", "technique"), ChatFormatting.DARK_AQUA)
        .bold()
        .build());
BarkPictures.useLargePicture(Identifier.fromNamespaceAndPath("minecraft", "totem_of_undying"));
```

A line then writes `<mymod:technique>Fireball</mymod:technique>`, and `<item:minecraft:totem_of_undying/>` gets the large picture unless the tag says `:small`.

- `BarkTag.builder(id, rgb)` takes an exact colour instead, and ignores the alpha byte. The builder also has `italic()`, `underlined()`, `strikethrough()` and `obfuscated()`.
- A tag with a named colour gets the same light and dark shades as a named colour in a line. A tag with an exact colour is drawn as written on every style.
- A tag's whole name, such as `mymod:technique`, is looked up before Barks's own tags.

`BarkTags.register` throws `IllegalArgumentException` for:
- an empty path, or one with a `/`;
- a namespace Barks reserves: `barks` or one of its own tag names. The list is fixed, so a namespace that loads now always will;
- a name already registered, as a tag or as an effect (see [Custom effects](modder-guide-10-custom-effects.md));
- a name over 64 characters;
- a tag that would take the list past 1024 names, Barks's own and the tag effects included.

`BarkPictures.useLargePicture` refuses an id over 128 characters and a 1025th item, and calling it again for the same item does nothing. `BarkTags.get` and `all`, and `BarkPictures.usesLargePicture` and `largePictures`, read back what is registered.

## Values for each reader

A mod registers a value under a name, and a line shows it with `<value:namespace:path>`. Call `BarkValues.register` from the mod's initializer on the server, like a mod tag; a common initializer works. Here a merchant tells every player how long until its stock returns, and each player how many fruits they carry:

```java
BarkValues.register(Identifier.fromNamespaceAndPath("mymod", "restock"),
        (speaker, reader) -> BarkValue.countdown(restockTime(speaker)));
```

```json
"chat.mymod.merchant.sold_out": "Sold out! Come back in <value:mymod:restock>. You have <count:mymod:energy_fruit:3> fruits."
```

A source returns one of six kinds, made with the `BarkValue` factories:

| Factory | Shows |
|---|---|
| `BarkValue.text(Component)` | the text, in the reader's language. Give it a translatable text so your own words can be translated too |
| `BarkValue.number(long)` | the number |
| `BarkValue.countdown(Duration)` | the time left, ticking in the bubble. A negative time counts as zero |
| `BarkValue.progress(have, goal)` | `2/5`. `have` is from 0 and `goal` from 1 |
| `BarkValue.done(boolean)` | for `<task:...>` only: a tick or a circle. In `<value:...>` it is the wrong kind |
| `BarkValue.markup(Component)` | the text read as Barks tags where its tag stands, in the reader's language (see [Markup values](#markup-values)). In `<task:...>` it is the wrong kind |

How a source behaves:
- **It runs on the server thread, as each line starts, once for each player who will see the line.** It is told which speaker is speaking and which player is reading. It must be quick, and it may read any game state. It must not say, stop or cancel lines: doing that from inside a source reorders other lines' callbacks.
- **A source that throws, or returns null, shows `?`.** Barks logs it at ERROR once for that name. A `<task:...>` with such a value shows pending.
- **A text value must be one Minecraft can send to a player.** A translation's arguments must be texts, strings, numbers or booleans. A text with any other argument, such as a `Duration`, shows `?`, and Barks logs it at ERROR once for that name.
- **A text value over 256 characters is cut** to its first 256 as plain text, and loses its styles and translation.

A line's own text, its speaker's name and a reply's text are checked the same way: one that can't be sent to a player shows as its plain words, in the server's language and with no styles, and Barks logs it at ERROR once for that text, for up to 256 texts a session. If even its plain words are too long to send, they are cut to their first 4096 characters.

A line is timed for the reader whose values make it longest, so nobody's typing is rushed by another's short values. `BeforeSay` listeners, `Bark` equality and the `Started` event still see the line with its tags.

`BarkValues.get(name)` reads back what is registered. `BarkValues.register` throws `IllegalArgumentException` for:
- an empty path, or one with a `/`;
- a namespace Barks reserves: `barks` or one of its own tag names, which include `player`, `count`, `kills`, `stat`, `score`, `level`, `value` and `task`, so that `<task:count:...>` can tell a mod's value from a task form. The list is fixed, so a mod's `<task:namespace:path>` always reads its own value;
- a name already registered;
- a name over 64 characters.

### Markup values

`BarkValue.markup(Component)` makes a value that is read as Barks tags where its `<value:...>` tag stands, so a value can show in colours of its own. Here each reader's grade shows in its grade's colour:

```java
BarkValues.register(Identifier.fromNamespaceAndPath("mymod", "grade"),
        (speaker, reader) -> BarkValue.markup(Component.literal(switch (gradeOf(reader)) {
            case "S+" -> "<rainbow>S+</rainbow>";
            case "A" -> "<gold>A</gold>";
            case "B" -> "<light_purple>B</light_purple>";
            default -> "<gray>" + gradeOf(reader) + "</gray>";
        })));
```

```json
"chat.mymod.sensei.graded": "You earned <b><value:mymod:grade></b>."
```

How a markup value reads:
- **It sits inside the spans around its tag.** In `<b><value:mymod:grade></b>`, `<rainbow>S+</rainbow>` shows a bold rainbow S+. The colours and styles the component itself gives lie over the look around the tag, and its tags go on top.
- **Its spans end with it.** A span it opens and doesn't close ends where the value ends, so it can't change the rest of the line. A closing tag in it with nothing open inside the value, such as a `</b>` meant to close the line's `<b>`, shows as text.
- **Every tag works in it except those about values or the whole line:** the value tags, `<task:...>`, `<next>`, `<cut>`, `<pause:...>` and `<speed:...>`. Such a tag shows as text, and Barks logs a warning once for the value's name.
- **Its tags aren't letters.** The line types and holds for the value's words, as for any value.
- **It is translated, then read.** A translatable text is translated in the reader's language, and its translation is read as tags, so each language file can give its own.
- **It is checked and cut as a text value is.** One that can't be sent to a player shows `?`. One over 256 characters, its tags counted, is cut to its first 256 and still read as tags: a tag the cut goes through shows what is left of it as letters, and a span it leaves open still ends with the value.
- **Escape text a player wrote.** A markup value is the one kind whose text is read as tags, so anything a player wrote, such as their name or an item they renamed, must go into one through `BarkText.escape(...)` or `BarkText.literal(...)`, or its moves, `<em>` and item pictures take effect (see [Text you don't control](#text-you-dont-control)): `BarkValue.markup(Component.literal("<gold>" + BarkText.escape(name) + "</gold>"))`.

Previous: [Lines and speakers](modder-guide-01-lines-and-speakers.md) · [Contents](modder-guide.md) · Next: [Emotions and voices](modder-guide-03-emotions-and-voices.md)
