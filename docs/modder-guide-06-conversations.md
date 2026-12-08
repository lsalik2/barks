# Conversations

A **conversation** is a branching talk with one player, walked moment by moment: Barks plays a moment's lines, shows its replies, waits for the player's pick, and goes on at the moment the reply leads to. A **scene** is different: speakers take turns, and players may watch and, at a waiting step, answer (see [Scenes](modder-guide-05-scenes.md)).

This chapter is for pack makers and mod makers. It builds a conversation as a data file, then in Java, and covers how replies work in conversations and scenes alike.

## A conversation file

A sensei greets a player who has come back for a test, with a student standing by. A conversation file goes in `data/<namespace>/barks/conversations/` (see [Where the files go](modder-guide-08-data-packs.md#where-the-files-go)). This is `data/mypack/barks/conversations/dojo.json`:

```json
{
  "start": "greet",
  "roles": {
    "sensei": { "tag": "dojo_sensei" },
    "student": { "type": "minecraft:villager", "tag": "dojo_student" }
  },
  "talking_distance": 12,
  "interruption": { "line": "cut_off", "say": { "text": "We will continue later." }, "then": "end" },
  "interrupt_when_hurt": true,
  "on_end": {
    "finished": "tag @s add dojo_done",
    "interrupted": [ "tag @s add dojo_interrupted", "function mypack:dojo/take_gear" ]
  },
  "moments": {
    "greet": {
      "lines": [ { "role": "sensei", "text": "You've returned. Ready for your test?" } ],
      "time_limit": { "ticks": 600, "go_to": "goodbye" },
      "replies": [
        { "id": "ready", "text": "I'm ready.", "go_to": "test", "run": "function mypack:dojo/give_gear" },
        { "id": "explain", "text": "What's the test?", "go_to": "explain" },
        { "id": "not_yet", "text": "Not yet.", "go_to": "goodbye" }
      ]
    },
    "test": {
      "lines": [ { "role": "sensei", "text": "Then begin. Show me what you've learned." } ],
      "run": "function mypack:dojo/start_test",
      "end": true
    },
    "explain": {
      "lines": [
        { "role": "sensei", "text": "Three strikes. No blocking." },
        { "role": "student", "text": "Heh", "reaction": "aside", "shape": "whisper" }
      ],
      "next": "greet"
    },
    "goodbye": {
      "lines": [ { "role": "sensei", "text": { "translate": "mypack.dojo.goodbye", "fallback": "Come back when you're ready." } } ],
      "end": true
    }
  }
}
```

- `start` names the first moment. It can also be a list of choices, picked by what Barks remembers of the player (see [Remembering in a conversation](modder-guide-07-triggers-and-memory.md#remembering-in-a-conversation)).
- `roles` names the speakers and what can play each one (see [Roles](modder-guide-08-data-packs.md#roles)). The role `player` is always the conversation's player.
- `moments` holds the moments by name (see [Moments](#moments)).
- `talking_distance` (default 10) is how close the player must stay to the nearest speaker (see [Walking away](#walking-away)).
- `search_distance` and `range` are as in a scene (see [A scene file](modder-guide-05-scenes.md#a-scene-file)), and `range` covers the replies too. `audience` is `"everyone"` (the default) or `"player"` (see [Who sees it, and interruptions](#who-sees-it-and-interruptions)).
- `interruption` and `interrupt_when_hurt` are as in a scene (see [Interruptions](modder-guide-05-scenes.md#interruptions)).
- `on_end` runs commands by how the conversation ended (see [Actions](#actions)).

`/bark talk mypack:dojo @p` starts it with a player (see [Starting and looking up files](modder-guide-08-data-packs.md#starting-and-looking-up-files)). So can a trigger, such as a right-click on the sensei (see [Triggers and memory](modder-guide-07-triggers-and-memory.md)), or a mod, by its id (see [Starting files from Java](modder-guide-08-data-packs.md#starting-files-from-java)).

### Who sees it, and interruptions

Like a scene, a conversation and its replies are seen by everyone in range of each line's speaker. Its own player always gets its lines and replies while within talking distance, even beyond a line's own range, such as a whisper's 8 blocks.

`"audience": "player"` (`perPlayer()` in Java) makes each start a private copy for its player, so a merchant can talk with several players at once. It follows a per-player scene's rules (see [Per player](modder-guide-05-scenes.md#per-player)). A reply in it with `by_anyone` is a problem, since its player picks every reply.

Interruptions work as in a scene (see [Interruptions](modder-guide-05-scenes.md#interruptions)). A line with `interrupt()` said to the NPC ends a shared conversation as `INTERRUPTED`, but leaves private copies be.

## Moments and replies

### Moments

Each moment has `lines`, written as a scene's lines are (see [A scene file](modder-guide-05-scenes.md#a-scene-file)), and then one ending:
- `replies`: the replies show once the lines are said;
- `next`: a moment that follows at once;
- `end: true`: the conversation ends. A moment with none of the three ends it too.

A line can be a `one_of` (see [One of several lines](modder-guide-05-scenes.md#one-of-several-lines)), and can have `checks`: a line whose checks don't hold is skipped (see [Remembering in a conversation](modder-guide-07-triggers-and-memory.md#remembering-in-a-conversation)). A moment can `run` commands as it begins (see [Actions](#actions)), set and clear marks with `set_marks` and `clear_marks` (see [Marks](modder-guide-07-triggers-and-memory.md#marks)), and take `hand_off` (see [Right-click](modder-guide-07-triggers-and-memory.md#right-click)).

A moment may have replies and no lines, when the player speaks first or to offer replies again, with `replies_under` naming the role they hang under.

### Replies

Small reply bubbles hang in a row under the NPC's bubble. The player aims the crosshair at one and hits it, as they'd hit a mob. The picked reply shades darker for everyone nearby, the others leave, and the talk carries on. Here, in a shortened dojo, three replies pop in under the sensei's question, and the one under the crosshair lights up:

<img src="images/replies-row.gif" width="400" alt="“Ready for your test?” types out over the villager in a bubble with a Sensei name tab, then “Ready.”, “What test?” and “Not yet.” pop in one after another in a row under it, and “What test?”, under the crosshair, lights up with a gold band.">

- A file's reply has an `id`, its `text`, and `go_to` a moment or `end: true`. A scene's reply has no `go_to` or `end` (see [Replies at a waiting step](modder-guide-05-scenes.md#replies-at-a-waiting-step)).
- Barks remembers a player's picks by the `id` (see [Memory](modder-guide-07-triggers-and-memory.md#memory)). Every reply needs one, and the ids in one set of replies must differ.
- Optionally a reply has `lines` said after it is picked, `run` (see [Actions](#actions)), the checks `predicate`, `condition` and `checks` (see [Checks](#checks)), `set_marks` and `clear_marks` (see [Marks](modder-guide-07-triggers-and-memory.md#marks)), `hand_off` (see [Right-click](modder-guide-07-triggers-and-memory.md#right-click)) and `by_anyone` (see [Who may pick](#who-may-pick)).
- The text takes the same tags as any line. A reply has no emotion, shape, voice or typing: it shows whole, with no sound.
- At most 64 replies show at once: the first 64 whose checks hold. Barks logs a warning for a set with more.

### Where replies hang

- Replies hang under the speaker of the last line before them that isn't an aside. `replies_under` in a file, or `BarkReplies.under(speaker)` in Java, names another speaker. Replies with no line before them must name one, and so must replies after a one-of whose lines have different speakers (see [One of several lines](modder-guide-05-scenes.md#one-of-several-lines)).
- They can't hang under a spot on a screen.
- They pop in from left to right once the asking line finishes typing. A row too wide wraps onto a second row.
- The asking bubble stays up while the replies wait, however long that is, and leaves after the pick as the next line arrives.
- Replies are smaller than a line's bubble, in the look of the line they hang under (see [Who wins](modder-guide-09-skins.md#who-wins)), with no tail and no name tab. Under reduced motion they appear and leave without moving.

### Who may pick

- In a conversation, a reply is the conversation's player's. `by_anyone` (`byAnyone()` in Java) opens it to any player who sees it, and `by(player)` in Java gives it to another player.
- In a scene's waiting step, a reply is open to anyone who sees it, unless `by(player)` gives it to one player.
- In a private copy, every reply is its player's.
- Spectators and dead players never pick.

Who sees the replies is who sees the asking line. Others nearby see the choices too, but a reply that isn't theirs never lights up for them. A player who comes into range while replies wait gets the asking bubble, already typed, and the replies.

### Aiming and hitting

- A reply is aimed at when the crosshair is on it and the player is within reach: about as far as they could hit the speaker, by their entity or block interaction range.
- Replies are drawn faded. One the player may pick lights up under the crosshair: it comes to full strength, and the band inside its outline turns gold.
- While the crosshair is on any reply, the attack key goes to the reply alone: it picks one the player may pick within reach, and otherwise does nothing. It never hurts the speaker or anything behind it, so never sets off `interruptWhenHurt`.
- A block in front of a reply within reach isn't mined: the reply takes the key. On a server whose `allowSeeThrough` is false, the block hides the reply instead (see [Configuration](modder-guide-12-reference.md#configuration)).

Here the player hits "What test?": it shades darker, the others leave, and the sensei answers:

<img src="images/replies-pick.gif" width="400" alt="The row of replies pops in under “Ready for your test?” and its Sensei name tab, the attack key picks “What test?” under the crosshair, which shades darker as the other two leave, and the answer, “Three strikes. No blocking.”, types out with the Sensei tab moved onto it.">

The server decides. A pick counts only if the replies are still showing, the player may pick the reply and is within reach of the speaker, and, in a conversation, the reply's checks still hold (see [Checks](#checks)). The first accepted pick wins: any other pick of the same replies, even in the same tick, picks nothing.

### Replies in chat

A player without Barks gets the replies in chat, one message per set (see [Players without Barks](modder-guide-12-reference.md#players-without-barks)).
- A reply the reader may pick is clickable. A click picks it as a hit does, but needs the player within the asking line's range instead of reach. A conversation's own player may click from anywhere within talking distance.
- A reply that belongs to someone else shows, but isn't clickable.
- A click after the replies closed answers "Those replies have closed.", and a click the server refuses, such as a dead player's, answers "That reply isn't yours to pick.".

### Picking replies in a client test

A mod's client game tests can list the replies a client shows with `BarkClientReplies.shown()`, in `net.slk.barks.api.client`, and pick one by its id with `BarkClientReplies.pick(id)`, as a player's hit would. Its Javadoc has the details.

## Actions

A reply, a moment and a conversation's ending can run commands. An action is a command, with or without its leading `/`, or a list of them run in order. A data pack function is the command `function mypack:dojo/start_test`.

- `run` on a reply runs as the pick is accepted, after its marks and before its own lines. A scene's reply takes `run` the same way.
- `run` on a moment runs as the moment begins, after its marks and before its first line.
- `on_end` runs when the conversation ends, by how it ended: `finished`, `interrupted`, `cancelled`, `speaker_gone` or `player_left` (see [Endings](#endings)). Each is an action, or `{ "run": ..., "set_marks": [...], "clear_marks": [...] }` (see [Marks](modder-guide-07-triggers-and-memory.md#marks)).

Commands run as a player, at their position, with a data pack function's permission, and their feedback is hidden. So `tag @s add dojo_done` tags the player, and a command that needs level 2 works for any player. A reply's commands run as the player who picked it, and a moment's and `on_end`'s as the conversation's player. A command that fails is logged with its file and field, and the commands after it still run. `on_end` commands are skipped if the player left the game.

A conversation that ends as it starts, as one started with its player beyond its talking distance does, runs its `on_end` inside that start. Until that start is over, a start by id of the same conversation for the same player is refused, so an `on_end` that starts it again can't loop.

## Checks

A reply can have checks, and shows only while all of them hold for the conversation's player:
- `predicate`: a Minecraft predicate, by id or written inline;
- `condition`: the id of a check a mod registered in Java (see [Checks from Java](modder-guide-07-triggers-and-memory.md#checks-from-java));
- `checks`: a list of trigger checks, the player's memory among them.

How each is written, and what happens when one is missing or fails, is in [Trigger checks](modder-guide-07-triggers-and-memory.md#trigger-checks). The example [`conversations/shrine.json`](examples/data/mypack/barks/conversations/shrine.json) uses predicates and a condition. It is also a per-player conversation whose other speakers are a block, a point and a screen spot. Its replies, shortened:

```json
"replies": [
  { "id": "belt", "text": "I wear the belt.", "predicate": "mypack:shrine/has_belt", "go_to": "blessing" },
  { "id": "rain", "text": "Is it raining?", "predicate": { "type": "minecraft:weather_check", "raining": true }, "go_to": "blessing" },
  { "id": "vip", "text": "Let me through.", "condition": "mypack:is_vip", "go_to": "blessing" },
  { "id": "leave", "text": "Leave.", "end": true }
]
```

- Checks are asked as the moment begins, and again when a reply is picked, always for the conversation's player, whoever picks.
- A reply whose checks no longer hold at the pick, such as "Pay 10 gold" after the gold is spent, can't be picked: nothing of it runs, and it disappears for everyone. A player who clicked it in chat is answered "That answer isn't open any more.".
- If every reply in a moment has a check, the moment needs a `time_limit`. When none of them shows, the moment's lines play and the conversation goes straight to the time limit's moment, as it does when the last reply left is withdrawn at its pick.

## Time limits, going back and endings

### Time limits

`time_limit` is `{ "ticks": n, "go_to": "moment" }`, for a moment with replies. When it runs out unpicked, the replies leave and the conversation goes to that moment, such as a "Well? Cat got your tongue?". Without one, a moment waits as long as the player stays nearby, except in a conversation a trigger started, which gives up after a minute without a pick and ends `CANCELLED` (see [A minute without an answer](modder-guide-07-triggers-and-memory.md#a-minute-without-an-answer)).

### Going back

`go_to` and `next` may lead to any moment, an earlier one included, and its lines play again: the dojo's `explain` leads back to `greet`, so the sensei asks again. To offer the replies again without repeating the question, lead to a moment with replies and no lines, as the Java dojo's `ask` does (see [The same in Java](#the-same-in-java)).

### Endings

A conversation ends in one of these outcomes. Its `on_end` runs by it (see [Actions](#actions)), and in Java `BarkConversationHandle.onFinish` gives it:

| Outcome | Why |
|---|---|
| `FINISHED` | It reached an end, and every line it started finished its turn. |
| `PLAYER_LEFT` | Its player walked away, left the game, died or changed dimension (see [Walking away](#walking-away)), or a right-click switched them to another NPC's conversation or scene (see [Switching](modder-guide-07-triggers-and-memory.md#switching)). |
| `CANCELLED` | `handle.cancel()`, `Barks.stop` or `/bark stop` on one of its speakers, or the server shutting down. For a conversation a trigger started, also a minute without a pick at a moment with no time limit. |
| `INTERRUPTED` | An interruption ended it (`"then": "end"`, `thenEnd()`), or a line with `interrupt()` was said to one of its speakers. |
| `SPEAKER_GONE` | One of its speakers is gone, by the rules a line's speaker is. |

- The ConversationEnded event hears every conversation's end, whoever started it (see [The ConversationEnded event](modder-guide-11-events.md#the-conversationended-event)).
- `BarkOutcome` may gain values in 1.x, so give a `switch` over it a default branch (see [Values that may grow](modder-guide-12-reference.md#values-that-may-grow)).

## Walking away and refusals

### Walking away

A conversation lasts while its player stays within talking distance of the nearest of its speakers in the world, whoever is talking. The default is 10 blocks, and `talking_distance` in a file, or `talkingDistance(blocks)` in Java, changes it. The player never counts as one of those speakers, even when they speak in it.

A player who walks or is teleported farther away, leaves the game, dies or changes dimension ends it as `PLAYER_LEFT`, even with replies showing or an NPC mid-line.

### Refusals

A start by id, from `/bark talk`, a trigger or a mod, is refused for a player already in a conversation (a right-click switches instead; see [Switching](modder-guide-07-triggers-and-memory.md#switching)), or when a role can't be filled (see [Roles](modder-guide-08-data-packs.md#roles)). `Barks.talk` with a conversation built in Java isn't refused for these (see [The same in Java](#the-same-in-java)).

These make a file a problem as it loads (see [When a file is wrong](modder-guide-08-data-packs.md#when-a-file-is-wrong)), and make `build()` throw `IllegalArgumentException`:
- no moments, or two moments with one name;
- a start, a next moment, a `go_to` or a time limit that names no moment;
- a reply that neither leads to a moment nor ends the conversation;
- a moment whose replies all have checks but which has no time limit;
- a loop of moments without lines that can run forever with nothing showing;
- a time limit with no replies, replies with no speaker to hang under (see [Where replies hang](#where-replies-hang)), and replies under a spot on a screen;
- a cut in, shout over, aside or at-same-time reaction on a moment's first line, or a reaction to its own speaker's line.

In Java, `build()` throws `IllegalStateException` for a per-player conversation with an audience (`to` or `audience`), or with a reply that has `by(...)` or `byAnyone()`.

A moment that nothing can reach is allowed, with a warning in the log.

## The same in Java

`BarkConversation.builder(start)` builds a conversation, naming the moment it starts at. A built one may be started any number of times, with any players. `Barks.talk` starts it at once, or as soon as its speakers are free of other scenes and conversations. A player who is already talking gets a second conversation, so check `Barks.conversationOf(player)` first when that matters (see [Finding a scene or conversation again](modder-guide-01-lines-and-speakers.md#finding-a-scene-or-conversation-again)).

The dojo in Java adds two moments: `ask`, which holds the replies alone, so going back to it doesn't repeat the greeting, and `silence`, where the time limit leads:

```java
static Bark line(String key) {
    return Bark.of(Component.translatable("chat.mymod.dojo." + key)).build();
}

BarkConversation dojo = BarkConversation.builder("greet")
        .moment(BarkMoment.builder("greet")
                .then(sensei, line("greet"))
                .next("ask")
                .build())
        .moment(BarkMoment.builder("ask")                       // no turns: only replies, under the sensei
                .replies(BarkReplies.of(
                                BarkReply.of("ready", Component.translatable("chat.mymod.dojo.ready")).goTo("test"),
                                BarkReply.of("what", Component.translatable("chat.mymod.dojo.what")).goTo("explain"),
                                BarkReply.of("notyet", Component.translatable("chat.mymod.dojo.notyet")).goTo("goodbye"))
                        .under(sensei))
                .timeLimit(600, "silence")
                .build())
        .moment(BarkMoment.builder("explain")
                .then(sensei, line("explain"))
                .then(BarkTurn.of(apprentice, line("heh")).reaction(BarkReaction.aside()))
                .next("ask")                                    // going back
                .build())
        .moment(BarkMoment.builder("test").then(sensei, line("test")).end().build())
        .moment(BarkMoment.builder("goodbye").then(sensei, line("goodbye")).end().build())
        .moment(BarkMoment.builder("silence").then(sensei, line("silence")).end().build())
        .talkingDistance(8)
        .build();

BarkConversationHandle talk = Barks.talk(dojo, player);
talk.onPick(pick -> MyDojo.record(pick.player(), pick.reply().id()));
talk.onFinish(outcome -> {
    if (outcome == BarkOutcome.PLAYER_LEFT) {
        MyDojo.walkedOut(player);
    }
});
```

- `BarkMoment.builder(name)` makes a moment. Its turns are scene turns, with all their options (`then(speaker, bark)` and `then(BarkTurn)`), and it has one ending: `replies(BarkReplies)`, `next(moment)` or `end()`, which is also what a moment with no ending does. `timeLimit(ticks, moment)` gives its replies a time limit.
- `BarkReply.of(id, text)` makes a reply. `goTo(moment)` or `end()` says where it leads, `then(turns)` gives it turns said after it is picked, `by(player)` and `byAnyone()` say who may pick it, and `showIf(Predicate<ServerPlayer>)` gives it a check, such as `.showIf(MyDojo::hasBlackBelt)`. A check that throws counts as failing.
- `BarkReplies.of(reply, ...)` hangs the replies as [Where replies hang](#where-replies-hang) says, and `under(speaker)` names another speaker, an `Entity` or a `BarkSpeaker`.
- `to(players)`, `audience(uuids)`, `range(blocks)`, `interruption(BarkInterruption)` and `interruptWhenHurt()` work as on a scene, and the conversation's own player always sees it. `perPlayer()` makes each `Barks.talk` a private copy for its player (see [Who sees it, and interruptions](#who-sees-it-and-interruptions)).
- `id(Identifier)` gives the conversation an id, so Barks remembers its picks and its finish (see [Memory](modder-guide-07-triggers-and-memory.md#memory)).

Their Javadoc has the details.

### The pick callback

`onPick(Consumer<BarkPick>)`, on a conversation's handle or a scene's, runs on the server thread when a pick is accepted, before the picked reply's own turns. A `BarkPick` gives the `step()` (the moment's or waiting step's name), the `reply()`, the `player()` who picked it, the `source()` id of the conversation or scene, if it has one, and the `speaker()` the replies hung under.

The Pick event hears every pick, after these callbacks (see [The Pick event](modder-guide-11-events.md#the-pick-event)).

In a conversation, the callback can't add turns: a reply's turns are fixed when the conversation is built. To echo a reply over the picker's head, give the reply a turn with the player as its speaker, in a conversation built for that player.

In a scene, `scene.continueFrom(pick.step(), turns)` inside the callback adds turns. They play first, then the picked reply's own turns, then the turns after the step. That is how a mod echoes an open reply over its picker's head:

```java
scene.onPick(pick -> {
    Bark echo = Bark.of(pick.reply().text()).build();
    scene.continueFrom(pick.step(), List.of(BarkTurn.of(pick.player(), echo)));
});
```

Barks doesn't repeat a pick over the picker's head by itself: the shaded reply is already their answer on screen.

## The handle

`Barks.talk` returns a `BarkConversationHandle`, which may be used from any thread:
- `onPick(Consumer<BarkPick>)`: see [The pick callback](#the-pick-callback).
- `onFinish(Consumer<BarkOutcome>)`, `outcome()` and `isDone()`: see [Endings](#endings).
- `moment()`: the moment it is in now, or empty before it starts and once it has ended.
- `player()`, `id()`, `speakers()` and `roles()`: its player's UUID, and what it is and who is in it (see [Finding a scene or conversation again](modder-guide-01-lines-and-speakers.md#finding-a-scene-or-conversation-again)).
- `perPlayer()`: true for a player's private copy.
- `interrupt()`, `interrupt(BarkInterruption)` and `cancel()`. `cancel()` ends it as `CANCELLED`, or takes it out of the queue while it waits for busy speakers.

A conversation plays as a scene, so `Barks.sceneOf` and the line events' `scene()` give a scene handle for it, whose `continueFrom` always returns false.

Previous: [Scenes](modder-guide-05-scenes.md) · [Contents](modder-guide.md) · Next: [Triggers and memory](modder-guide-07-triggers-and-memory.md)
