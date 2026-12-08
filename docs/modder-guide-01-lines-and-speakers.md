# Lines and speakers

This chapter is for mod makers, and for pack makers who want the rules behind a line. It covers saying a line from Java and its options, what happens to a line from start to end, the four kinds of speaker, the handle that says how it ended, and how bubbles show.

## Saying lines

```java
BarkHandle say(Entity speaker, Component text)
BarkHandle say(Entity speaker, Bark bark)
BarkHandle say(Entity speaker, Bark.Builder bark)
List<BarkHandle> sayAll(Entity speaker, List<Bark> barks)
void stop(Entity speaker)
boolean isSpeaking(Entity speaker)
```

These are static methods of `Barks`. Each also takes a `BarkSpeaker` in place of the entity (see [Speakers](#speakers)).

- `say` queues one line. By default it waits until the speaker's current and queued lines are done.
- `sayAll` queues a sequence, 0.25 s (5 ticks) apart, and returns one handle per line.
- `stop` ends the speaker's current line and clears its queue, all as `CANCELLED`. A scene the speaker is in ends too, and its bubbles already showing play out (see [Busy speakers](modder-guide-05-scenes.md#busy-speakers)).
- `isSpeaking` is true while the speaker has a line showing or queued.

All of these, and the `BarkHandle` methods, may be called from any thread: Barks moves the work onto the server thread. Off the server thread, `isSpeaking` may be momentarily stale.

### Bark options

`Bark.of(text)` returns a `Bark.Builder`. `build()` gives an immutable `Bark`, and `toBuilder()` copies one for changes.

| Builder method | Meaning | Default |
|---|---|---|
| `of(Component text)` | The line. Translatable, styled, may contain inline tags. | required |
| `text(Component text)` | Replaces the line, keeping every other option (for `BeforeSay` listeners, with `toBuilder()`). | the text given to `of` |
| `shape(BarkShape)` | SPEECH, THOUGHT, SHOUT or WHISPER. | SPEECH |
| `emotion(Identifier)` / `emotion(BarkEmotion)` | The emotion. | `barks:neutral` |
| `voice(Identifier)` / `voice(BarkVoice)` | The typing voice. | none (silent) |
| `typingSpeed(double)` | Characters per second, positive. The emotion's multiplier still applies on top. | 40, times the emotion's multiplier |
| `duration(int ticks)` | Fixed hold time after typing. | `clamp(1.5 s + 0.06 s x characters, 2 s, 10 s)` |
| `thinking(int ticks)` | A "..." pause before the text. | 0 |
| `interrupt()` / `interrupt(boolean)` | End the speaker's current line and drop the lines queued before this one (see [Interrupting](#interrupting)). | off |
| `alsoInChat()` / `alsoInChat(boolean)` | Also send the line to chat. | off |
| `speakerName(Component)` | The name on the bubble's tab and in chat, on any kind of speaker (see [The name tab](#the-name-tab)). An empty name, or one of only spaces, means no tab; an empty one also leaves the chat line as just the words. | the entity's display name, the block's name, or none for a point or a screen spot |
| `tint(int rgb)` | Bubble fill colour, `0xRRGGBB`. It replaces a style's fill colour but keeps its opacity and borders. On a skin it multiplies the colours of the box's middle. | none |
| `skin(Identifier)` | The skin the line asks for: a resource pack's, or a built-in style as `barks:<style>`, such as `barks:marble`. Each player's client decides (see [A mod's request](modder-guide-09-skins.md#a-mods-request)). | none: the player's pick |
| `range(double blocks)` | Overrides the shape's range. | the shape's range |
| `to(Collection<ServerPlayer>)` | Only these players, who must still be in range, see the line. | everyone in range, in the speaker's dimension |
| `audience(Set<UUID>)` | The same, by player UUID, so a new bark can keep another's `audience()`. | everyone in range, in the speaker's dimension |

A line in a data file takes the same options as keys: `shape`, `emotion`, `voice`, `typing_speed`, `duration`, `thinking`, `chat`, `speaker_name`, `tint` (`"#RRGGBB"`) and `skin`. `/bark say` takes them too, with `interrupt` and `range` (see [The /bark command](modder-guide-12-reference.md#the-bark-command)).

Here a villager says a line at 10 characters a second, then one at 80:

<img src="images/typing-speed.gif" width="400" alt="“Let me think...” types out slowly, letter by letter, then “Got it! This way!” arrives below it and types out almost at once as the first bubble steps back.">

### Line settings by translation key

A line whose text is a translation key can get its emotion, voice and the rest from a file, wherever it is said from: Java, a command or another file. `data/mypack/barks/lines/dojo.json`:

```json
{
  "mypack.dojo.greet": {
    "emotion": "mypack:stern",
    "voice": "mypack:low",
    "shape": "speech",
    "tint": "#B03A2E",
    "typing_speed": 18,
    "duration": 80,
    "thinking": 10,
    "chat": true,
    "speaker_name": { "translate": "mypack.dojo.sensei", "fallback": "Sensei" }
  },
  "mypack.dojo.whisper": {
    "shape": "whisper"
  }
}
```

Each key takes the file options listed above. Now `Barks.say(entity, Component.translatable("mypack.dojo.greet"))` is stern, and so is every file line with that key.

- A line's own settings win. The file fills in only what the line leaves unset, so a mod's choice in Java isn't silently changed. To restyle a line that sets its own emotion, a pack overrides that emotion instead.
- Settings apply only when the line's whole text is that translation key. A key inside a longer text, or a literal, gets none.
- They are applied before `BeforeSay` listeners run. A listener that changes a line's text to another key doesn't get that key's settings.
- All lines files merge into one table. A key given twice is replaced whole by the one loaded later (see [Overrides](modder-guide-08-data-packs.md#overrides)).

`Bark.withDefaults(other)` does the same in Java: it fills in the options a bark didn't set from another bark's.

## A line's life

A line's turn is its thinking pause, its typing and its hold. When the emotion's arrival opens the bubble before typing (`unroll`, `unfold` and `puff` do), the turn includes that arriving move too. When the turn ends, the finish callback fires and the speaker's next queued line starts. The bubble lingers about 4 s (80 ticks) more, then leaves with its emotion's leaving move.

Here three lines follow one another, each starting as the one before ends its turn, while the older bubbles linger and step back:

<img src="images/stack.gif" width="400" alt="“The well ran dry.”, “Then the crops failed.” and “And now, this!” arrive one after another, each new bubble pushing the older ones up, smaller and fainter.">

- The server owns the queue and the clock, and clients only draw. A player with reduced motion, whose line appears whole instead of typing, sees the bubble for the same time.
- Typing is timed by the server's own translation of the text, so typing speed in other languages is approximate.
- A line whose text is blank once the tags are removed finishes at once as `FINISHED` and shows nothing.
- Who sees a line, its audience and range, is decided when the line starts, not when `say` is called: a queued line goes to the players in range once its turn comes.

### Interrupting

`interrupt()` acts when its own line is queued, not when it starts. At that moment it ends the speaker's current line and drops every line queued before it, all as `INTERRUPTED`, and its own line starts at once. Lines queued after it are not touched.

So in a `sayAll`, set it on the first bark only. On a later bark it drops the earlier barks of the same list, which are already queued by then.

### Lines that continue

A `<next>` tag ends the bubble there and carries the rest on as the speaker's next bubble. A long line stays a few rows high without a `sayAll`:

```java
Barks.say(elder, Component.translatable("chat.mymod.elder.long_story"));
```

```json
"chat.mymod.elder.long_story": "Long ago the rift opened over this village.<next>The stalkers came first, and then the fog.<next>We never found out why."
```

Here `The rift opened first.<next>Then the fog came.` shows as two bubbles:

<img src="images/typing-parts.gif" width="400" alt="“The rift opened first.” types out, then “Then the fog came.” arrives below it as a bubble of its own and types out, while the first part steps back.">

- **Each part keeps the line's options**: shape, emotion, voice, tint, typing speed and the rest. Each part types and holds by its own length. A `duration(...)` applies to each part, and a `thinking(...)` pause only to the first.
- **One handle covers the whole line.** It finishes when the last part's turn ends. A line cut short between parts, by an interrupt or a stop, ends `INTERRUPTED` or `CANCELLED`, and its later parts never show.
- **`BeforeSay` and `Started` fire once**, for the whole line; `Started` when the first part starts.
- **In a scene the parts count as one turn**, so nobody else speaks between them. Flinch and shout over act on the first part only.
- **Chat gets the whole line once**, its parts joined with spaces, when the first part starts: for `alsoInChat`, a player's chat copy and players without Barks.
- **A translator keeps the same `<next>` tags.** The server splits the line by its own translation. A reader whose translation has more parts sees the extras joined onto their last part, with spaces between, as in chat. A reader whose translation has fewer sees nothing for the missing parts. A `<next>` in a translation where the server's text has none shows as a space.
- `\<next>` writes a literal `<next>`. A part with nothing but white space is left out.

## Speakers

A line is said by a `BarkSpeaker`. There are four ways to make one, all static methods of `BarkSpeaker`:

```java
BarkSpeaker of(Entity entity)
BarkSpeaker at(ServerLevel level, Vec3 point)
BarkSpeaker atBlock(ServerLevel level, BlockPos pos)
BarkSpeaker onScreen(ServerPlayer player, float x, float y)
```

The `Barks` methods that take an entity are shortcuts for `BarkSpeaker.of(entity)`. Everything else about a line is the same for every kind: emotions, moves, voices, typing, queues, handles, events and a reader's own values.

```java
Barks.say(BarkSpeaker.atBlock(level, statuePos), Component.translatable("chat.mymod.statue.wakes"));
```

A speaker answers only for what it is. `entity()`, `block()`, `point()` and `screen()` each return an `Optional`, empty unless the speaker is of that kind, and `level()` is the entity's, the point's or the block's level, empty for a screen spot. Read the accessors you need rather than assuming these four kinds are all there are (see [Values that may grow](modder-guide-12-reference.md#values-that-may-grow)).

Two speakers are the same when they are the same thing: an entity by its UUID; a point only at the exact same position in the same level, so 10.0 and 10.000000001 are different speakers; a block at the same block position in the same level; a screen spot at the same player and spot. A second line to the same speaker waits for the first. Lines to different speakers show at once.

### Blocks

`BarkSpeaker.atBlock(level, pos)` makes a block speak. The bubble stands just above the middle of the block's top face. Players within the line's range see it, and the bark's audience still applies. A player needs no entity loaded, so one beyond view distance but within range still gets the bubble.

A block line is tied to the block that was there when it was said. If the block is broken or becomes a different block, or its chunk unloads, the line ends as `SPEAKER_GONE`, and a line queued behind it ends the same way when its turn comes, without showing. A door opening or a crop growing doesn't end it: it is still the same block. A line said to a new block at the same spot plays. In chat, a block's line uses the block's name, such as "Stone".

A living block speaks when a player uses it, and mourns if it is broken mid-line:

```java
@Override
protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
    if (level instanceof ServerLevel serverLevel) {
        BarkSpeaker speaker = BarkSpeaker.atBlock(serverLevel, pos);
        if (!Barks.isSpeaking(speaker)) {
            Barks.say(speaker, Bark.of(Component.translatable("chat.mymod.living_block.hello")).emotion(BarkEmotions.HAPPY))
                    .onFinish(outcome -> {
                        // broken, changed or unloaded: look before you mourn
                        if (outcome == BarkOutcome.SPEAKER_GONE && !serverLevel.getBlockState(pos).is(state.getBlock())) {
                            MyQuests.mournBlock(serverLevel, pos);
                        }
                    });
        }
    }
    return InteractionResult.SUCCESS;
}
```

### Points

`BarkSpeaker.at(level, point)` makes a spot in the world speak. The bubble stands on the exact point, which never moves. Players within the line's range see it. A point is gone only when its chunk isn't present, so a point above the build limit works. A point has no name: its chat line is just the words, unless the bark has a `speakerName`.

Several points are several speakers, so several whispers can show at once. The voice plays at the point, so a player hears where it came from.

### Screen spots

`BarkSpeaker.onScreen(player, x, y)` puts a line on one player's screen. `x` and `y` are fractions of the screen from 0 to 1, so 0.5, 0.5 is the middle. Anything else, NaN included, throws `IllegalArgumentException`.

- **Who sees it.** Only that player. Range doesn't apply. If the bark's audience leaves the player out, nobody gets the line.
- **How it looks.** The bubble wears its look as any line does, though no pack rule applies (see [Who wins](modder-guide-09-skins.md#who-wins)); the Default style's fill is see-through. It has no tail. A font pixel is one GUI pixel, whatever the player's bubble size. It stays put as the player turns.
- **Where it sits.** The newest bubble is centred on the spot. Older bubbles stack upward from it and step back. The whole stack shifts to stay on screen, and is never squeezed, even at a corner such as 1, 1.
- **HUD and menus.** It hides when the player presses F1, and open menus draw over it.
- **Voice.** It plays with no position, in the Voice sound category, as if in the player's head.
- **When it ends.** The line ends as `SPEAKER_GONE` when its player leaves the game. Changing dimension, dying and respawning don't end it. A line for a player who is offline when it is said never shows, and its handle completes `SPEAKER_GONE` on the next server tick.
- **Name and chat.** It has no name in chat or on a tab unless the line gives one. Its chat line, for a player who can't draw it, goes only to that player.

Here a line shows on the player's screen at 0.5, 0.3:

<img src="images/screen-bubble.gif" width="320" alt="“Do you hear it?” types out in a bubble with no tail, fixed on the screen above the crosshair, with no speaker under it.">

## Handles and outcomes

`BarkHandle` offers `onFinish(Consumer<BarkOutcome>)`, `cancel()`, `isDone()` and `outcome()`. A line or a scene ends with one of:

| Outcome | A line | A scene |
|---|---|---|
| `FINISHED` | The line played to the end. | Every turn played, and every line it started reached the end of its turn. |
| `INTERRUPTED` | A line with `interrupt()` was queued after it: it was playing and ended at once, or it was still queued and was dropped. | An interruption ended it (`thenEnd()`), or, for a shared scene, a line with `interrupt()` was said to one of its speakers. A scene's own line ends so too when the next turn cut in or shouted over it, or an interruption cut it off. |
| `CANCELLED` | A mod (`cancel()`, `stop`) or `/bark stop` stopped it. | Its handle's `cancel()`, `Barks.stop` or `/bark stop` on one of its speakers, shared scene or private copy alike, or the server shutting down. For a scene a trigger played, also a minute with no pick at a waiting step with replies and no timeout. |
| `SPEAKER_GONE` | The speaker is gone: an entity was removed, died, unloaded or changed dimension; a block was broken or changed, or its chunk unloaded; a point's chunk isn't present; a screen spot's player left. Its queue is dropped as well. | One of its speakers is gone, by the same rules, and the scene ended at once. |
| `PLAYER_LEFT` | Never. | A conversation: its player walked or was teleported out of talking distance, left the game, died or changed dimension (see [Walking away](modder-guide-06-conversations.md#walking-away)). A player's private copy of a scene: its player left the game (see [Per player](modder-guide-05-scenes.md#per-player)). Either: its player right-clicked another NPC whose `right_click` trigger it was keeping from starting, which then started in its place (see [Switching](modder-guide-07-triggers-and-memory.md#switching)). No other scene ends so. |

A scene line's own handle ends with its line's turn, or with the scene's outcome if the scene ends first (see [Events](modder-guide-05-scenes.md#events)).

When callbacks run:
- On the server thread.
- A callback added to a handle that has already ended runs at once, before `onFinish` returns, when called on the server thread. Callbacks nested that way run inline up to a depth of 16, then are deferred to the next server task. From another thread, a callback is queued to the server thread.
- Callbacks for lines that end during server shutdown are dropped, with one warning in the log.
- A callback that throws is logged, and stops nothing else. That holds for any `Exception`, a checked one thrown undeclared included, and any `Error`, such as a `LinkageError`. Only a `VirtualMachineError`, such as running out of memory or a stack overflow, isn't caught.

A handle keeps what it was for after it has ended: a line's speaker, a scene's speakers, a conversation's speakers and player, and for an entity speaker the entity and its level. So drop a handle once it has ended, and never keep one past a server's stop: a handle kept in a static field after leaving a singleplayer world keeps that world in memory.

### Finding a scene or conversation again

These static methods of `Barks` find a conversation or scene from either side, however it was started, and give the very handle its start returned. Each form with a `BarkSpeaker` also takes an `Entity`.

- `conversationOf(ServerPlayer)`: the conversation the player is in, playing or waiting for its speakers. This is what a start by id checks before it refuses a player who is already talking. A private copy of a conversation counts; a private copy of a scene doesn't. A player in more than one, which only `Barks.talk` with a Java-built conversation can cause, is in the one that started playing first, else the one that has waited longest. It throws `IllegalStateException` off the server thread.
- `conversationOf(BarkSpeaker)`: the shared conversation the speaker is in, once it plays. It is empty for a speaker in a plain scene, so it tells a conversation from a scene. Private copies don't count. Its `Entity` form looks a player up as a player, so the overload a variable's type picks never matters.
- `conversationOf(BarkSpeaker, ServerPlayer)`: the player's private copy with the speaker, if one is playing, else the shared conversation. It is empty when the player's private copy with the speaker is a plain scene, which wins over a shared conversation for them. Its `Entity` form always treats the entity as a speaker.
- `sceneOf(BarkSpeaker)` and `sceneOf(BarkSpeaker, ServerPlayer)`: the same for scenes, a conversation's included, whose scene handle acts on the conversation.
- `scenesOf(BarkSpeaker)`: every playing scene the speaker is in, as an immutable list: the shared one first, then each private copy, in the order they took the speaker.

All but `conversationOf` for a player may be called from any thread; off the server thread the answer may be momentarily stale. Both handles answer `perPlayer()`: true for a player's private copy (see [Per player](modder-guide-05-scenes.md#per-player)).

A conversation's handle answers what it is and who is in it, the same before, during and after it, from any thread:
- `player()`: its player's UUID;
- `id()`: its id, such as `mypack:dojo` for a file's conversation, or empty for one built in Java without one;
- `speakers()`: a `SequencedSet` of every speaker of its turns and every speaker its replies hang under, in the order it claims them, never its player;
- `roles()`: for a conversation started from a file, a `SequencedMap` of its speakers by role name, in the order the roles were filled, without the role `player`. It is empty for one built in Java.

`Barks.talk` with a Java-built conversation doesn't refuse a player who is already talking, as a start by id does: a second call starts a second conversation, or queues it while its speakers are busy. So an NPC that starts a conversation when clicked asks first:

```java
@Override
protected InteractionResult mobInteract(Player player, InteractionHand hand) {
    if (player instanceof ServerPlayer serverPlayer) {
        Optional<BarkConversationHandle> conversation = Barks.conversationOf(serverPlayer);
        if (conversation.isEmpty()) {
            Barks.talk(MyNpcs.greeting(this), serverPlayer);
        } else if (!conversation.get().speakers().contains(BarkSpeaker.of(this))) {
            // talking to someone else: say so over the hotbar
            serverPlayer.sendOverlayMessage(Component.translatable("chat.mymod.npc.finish_first"));
        }
        // already talking to this NPC: the replies showing answer the click
    }
    return InteractionResult.SUCCESS;
}
```

## How bubbles show

How a player's game draws a line's bubbles: how far they show, how they stack, what blocks hide, and the name tab.

### Range and fading

The default ranges are speech 24, thought 24, shout 64 and whisper 8 blocks, set in the server config (see [Configuration](modder-guide-12-reference.md#configuration)).

- **Distance.** A bubble over a speaker fades with distance, so a busy place stays readable. It shows fully up to 8 blocks, fades gently to 35% of its opacity by the edge of its range, and fades out over the last 20% of its range. The player sets this with Distance Fade, Fade Start and Far Opacity. With Distance Fade off, a bubble shows fully until the last 20% of its range, and so does one whose range is no farther than Fade Start, as a whisper's.
- **Talking.** The speaker the player is talking with skips the distance fade: one showing them replies, and one whose bubbles still hold for the next set (see [Where replies hang](modder-guide-06-conversations.md#where-replies-hang)). A reply fades with its speaker over the last 20% of the range, never by the distance fade.
- **Pictures.** An item's model can't fade, so it goes once its bubble is under half its opacity. With the defaults, a speech bubble's pictures go from about 19 blocks off.
- **Up close.** A bubble fades out near the camera, so it never fills the screen: a line's bubble as its middle comes from 2 blocks to 1, and a reply from 1.25 blocks to 0.75. With the player's Fade Up Close off, replies stay whole and clickable however close, and the speaker's bubbles still fade.

### How bubbles stack

- At most 3 bubbles per speaker show at once (a client setting), the newest nearest the head. Text wraps at about 140 font pixels.
- A speaker's bubbles stack 5 font pixels apart, and the older ones step back: the one just above the newest is drawn at 0.9 of its size and 0.72 of its strength, and every one above that at 0.81 and 0.52. They ease there as a new line arrives, and snap there under reduced motion. Only the newest bubble has a tail. Older bubbles still show their item pictures.
- When several speakers' bubbles overlap on screen, the nearest speaker's stays in front, and the others fade to about a quarter of their opacity until they're clear of it. A speaker's own bubbles never fade each other, and a bubble mostly faded near the camera fades no other. A faded bubble can now and then be hidden by a wall just behind its speaker.
- A player's game keeps the bubbles of at most 256 speakers. A line from one more drops the speaker whose newest line is oldest, with its bubbles and replies.

### Bubbles behind blocks

A block between a bubble and the camera hides it, as with a speaker under a block, or a bubble's edge poking into a wall. The part behind the block shows faint, at 40% of its opacity, fading in and out over about a quarter of a second, or at once with reduced motion.

- A block counts only where it hides the speaker's anchor or a corner of the space its bubbles and replies take. So a thin beam across only a bubble's middle hides that part, with nothing faint through it.
- Some blocks hide nothing and make nothing faint: a block that draws nothing (a barrier, a light block, a structure void), glass, a torch, grass, a standing, wall or ceiling-hanging sign, and a banner. The bracket a wall-hanging sign hangs from does hide.
- Lava, and a mod's fluid in the lava tag, hides a bubble as a block does, except the lava the camera is in. Water hides nothing.
- An item's model can't be drawn through a block, so a picture behind one shows faint as its item's flat sprite, with the text's fading (see [Inline tags](modder-guide-02-text-and-tags.md#inline-tags)). A picture in plain view stays a model.

With See Through Walls (`seeThroughWalls`) on, whole bubbles show through blocks at full opacity instead, and every picture is its flat sprite, in plain view too. An item with no sprite is drawn as its model. A server whose `allowSeeThrough` is false shows nothing through blocks, faint or in full, and greys the option out (see [Configuration](modder-guide-12-reference.md#configuration)).

### The name tab

A speaker with a name of its own shows it on a small tab over the top-left corner of its newest bubble, in its style's look or its skin's tab. A name of its own is:
- a name the line gives with `speakerName`, or `speaker_name` in a file, on any kind of speaker;
- a player's name;
- an entity's custom name, from a name tag or a mod.

Here a villager says two lines with the speaker name Sensei, and the tab moves onto the newer bubble:

<img src="images/name-tab.gif" width="400" alt="“Breathe in.” arrives with a Sensei tab over its corner, then “Now, strike!” arrives below it and the tab moves onto the new bubble, while the older one rises and steps back without it.">

- **Who has none.** An unnamed mob, such as a plain villager, gets no tab, as vanilla shows no name tag over it. Nor does a block, a point or a screen spot, unless the line names it. An empty `speakerName`, or one of only spaces, turns the tab off for that line. Replies never have one. Every shape can have one.
- **Hidden names.** A name vanilla hides from a player stays hidden. A speaker on a team whose name tag visibility hides its name from that player (`never`; `hideForOtherTeams`, from a player on another team; `hideForOwnTeam`, from a teammate), or one invisible to the player, gets no tab. An armor stand is the exception, as in vanilla: its name shows whenever its custom name is visible, so an invisible stand used as a hologram or a narrator keeps its tab.
- **Its look.** The tab shows the line's speaker name, as chat does, in the style's own colour, without the name's own colours and formatting. Marble and Gilded write it in capitals. A name wider than about 140 font pixels is cut short with "…". A short line under a long name widens to hold its tab, and narrows back once the tab moves on.
- **Moving on.** When a new line arrives, the tab moves onto it, and the bubbles above stand higher by the tab's height. A bubble that opens as it arrives (`unroll`, `unfold` and `puff`) takes the tab once it is open, so the name never goes missing between lines.
- **Vanilla's name tag.** While one of an entity's bubbles carries its name, vanilla's name tag over it is hidden, so the name shows once, and its bubbles sit just over its head. The name tag comes back once its last bubble has left. The score line under a player's name stays. A speaker that gets no tab keeps vanilla's name tag, with its bubbles above it, and so does every speaker for a player who turns Name Tabs off (see [Configuration](modder-guide-12-reference.md#configuration)).

Previous: [Start here](modder-guide-00-start-here.md) · [Contents](modder-guide.md) · Next: [Text and tags](modder-guide-02-text-and-tags.md)
