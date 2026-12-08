# Events

This chapter is for mod makers. Four events in `BarkEvents` let your mod change or cancel a line before it is queued, hear when a line starts, hear every pick of a reply, and hear every conversation's end, however each was started.

## Listeners

Register listeners from your mod initializer. Each `register` method returns a `BarkEvents.Registration`. Keep it to remove the listener later:

```java
BarkEvents.Registration registration = BarkEvents.registerStarted(line -> { /* ... */ });
registration.unregister(); // later, when you no longer want the events
```

- After `unregister()` returns, the listener gets no event that starts firing later. An event already firing, the one that called `unregister()` included, may still reach it. A listener may unregister itself from inside its own event.
- If you registered the same listener twice, only that one registration goes. Calling `unregister()` again does nothing. It may be called from any thread.
- Listeners run on the server thread, in registration order.
- A listener that throws an `Exception`, a checked one thrown undeclared included, or an `Error`, such as a `LinkageError` (as a call into a missing soft dependency throws) or an `AssertionError`, is logged at ERROR with the listener's class, and the other listeners still run. Only a `VirtualMachineError`, such as running out of memory or a stack overflow, isn't caught.
- Registering `null` throws `NullPointerException`.

## The BeforeSay event

`BarkEvents.registerBeforeSay` listeners run before a line is queued. Each gets the speaker, of any kind, and the bark as the earlier listeners left it. It returns the bark to continue with, the same one or one changed with `toBuilder()`, or `null` to cancel the line. A listener that throws is skipped: the next one gets the bark it was given.

A word filter, for moderation, rewrites the text with `text(...)` and keeps every other option:

```java
BarkEvents.registerBeforeSay((speaker, bark) -> {
    String line = bark.text().getString();
    if (!line.contains("darn")) {
        return bark;
    }
    return bark.toBuilder().text(Component.literal(line.replace("darn", "****"))).build();
});
```

`getString()` is the server's own translation of the line, so a rewritten line is no longer translated for each player, and it loses its styling. The server times the new text, and every player gets it, in a bubble or in chat.

In a scene, a line's `BeforeSay` fires when its turn comes, and returning `null` skips that turn. A listener's changes to a scene line's audience, range or `interrupt()` are undone, with one warning in the log per listener class; its other changes stay. `BarkEvents.BeforeSay.scene()` tells a listener which scene the line is for (see [Events](modder-guide-05-scenes.md#events) in Scenes).

## The Started event

`BeforeSay` runs as a line is queued, so it also sees lines that are later dropped or interrupted. `BarkEvents.registerStarted` listeners hear only the lines that really start. It fires once per line, right after its bubbles and chat lines have been sent. All listeners get the same `StartedLine`:

| Method | What |
|---|---|
| `speaker()` | The `BarkSpeaker` saying the line. |
| `bark()` | The bark as it starts, after the `BeforeSay` listeners changed it. |
| `handle()` | The same `BarkHandle` that `say` or `sayAll` returned for this line. |
| `scene()` | The `BarkSceneHandle` of the scene the line is a turn of, the very object `Barks.play` returned, or empty for a line that isn't in a scene. |
| `bubbleViewers()` | The players sent the bubble. |
| `chatViewers()` | The players sent the line in chat instead: those without Barks or whose Barks can't show the line, and those too far off to have the speaker loaded (see [Players without Barks](modder-guide-12-reference.md#players-without-barks)). |

Both lists are immutable. Either may be empty, as when nobody is in range: the line still starts, and the event still fires.

It doesn't fire for a line that never starts: one cancelled, or dropped by an interrupt, while still queued; an empty or blank line, which finishes at once; one a `BeforeSay` listener cancelled; one said to a speaker that is gone; or one said while the server is shutting down, which is `CANCELLED` at once. A line already queued can still start and fire during shutdown, as when a mod cancels the line before it. Each line of a `sayAll` fires when that line starts, not when the sequence is queued.

Order:
- No mod code runs between a line's start and its event, so a listener gets a line's event before the line ends, and gets events in the order lines start.
- That holds for each listener only while no earlier-registered listener ends that line or starts another one. Such a call delivers the next line's event to every listener at once, so a later listener may get this line's event after the line has ended, its handle already done, and after a later line's event.
- When a line starts because another ended at once (an interrupt, or a playing line cancelled with more queued), the ended line's `onFinish` callbacks run after the listeners return.

A listener may say, stop or cancel lines, on the same speaker too. A line said to the same speaker is queued behind the one that started, and fires when it starts in turn. `line.handle().cancel()` ends the started line as `CANCELLED` at once; the speaker's next queued line then starts, and its event fires before `cancel()` returns.

So a listener that always interrupts or replaces lines overflows the stack, as each new line starts and fires inside the call that said it. That happens on one speaker, when each start says an interrupting line; across speakers, when A's start makes B interrupt and B's start makes A interrupt; and when a listener cancels each started line and says it again. The `StackOverflowError` isn't caught, the handles of the lines interrupted on the way stay pending, and the server most likely crashes. Guard such a listener, by marker text or a flag of your own.

A quest that ticks a counter once the innkeeper has finished greeting a player. It keeps the players' UUIDs, not the `ServerPlayer` objects, as a player may leave or respawn (a new object) before the greeting ends:

