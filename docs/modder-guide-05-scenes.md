# Scenes

A **scene** is speakers taking turns, which players may watch and, at a waiting step, answer. It needs no player: two villagers can banter with nobody near. A **conversation** is a different thing, a branching talk with one player (see [Conversations](modder-guide-06-conversations.md)).

This chapter is for pack makers and mod makers. It shows a scene as a data file, then in Java, and covers turns, reactions, interruptions, waiting steps, busy speakers and who sees what.

## A scene file

A scene file goes in `data/<namespace>/barks/scenes/` (see [Where the files go](modder-guide-08-data-packs.md#where-the-files-go)). This is `data/mypack/barks/scenes/banter.json`:

```json
{
  "roles": {
    "guard": { "tag": "banter_guard" },
    "farmer": { "type": "minecraft:villager", "tag": "banter_farmer" },
    "bell": { "block": [100, 64, -20] },
    "voice": { "screen": [0.5, 0.15] }
  },
  "search_distance": 24,
  "range": 32,
  "audience": "everyone",
  "interruption": { "line": { "pause": 60 }, "say": { "role": "guard", "text": "Hm?" }, "then": "carry_on" },
  "interrupt_when_hurt": true,
  "steps": [
    { "role": "guard", "text": "Quiet night.", "emotion": "mypack:stern" },
    { "role": "farmer", "text": "Too quiet.", "pause_before": 10, "reaction": { "kind": "cut_in", "delay": 6 } },
    { "role": "bell", "text": "<wave>Dong.</wave>", "shape": "shout" },
    {
      "wait": "answer",
      "timeout": 100,
      "replies": [
        {
          "id": "carry_on",
          "text": "Carry on.",
          "run": "tag @s add carried_on",
          "lines": [ { "role": "farmer", "text": "Will do." } ]
        }
      ]
    },
    { "role": "voice", "text": "As you were." }
  ]
}
```

- `roles` names the speakers and what can play each one (see [Roles](modder-guide-08-data-packs.md#roles)).
- A step with a `role` is a line. It takes `text`, the line options (`emotion`, `voice`, `shape`, `tint`, `typing_speed`, `duration`, `thinking`, `chat`, `speaker_name`, `skin`), a `pause_before` in ticks (see [Turns and the beat](#turns-and-the-beat)) and a `reaction` (see [Reactions](#reactions)).
- A step can also be a one-of, `{ "one_of": [ line, ... ] }` (see [One of several lines](#one-of-several-lines)), or a waiting step, with `wait` (see [Waiting steps](#waiting-steps)).
- `search_distance` (default 16, at most 128) is how far roles are looked for: from the player, or from the place for a scene played at one.
- `range` is how far away the lines can be seen. `audience` is `"everyone"` (the default) or `"player"` (see [Who sees a scene](#who-sees-a-scene)).
- `interruption` and `interrupt_when_hurt` say what an interruption does (see [Interruptions](#interruptions)).

`/bark play mypack:banter near @p` plays it near a player, and `/bark play mypack:banter at 100 64 -20` at a place (see [Starting and looking up files](modder-guide-08-data-packs.md#starting-and-looking-up-files)). A trigger can play it too (see [Triggers and memory](modder-guide-07-triggers-and-memory.md)).

## A scene in Java

Build a scene with `BarkScene.builder()`, and play it with `Barks.play(scene)`, which returns a `BarkSceneHandle` (see [How a scene ends](#how-a-scene-ends)). A built scene may be played any number of times:

```java
BarkSceneHandle scene = Barks.play(BarkScene.builder()
        .then(sensei, Bark.of(Component.translatable("chat.mymod.dojo.begin")).build())
        .then(student, Bark.of(Component.translatable("chat.mymod.dojo.ready")).build())
        .build());
```

`then(speaker, bark)` takes any `BarkSpeaker` or an `Entity`. `then(BarkTurn)` takes a turn with a pause or a reaction. `Barks.sceneOf(speaker)` finds a playing scene again from one of its speakers (see [Finding a scene or conversation again](modder-guide-01-lines-and-speakers.md#finding-a-scene-or-conversation-again)).

| Scene builder method | Meaning | Default |
|---|---|---|
| `then(BarkTurn)`, `then(BarkSpeaker, Bark)`, `then(Entity, Bark)` | Adds a turn. | |
| `waitHere(String step)`, `waitHere(String step, int timeoutTicks)` | Adds a waiting step (see [Waiting steps](#waiting-steps)). | |
| `to(Collection<ServerPlayer>)` / `audience(Set<UUID>)` | Only these players see the scene. | everyone in range |
| `range(double blocks)` | How far its lines can be seen, from each line's own speaker. | each line's shape's range |
| `interruption(BarkInterruption)` | What an interruption does (see [Interruptions](#interruptions)). | `BarkInterruption.pause()` |
| `interruptWhenHurt()` / `interruptWhenHurt(boolean)` | Whether an entity speaker getting hurt interrupts the scene. | off |
| `perPlayer()` / `perPlayer(boolean)` | Each play is one player's private copy (see [Per player](#per-player)). | shared |

## Turns and the beat

A turn is a speaker and a line, with all the line's usual options. The next turn starts a beat, half a second, after the line before it finishes typing. That line stays up for its usual time, so both sides of the exchange show for a moment.

A turn can add a pause on top of the beat, `"pause_before": 20` in a file:

```java
BarkTurn.of(student, bark).pauseBefore(20) // a second after the beat
```

A line that `<next>` splits is one turn: nobody else speaks between its parts (see [Lines that continue](modder-guide-01-lines-and-speakers.md#lines-that-continue)).

A line in a scene may not set its own audience, range or `interrupt()`: set them on the scene. `BarkTurn.of` and `then` throw `IllegalArgumentException` for a bark that does.

## Who sees a scene

A scene is shared by default. Each line goes to the players in range of its own speaker when its turn comes, so a player who walks up mid-scene sees it from the next line on. A screen spot's lines go only to its player. The scene's audience and `range` narrow this.

A scene's lines go to chat by the same rules as other lines (see [Players without Barks](modder-guide-12-reference.md#players-without-barks)). A line's chat copy is the whole line, even if its bubble is later cut off.

### Per player

`perPlayer()` makes each play of a scene a private copy for one player, so one NPC can be in copies with several players at once, each going at their own pace. Play it with `Barks.play(scene, player)`:

```java
BarkScene welcome = BarkScene.builder()
        .then(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.welcome")).build())
        .then(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.rooms")).build())
        .perPlayer()
        .build();

// Each player who walks in gets their own copy, even while the innkeeper is welcoming someone else.
BarkSceneHandle mine = Barks.play(welcome, player);
```

In a file, `"audience": "player"` makes the scene per player. Each start plays a copy for the player it is started near or for. It needs a player, so `/bark play … at` refuses it, and so does a trigger that never has one (see [What sets a trigger off](modder-guide-07-triggers-and-memory.md#what-sets-a-trigger-off)).

- Only its player sees a private copy, and every reply in it is theirs to pick.
- While the copy runs, its player doesn't see its speakers' other lines, from a shared scene or said to them. Everyone else sees those speakers as if the copy weren't there. When the copy ends, a shared scene still playing reaches its player again from where it is.
- A copy ends as `PLAYER_LEFT` when its player leaves the game, or right-clicks another NPC whose trigger needs one of its speakers (see [Switching](modder-guide-07-triggers-and-memory.md#switching)). Walking away, dying or changing dimension doesn't end it.
- `Barks.play(scene)` throws `IllegalArgumentException` for a per-player scene.
- `build()` throws `IllegalStateException` for a per-player scene with an audience (`to` or `audience`), or with a reply that has `by(...)` or `byAnyone()`. In a file, a reply with `by_anyone` is a problem.
- `Barks.sceneOf(speaker, player)` finds a player's copy, and `handle.perPlayer()` is true for one.

## Reactions

A reaction is set on the turn that causes it, with `BarkTurn.reaction(BarkReaction)`, or `reaction` in a file. There are five:

| Java | File | What happens |
|---|---|---|
| `cutIn()` | `cut_in` | The line starts before the one before it is done. That line stops mid-word, with a dash: "Wait, I wa—". |
| `shoutOver()` | `shout_over` | A cut in where the new bubble grows over the cut one, which is knocked aside and fades out at once. |
| `flinch()` | `flinch` | The line comes on its turn as usual, and the scene's other showing bubbles jump back, wobble and settle. |
| `aside()` | `aside` | A small, quick bubble while the line before it is typing: a listener's "?" or "Heh". Nobody waits for it, and the talker isn't interrupted. |
| `atSameTime()` | `at_same_time` | The line starts with the one before it, and both type together. The next turn waits for both. |

- `cutIn`, `shoutOver` and `aside` also take a delay in ticks: `cutIn(15)`, or `{ "kind": "cut_in", "delay": 15 }` in a file (see [Where a cut lands](#where-a-cut-lands)). An aside's delay is how far into the line's typing it starts, a second by default.
- An aside stays up a second, unless its bark sets a `duration`.
- `cutIn`, `shoutOver`, `aside` and `atSameTime` react to the line before them, not counting asides. That must be a line, not the scene's start or a waiting step, and another speaker's. `build()` throws `IllegalArgumentException` otherwise, and such a file is a problem. A flinch may come anywhere.

In each GIF below, the villager on the left says a line and the one on the right reacts.

`cutIn()`:

<img src="images/reaction-cut-in.gif" width="760" alt="The left villager types “Wait, I wa” and stops with a dash as the right villager's “Not now!” starts.">

`shoutOver()`:

<img src="images/reaction-shout-over.gif" width="760" alt="The left villager types “The trick is to brea” and is cut off with a dash as the right villager's jagged “ENOUGH TALK!” grows in, and the cut bubble is knocked aside and fades out at once.">

`flinch()`:

<img src="images/reaction-flinch.gif" width="760" alt="The left villager says “Did you hear that?”, then the right villager shouts “BOO!” and the left bubble jumps back, wobbles and settles.">

`aside()`:

<img src="images/reaction-aside.gif" width="760" alt="While the left villager types “Then the cow said hello.”, a small “?” pops up over the right villager and leaves a second later.">

A dojo, where the student shouts over the sensei's boast, a rival snorts, and the sensei's "Silence!" makes the others flinch:

```java
Bark boast = Bark.of(Component.translatable("chat.mymod.dojo.boast")).emotion(BarkEmotions.HAPPY).build();
Bark protest = Bark.of(Component.translatable("chat.mymod.dojo.protest")).emotion(BarkEmotions.ANGRY).shape(BarkShape.SHOUT).build();
Bark snort = Bark.of(Component.translatable("chat.mymod.dojo.snort")).build();
Bark bow = Bark.of(Component.translatable("chat.mymod.dojo.bow")).build();

Barks.play(BarkScene.builder()
        .then(sensei, boast)
        .then(BarkTurn.of(student, protest).reaction(BarkReaction.shoutOver()))
        .then(BarkTurn.of(rival, snort).reaction(BarkReaction.aside()))
        .then(BarkTurn.of(sensei, bow).reaction(BarkReaction.flinch()))
        .to(List.of(watcher))
        .build());
```

```json
"chat.mymod.dojo.boast": "Ten years I have trained, and I never once<cut>, in all that time, lost a spar!",
"chat.mymod.dojo.protest": "<em>Lost one yesterday!</em>",
"chat.mymod.dojo.snort": "Heh.",
"chat.mymod.dojo.bow": "Silence! Bow."
```

### Where a cut lands

A line marks the spot where it gets cut with the `<cut>` tag, as in the boast above: the sensei's bubble stops after "I never once" and shows a dash, and the text after the marker never shows. A translator puts the marker where it fits their language. In a line that no turn cuts, the marker does nothing.

- With no marker, the line is cut halfway through its typing, or at the cutting turn's delay: `cutIn(15)` cuts 15 ticks after the cut line starts typing. A marker wins over a delay.
- If a player's translation has no marker, their bubble stops wherever its typing has got to.
- If a bubble's typing reaches its marker early, it waits there until the cut.
- Only the first `<cut>` in a line counts.

## One of several lines

A one-of says one of several lines, picked at random as its turn comes, each as likely as the others. In a file, a step, a conversation moment's line or a reply's line can be `{ "one_of": [ line, ... ] }`, with at least one line and no other key beside `one_of`:

```json
{ "one_of": [
  { "role": "guard", "text": "Quiet night." },
  { "role": "guard", "text": "Too quiet.", "emotion": "barks:scared" },
  { "role": "farmer", "text": "Lovely night for it.", "pause_before": 10 }
] }
```

In Java, `BarkTurn.oneOf` makes the turn, which goes in a scene or moment as any turn does:

```java
BarkTurn greeting = BarkTurn.oneOf(
        BarkTurn.of(guard, Bark.of(Component.translatable("chat.mymod.guard.quiet")).build()),
        BarkTurn.of(guard, Bark.of(Component.translatable("chat.mymod.guard.too_quiet")).emotion(BarkEmotions.SCARED).build()),
        BarkTurn.of(farmer, Bark.of(Component.translatable("chat.mymod.farmer.lovely")).build()).pauseBefore(10));
```

- The line picked plays as it would alone, with its own speaker, options, pause and reaction. A one-of has none of its own: `pauseBefore` and `reaction` on one throw `IllegalStateException`.
- In a conversation file, only the lines whose `checks` hold are picked from, and a one-of with none is skipped (see [Remembering in a conversation](modder-guide-07-triggers-and-memory.md#remembering-in-a-conversation)).
- Every line's speaker is held from the start: a file fills every role its one-ofs name as it starts, and a speaker named only in a one-of is busy for the whole scene (see [Busy speakers](#busy-speakers)).
- A reaction must suit whichever line is picked. So a one-of first in a scene can't hold a cut in, and a cut in right after a one-of must come from a speaker none of its lines has. `build()`, or the file's load, refuses one that breaks this.
- Replies right after a one-of whose lines have different speakers must name the speaker they hang under (see [Where replies hang](modder-guide-06-conversations.md#where-replies-hang)).
- A one-of can't hold another one-of: `BarkTurn.oneOf` throws `IllegalArgumentException`, and such a file is a problem.

## Interruptions

A scene can be interrupted by one of its entity speakers getting hurt, if the scene asks for that with `interruptWhenHurt()`, and by your mod, with `handle.interrupt()`, for anything else, such as an NPC turning hostile.

What an interruption does is a `BarkInterruption`, set for the whole scene with `interruption(...)`, or for one interruption with `handle.interrupt(setting)`. It has three parts, which combine freely:

1. **What the current line does:**
   - `keepGoing()`: nothing.
   - `pause()` or `pause(int ticks)`: the speaker's bubble shrinks to thinking dots, then grows back, and the line finishes from where it was. `pause()` is the default, 3 seconds (60 ticks). The scene's other speakers wait meanwhile.
   - `cutOff()`: the line stops mid-word, with a dash, as a cut in does.
2. **A reaction line**, or none: `thenSay(Bark)` or `thenSay(BarkSpeaker, Bark)`.
3. **What comes after:** `thenCarryOn()` (the default), or `thenEnd()`, which ends the scene as `INTERRUPTED` after the reaction.

In a file, `interruption` is `{ "line": ..., "say": ..., "then": ... }`, each key optional. `line` is `keep_going`, `pause` (the default), `{ "pause": ticks }` or `cut_off`. `say` is a line whose `role` is optional, with no `pause_before` or `reaction`. `then` is `carry_on` (the default) or `end`.

- Unless you name a speaker, the reaction is said by the hurt speaker. For `handle.interrupt()`, it is said by the speaker of the current line, or with none, of the scene's most recent line.
- Between turns or at a waiting step there is no current line, and only the reaction plays.
- An interruption that comes while an earlier one is still playing out is ignored.

```java
BarkScene.Builder builder = BarkScene.builder()
        .then(guard, Bark.of(Component.translatable("chat.mymod.gate.greeting")).build())
        .then(captain, Bark.of(Component.translatable("chat.mymod.gate.orders")).build());

// Whoever is hurt says "Ow!", and the scene carries on after the pause.
builder.interruptWhenHurt()
        .interruption(BarkInterruption.pause().thenSay(Bark.of(Component.literal("Ow!")).build()));

// Or, as if nothing happened: hurting a speaker changes nothing.
builder.interruptWhenHurt().interruption(BarkInterruption.keepGoing());

BarkSceneHandle handle = Barks.play(builder.build());

// A "!" as the guard turns hostile, for this one interruption, and the scene is over.
Bark bang = Bark.of(Component.literal("!")).shape(BarkShape.SHOUT).emotion(BarkEmotions.ANGRY).build();
handle.interrupt(BarkInterruption.cutOff().thenSay(BarkSpeaker.of(guard), bang).thenEnd());
```

Here a scene's line is interrupted with `pause(40)` once 15 letters show:

<img src="images/interrupted.gif" width="400" alt="“I once crossed the desert.” types partway, then the bubble shrinks to thinking dots, waits, grows back, and the line comes back with the text it had shown and types on to the end.">

## Waiting steps

A waiting step pauses the scene until it is continued. It is where a scene asks the player something (see [Replies at a waiting step](#replies-at-a-waiting-step)), or where your mod picks a branch itself and adds the turns that follow:

```java
BarkSceneHandle scene = Barks.play(BarkScene.builder()
        .then(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.offer")).build())
        .waitHere("reply")                                  // or waitHere("reply", 400) to give up after 20 s
        .then(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.farewell")).build())
        .build());

scene.onWaiting(step -> {
    if (step.equals("reply")) {
        MyQuests.askPlayer(player, choice -> {
            Bark answer = Bark.of(Component.translatable("chat.mymod.inn.answer." + choice)).build();
            scene.continueFrom("reply", List.of(BarkTurn.of(innkeeper, answer)));
        });
    }
});
```

- `onWaiting` runs when the scene reaches a step, with the step's name.
- `continueFrom(step)` carries on. `continueFrom(step, turns)` adds turns first, before the turns that already follow the step, so branches can share an ending: the farewell above plays after every answer. Added turns that break `build()`'s rules make it throw `IllegalArgumentException`.
- Both return false, changing nothing, unless the scene is waiting at that step, so an early or late continue can't skip a later step. `handle.waitingAt()` gives the step the scene waits at now, or empty.
- With a timeout, the scene carries on by itself, and `onTimeout(Consumer<String>)` tells your mod which step timed out. Without one it waits until you continue or stop it.
- A scene that a trigger started gives up after a minute at a step with replies and no timeout (see [A minute without an answer](modder-guide-07-triggers-and-memory.md#a-minute-without-an-answer)).

In a file, a waiting step is `{ "wait": name }` with `replies`, a `timeout` in ticks, or both. Without replies it needs a `timeout`, or the file is a problem. A mod that starts a file's scene by id gets its handle, so it can continue a step itself (see [Starting files from Java](modder-guide-08-data-packs.md#starting-files-from-java)).

### Replies at a waiting step

A waiting step can offer replies. The scene waits for a pick, plays the picked reply's own lines, and carries on with the steps that follow. The banter file's step `answer` offers one. In Java:

```java
BarkReply yes = BarkReply.of("yes", Component.translatable("chat.mymod.inn.yes"));
BarkReply no = BarkReply.of("no", Component.translatable("chat.mymod.inn.no"))
        .then(List.of(BarkTurn.of(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.pity")).build())));

BarkSceneHandle scene = Barks.play(BarkScene.builder()
        .then(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.offer")).build())
        .waitHere("offer", BarkReplies.of(yes, no))
        .then(innkeeper, Bark.of(Component.translatable("chat.mymod.inn.farewell")).build())
        .build());

scene.onPick(pick -> {
    if (pick.reply().id().equals("yes")) {
        MyQuests.accept(pick.player());
    }
});
```

A scene's replies differ from a conversation's:
- A scene's reply only says lines. A file's reply has an `id`, its `text`, and optionally `lines` said after it is picked, `run` commands (see [Actions](modder-guide-06-conversations.md#actions)), and `set_marks` and `clear_marks` (see [Marks](modder-guide-07-triggers-and-memory.md#marks)). One with `go_to`, `end`, `predicate`, `condition`, `checks` or `hand_off` is a problem, and `build()` throws `IllegalArgumentException` for one with `goTo`, `end` or `showIf`.
- A reply is open to anyone who sees it, unless `by(player)` gives it to one player. In a private copy, every reply is its player's.
- When the timeout runs out, or your mod continues the step itself, the replies close unpicked and the scene carries on.
- A player who walks away doesn't end a scene.

Where replies hang, how they show, aiming, replies in chat, and the pick callback, which in a scene can add turns, are in [Replies](modder-guide-06-conversations.md#replies) and [The pick callback](modder-guide-06-conversations.md#the-pick-callback).

## Busy speakers

- A speaker busy with a line when a scene starts finishes it first, and the scene's first turn of theirs waits for it.
- Lines said to a speaker during a shared scene wait until the scene ends, in their order.
- A speaker is in one shared scene at a time. A second scene built in Java and started with `Barks.play` waits until the first ends. A file's scene, started by id, a command or a trigger, doesn't wait: its roles pass over busy entities, and a start that can't fill one is refused (see [Roles](modder-guide-08-data-packs.md#roles)).
- Private copies never wait for a shared scene or for other players' copies, and hold back the speaker's lines only from their own player.
- `Barks.isSpeaking(speaker)` is true while the speaker is in a scene, the gaps between its lines included.
- A line with `interrupt()` said to a speaker in a shared scene ends that scene as `INTERRUPTED`, and plays at once.
- `Barks.stop(speaker)`, or `/bark stop` on one of its speakers, ends every scene the speaker is in, shared or private, as `CANCELLED`.

## How a scene ends

`BarkSceneHandle.onFinish(Consumer<BarkOutcome>)` and `outcome()` use the same `BarkOutcome` as a line (see [Handles and outcomes](modder-guide-01-lines-and-speakers.md#handles-and-outcomes)):

```java
handle.onFinish(outcome -> {
    if (outcome == BarkOutcome.FINISHED) {
        MyQuests.tick(player, "mymod:heard_the_verdict");
    }
});
```

- When a scene ends early, its lines that haven't started never show. Bubbles already showing linger and leave as usual, even after `Barks.stop` or an `interrupt()` line.
- `handle.cancel()` ends the scene as `CANCELLED`. The handle may be used from any thread, as `BarkHandle` may. Its Javadoc has the details.
- A scene played on the client is cancelled at once, with a warning.

## Events

`BeforeSay` and `Started` fire for every line in a scene (see [Events](modder-guide-11-events.md)). A scene line's `BeforeSay` fires when its turn comes, and cancelling the line skips its turn. During the call, `BarkEvents.BeforeSay.scene()` gives the scene the line will be said in, a private copy or a conversation included. `StartedLine.scene()` gives the scene of a line that started:

```java
BarkEvents.registerBeforeSay((speaker, bark) -> {
    if (BarkEvents.BeforeSay.scene().isPresent() && bark.text().getString().contains("darn")) {
        return null; // skips this turn; the scene carries on
    }
    return bark;
});

BarkEvents.registerStarted(line -> line.scene().ifPresent(scene ->
        scene.onFinish(outcome -> MyQuests.sceneEnded(line.speaker(), outcome))));
```

- `BeforeSay.scene()` is empty for an ordinary line said to a speaker who is in a scene.
- A scene line's `StartedLine.handle()` is a handle of its own: it ends with the line's turn, or with the scene's outcome if the scene ends first. Cancelling it ends that line, and the scene carries on.

## Refusals

Besides the rules above, these throw `IllegalArgumentException`:
- a negative `pauseBefore` or reaction delay, or a `pause` under 1 tick;
- a waiting step with a blank name or a timeout under 1 tick;
- a scene with no turn, or with two waiting steps of the same name.

A file that breaks one of this chapter's rules is a problem as it loads (see [When a file is wrong](modder-guide-08-data-packs.md#when-a-file-is-wrong)).

Reactions and interruption settings may gain kinds, so code that asks their queries (`cutsIn()`, `isAside()`, `keepsGoing()` and the rest) in turn needs a fallback (see [Values that may grow](modder-guide-12-reference.md#values-that-may-grow)).

Previous: [Motion reference](modder-guide-04-motion-reference.md) · [Contents](modder-guide.md) · Next: [Conversations](modder-guide-06-conversations.md)