```java
BarkEvents.registerStarted(line -> {
    if (!(line.bark().text().getContents() instanceof TranslatableContents text)
            || !text.getKey().equals("chat.mymod.innkeeper.greeting")) {
        return;
    }
    MinecraftServer server = line.speaker().level().orElseThrow().getServer();
    // Everyone sent the greeting: as a bubble, or in chat.
    List<UUID> greeted = Stream.concat(line.bubbleViewers().stream(), line.chatViewers().stream())
            .map(ServerPlayer::getUUID)
            .toList();
    line.handle().onFinish(outcome -> {
        if (outcome == BarkOutcome.FINISHED) { // not cut off by an interrupt, a cancel or the innkeeper leaving
            for (UUID id : greeted) {
                ServerPlayer player = server.getPlayerList().getPlayer(id); // null if they left
                if (player != null) {
                    MyQuests.tick(player, "mymod:meet_the_innkeeper");
                }
            }
        }
    });
});
```

## The Pick event

`BarkEvents.registerPicked` hears every pick a player makes, in any conversation or scene: from a data file or built in Java, started by a trigger, a command or a mod. So a mod that counts or logs picks needs no `onPick` on each handle. This one ticks a quest when a player shows the shrine keeper their belt:

```java
Identifier shrine = Identifier.fromNamespaceAndPath("mypack", "shrine");
BarkEvents.registerPicked(pick -> {
    if (pick.source().filter(shrine::equals).isPresent() && pick.reply().id().equals("belt")) {
        MyQuests.tick(pick.player(), "mymod:showed_the_belt");
    }
});
```

All listeners get the same `BarkPick`:

| Method | What |
|---|---|
| `step()` | The waiting step's name in a scene, or the moment's name in a conversation. |
| `reply()` | The reply picked. |
| `player()` | The player who picked it. |
| `source()` | The conversation's or scene's id: a data file's, however it was started, or a Java conversation's `BarkConversation.Builder.id`. Empty for a scene built in Java and a conversation built without an id. |
| `speaker()` | The `BarkSpeaker` the replies hung under. |

When it fires:
- Once for each pick the server accepts, after the handle's `onPick` callbacks, so a listener sees what they did. A file reply's `run`, `set_marks` and `clear_marks`, and the memory of the pick, are among them.
- Before the conversation or scene goes on with the reply, and even when a callback has ended it. On the tick the server stops, the callbacks may be dropped, as every handle's are during shutdown, and the event still fires.
- A reply's `hand_off` stays a right-click's, and listening changes nothing about it.

`BarkPick.of(step, reply, player, source, speaker)` makes a pick, for your own tests of your listeners; `source` may be null.

## The ConversationEnded event

`BarkEvents.registerConversationEnded` hears every conversation's end, however it was started: from a data file or built in Java, by a trigger, `/bark talk` or a mod, shared or a player's private copy. So a mod that follows conversations needs no `onFinish` on each handle. A plain scene doesn't fire it.

All listeners get the same `EndedConversation`. Only Barks makes one, and it may gain getters later. It has:
- `conversation()`: the very `BarkConversationHandle` the start gave, from `Barks.talk` or a start by id, and the one `Barks.conversationOf` gave while it played. It still answers `id()`, `player()`, `speakers()`, `roles()` and `perPlayer()` (see [Finding a scene or conversation again](modder-guide-01-lines-and-speakers.md#finding-a-scene-or-conversation-again)).
- `outcome()`: how it ended, as the handle's `outcome()` says: `FINISHED`, `INTERRUPTED`, `CANCELLED`, `SPEAKER_GONE` or `PLAYER_LEFT` (see [Endings](modder-guide-06-conversations.md#endings)).

When it fires:
- Once for each conversation that ends, whichever way it ends, and never twice for one.
- After the handle's `onFinish` callbacks, so a listener sees what they did. A file's `on_end` and the memory of a finish are among them.
- By then the conversation is no longer its player's or its speakers'. `Barks.conversationOf`, `Barks.sceneOf`, `Barks.scenesOf` and `Barks.isSpeaking` don't count it, and its NPCs aren't busy because of it. So a listener can start the player's next conversation, with the same NPC too, by id or built in Java. The one exception: when a data file's conversation ends as it starts, the event fires inside that start, and until the start is over, a start by id of the same conversation for the same player is refused (see [Actions](modder-guide-06-conversations.md#actions)).
- A start that is refused gives no handle, and fires nothing. A conversation that ends as it starts, because its speaker is already gone or its player already too far away, still fires: started on the server thread, it fires before the call that started it returns, so before the caller has its handle.
- A conversation started on the client, or with no server running, comes back `CANCELLED` at once and fires nothing. During shutdown the event is dropped, as every handle's `onFinish` callbacks are: a conversation that ends then, one started then, and those the stopping server ends fire nothing.

A quest that opens its own conversation as soon as the smith's has finished, with the same player and the same smith:

```java
Identifier smithTalk = Identifier.fromNamespaceAndPath("mypack", "smith");
Identifier lostHammer = Identifier.fromNamespaceAndPath("mymod", "lost_hammer");
BarkEvents.registerConversationEnded(event -> {
    BarkConversationHandle conversation = event.conversation();
    if (event.outcome() != BarkOutcome.FINISHED || !conversation.id().equals(Optional.of(smithTalk))) {
        return; // only after the smith's own talk, so never after the quest's
    }
    BarkSpeaker smith = conversation.roles().get("smith");
    ServerPlayer player = smith.level().orElseThrow().getServer().getPlayerList().getPlayer(conversation.player());
    if (player != null && MyQuests.canStart(player, lostHammer)) {
        Barks.talk(lostHammer, player, Map.of("smith", smith));
    }
});
```

Check the conversation's `id()` first, as this one does. A listener that starts a conversation after every end can loop: when the new conversation ends as it starts, as one whose speaker is gone does, its event fires inside that start, and the listener starts another. Each start nests inside the last, until the stack overflows.

Previous: [Custom effects](modder-guide-10-custom-effects.md) · [Contents](modder-guide.md) · Next: [Reference](modder-guide-12-reference.md)
