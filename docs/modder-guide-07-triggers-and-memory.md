# Triggers and memory

This chapter is for pack makers and mod makers who want NPCs to start talking on their own and to remember each player. It covers trigger files and what sets them off, every check a file or a mod can use, memory and marks, quest events, the trigger commands, and the same things in Java.

## A trigger file

A trigger is a data file that says what plays and when: a player right-clicks a villager, walks up to it or into a place, an NPC is hurt, night falls, a quest ends. Triggers and memory run on the server (players without Barks get a conversation's replies in chat; see [Players without Barks](modder-guide-12-reference.md#players-without-barks)).

Trigger files go in `triggers/`: `data/mypack/barks/triggers/smith_talk.json` is the trigger `mypack:smith_talk`. The files this chapter names by path are in [docs/examples/data/mypack/barks](examples/data/mypack/barks). This one makes a right-click on a villager tagged `smith` start a conversation with the player who clicked:

```json
{
  "on": "right_click",
  "who": { "type": "minecraft:villager", "tag": "smith" },
  "conversation": "mypack:smith",
  "role": "smith"
}
```

- `on` is the event that sets it off, `right_click` by default (see [What sets a trigger off](#what-sets-a-trigger-off)).
- `who` is the NPCs it is about: a `tag`, a `type` or both, matched as a role is (see [Roles](modder-guide-08-data-packs.md#roles)). It never matches a player.
- What plays is exactly one of `conversation` or `scene`, a file's id, or `lines`, a list of lines.
- `role` is the role the NPC plays in the conversation or scene. It can be left out when the file has exactly one role that matches entities, as the smith's conversation has.
- Without `who`, the role's match stands in: `{ "conversation": "mypack:dojo", "role": "sensei" }` is a right-click on any entity tagged `dojo_sensei`.
- The other roles fill as it starts, nearest the player, as `/bark talk` fills them.

A trigger file with a mistake, or one that names a conversation, scene or role that doesn't exist, is reported and skipped, and the rest load (see [When a file is wrong](modder-guide-08-data-packs.md#when-a-file-is-wrong)).

A pack switches off a trigger, from a mod's file or from Java, with a file of the same id that holds `{ "enabled": false }` (see [Overrides](modder-guide-08-data-packs.md#overrides)).

The smith's conversation, `conversations/smith.json`:

```json
{
  "start": [ { "moment": "again", "checks": [ { "met": true } ] }, "greet" ],
  "roles": { "smith": { "type": "minecraft:villager", "tag": "smith" } },
  "moments": {
    "greet": { "lines": [ { "role": "smith", "text": "Hello, stranger." } ], "next": "offer" },
    "again": { "lines": [ { "role": "smith", "text": "Back again?" } ], "next": "offer" },
    "offer": {
      "replies_under": "smith",
      "time_limit": { "ticks": 1200, "go_to": "goodbye" },
      "replies": [
        { "id": "wares", "text": "Show me your wares", "hand_off": true, "end": true },
        { "id": "help", "text": "Need a hand at the forge?", "set_marks": [ { "mark": "mypack:helped_smith", "shared": true } ], "go_to": "thanks" },
        { "id": "bye", "text": "Just passing through.", "end": true }
      ]
    },
    "thanks": { "lines": [ { "role": "smith", "text": "Much obliged. I won't forget it." } ], "end": true },
    "goodbye": { "lines": [ { "role": "smith", "text": "Another time, then." } ], "end": true }
  }
}
```

- The first right-click on a smith starts at `greet`. After that the smith has met the player, so the next click starts at `again` (see [Remembering in a conversation](#remembering-in-a-conversation)).
- "Show me your wares" ends the conversation, then opens the smith's trading screen (see [Sneaking and hand-off](#sneaking-and-hand-off)).
- "Need a hand at the forge?" sets the mark `mypack:helped_smith` in the player's shared memory, which every NPC's files can check (see [Marks](#marks)).
- If the player picks nothing for a minute, the `time_limit` goes to `goodbye` (see [A minute without an answer](#a-minute-without-an-answer)).

A trigger can play lines instead. They are written as a scene's lines are (see [A scene file](modder-guide-05-scenes.md#a-scene-file)), without `role`, `pause_before` or `reaction`, and they can have `checks` (see [Trigger checks](#trigger-checks)). Each time the trigger fires, the NPC says one of the lines whose checks hold, picked at random. `triggers/guard_hurt.json` makes a guard complain when something hurts it:

```json
{
  "on": "hurt",
  "who": { "type": "minecraft:villager", "tag": "guard" },
  "lines": [ { "text": "Hey! Watch it!", "duration": 60 } ]
}
```

## What sets a trigger off

| `on` | It fires as | It has a player | Its NPC |
|---|---|---|---|
| `right_click` | a player right-clicks an NPC that matches `who` | always | the NPC clicked |
| `near` | an NPC that matches `who` comes within `distance` of a player | always | that NPC |
| `place` | a player's feet go from outside its `place` to inside | always | with `who`, the nearest free match; else none |
| `hurt` | an NPC that matches `who` is hurt | when a player dealt the blow | the NPC hurt |
| `death` | an NPC that matches `who` dies | when a player dealt the blow | the NPC, from where it died |
| `idle` | every so often, while a player is within `distance` | never | each NPC that matches `who` |
| `nightfall`, `daybreak` | it turns dark or light outside, in a level | never | the nearest free match to each player there |
| `rain_starts`, `rain_stops` | it starts or stops raining, in a level | never | the nearest free match to each player there |
| `advancement` | a player earns its `advancement` | always | with `who`, the nearest free match; else none |
| `event` | `/bark fire` or a mod fires its `event` for a player | always | the NPC named, or with `who` the nearest free match |

The nearest free match is the nearest NPC that matches `who` within the trigger's `distance` of the player, that isn't busy (see [Which trigger fires](#which-trigger-fires)) and that no shared scene or conversation holds. With none, nothing plays.

- `distance` is in blocks: 5 for `near` and 16 for the rest, at most 128. It is how near a player `idle` chatters, and how far the others look for their NPC. `right_click`, `hurt` and `death` don't use it.
- `near` fires again for an NPC and player only after the player has gone a little beyond `distance` and come back. Each NPC fires on its own, so a `near` greeting on every villager of a market has several greet at once. For one greeting from all of them, add `"shared": true` and a `wait` (see [Once, wait and shared](#once-wait-and-shared)).
- `near`, `place` and `advancement` fire on a change. A player who joins, respawns or changes dimension already inside a place or next to an NPC sets nothing off until they leave and come back. An arrival counts even when nothing could play, so the trigger doesn't fire later while the player stays.
- `place` is required for a `place` trigger: a Minecraft location predicate, written as advancements write one, tested at the player's feet. Its keys are `position`, `dimension`, `biomes`, `structures`, `light`, `block`, `fluid`, `smokey` and `can_see_sky`, and every key given must hold.
- A `place` trigger with neither `who` nor `role` has no NPC. Its lines need a `speaker`, and a conversation or scene it plays fills all its roles nearest the player.
- `speaker`, for a `place` or `event` trigger with no `who`, is `"player"` for the player's own thoughts, or `{ "block": [x, y, z] }`, `{ "point": [x, y, z] }` or `{ "screen": [x, y] }` in the player's level.
- `death` plays only lines, said from where the NPC died. A killing blow fires `death`, not `hurt`.
- A `hurt` or `death` trigger has a player only when a player struck the blow, or shot what struck it. With none, its checks don't hold.
- `idle` needs `every`, a time (see [Times](#times)). Each matching NPC speaks at random times, once every `every` on average, so a village doesn't speak in unison.
- For the world's events, `nightfall`, `daybreak`, `rain_starts` and `rain_stops`, each player in the level brings on one remark from the nearest free match.
- `advancement` needs `advancement`, an id like `minecraft:story/mine_diamond`, and its lines need `who`. `event` needs `event`, an id like `mypack:quest_done` (see [Quest events](#quest-events)).
- `idle` and the world's events never have a player. They can't have `checks`, on the trigger or its lines, or `once`, and can't play a conversation or a scene for one player (`"audience": "player"`). A file that tries is a problem.

`triggers/ruins.json` has a narrator speak as a player climbs into the ruins:

```json
{
  "on": "place",
  "place": { "position": { "y": { "min": 100, "max": 110 } } },
  "speaker": { "screen": [0.5, 0.2] },
  "lines": [ { "text": "The old ruins. Something stirs below." } ]
}
```

Its place is the band between heights 100 and 110, at any x and z, and the line shows near the top of the screen of the player who came in, for them alone. A box gives a range on each of `x`, `y` and `z`.

`triggers/villager_chatter.json` is idle chatter. It speaks every five seconds so you can see it work; a village sounds better at a minute or more (`"1m"`):

```json
{
  "on": "idle",
  "who": { "type": "minecraft:villager", "tag": "chatty" },
  "every": "5s",
  "lines": [
    { "text": "Fine weather for the crops." },
    { "text": "Have you seen my hoe anywhere?" },
    { "text": "The bell needs polishing again." }
  ]
}
```

### Times

A `wait` or an `every` is a number and a unit: `t` for ticks, `s` for seconds (20 ticks), `m` for minutes (1200 ticks) or `d` for Minecraft days (24000 ticks), such as `"30s"`, `"5m"` or `"1.5d"`. It counts game time, which stands still while the server is off, so a one-day wait is a day of play.

## Which trigger fires

Several triggers can match one event. In the examples a smith has three right-click triggers: `smith_talk`, `quest_thanks` (see [Quest events](#quest-events)) and the dragon slayer's greeting (see [Trigger checks](#trigger-checks)). They are tried in this order:
1. `priority`, high first. It is 0 unless the file says.
2. How closely `who` names the NPC: a type and a tag first, then one of them, then neither. A role's match standing in for `who` counts the same way.
3. The number of checks, more first. A `not` counts as one.
4. The id.

The first that may fire and starts what it plays wins. A trigger may not fire when its checks don't hold, its `once` is used, its `wait` hasn't passed, or, for a right-click, the player is sneaking and it has `sneak_skips` (see [Sneaking and hand-off](#sneaking-and-hand-off)). Then the next one gets its chance. So a smith tries the dragon slayer's greeting (priority 1), then `quest_thanks` (a type, a tag and a check), then `smith_talk`.

- **A refused start.** A start can still be refused, such as for a role that no free entity nearby can play, or a player already in a conversation (see [Refusals](modder-guide-06-conversations.md#refusals)). The next trigger then gets its chance, and the reason is logged once for each trigger. For a right-click, a player who is already talking is switched instead (see [Switching](#switching)).
- **A busy NPC.** An NPC that a shared scene or conversation holds skips every trigger except one for one player (`"audience": "player"`), which starts that player's private copy beside the shared one. An NPC also skips every trigger fired for a player it has a private copy with.
- **Death.** A `death` trigger is never skipped, so an NPC killed in the middle of a conversation still says its last words.
- **A speaking NPC.** A trigger's line replaces what the NPC is saying, except a line of the same trigger, which is left to finish: a guard standing in fire says "Hey! Watch it!" once, not on every tick of the burn. Idle chatter and the world's events skip a speaking NPC instead.

### Once, wait and shared

- `"once": true` fires the trigger once for each NPC and player: each smith greets a dragon slayer once.
- `"wait": "1d"` keeps it from firing again for that NPC and player until a Minecraft day of play has passed.
- `"shared": true` counts both per player instead, across every NPC: with `once` and `shared`, only the first smith a player visits greets them.
- Both are used up as what the trigger plays starts, not when the start is refused.
- They are kept in the NPC's memory of the player or, for a `shared` trigger or one with no NPC, the shared memory, so they last through restarts. Clearing that memory resets them (see [The trigger commands](#the-trigger-commands)).
- With no player, as for chatter, the world's events and a hurt no player dealt, they last only until the NPC is gone or the server stops.

## Right-click

A right-click on an NPC tries the NPC's `right_click` triggers first. One that plays something takes the click, so a villager doesn't open its trading. When none can play, the click does exactly what it does without Barks. A Fabric fake player's click, such as an automation mod's, never sets off a trigger, and its blow counts as one no player dealt.

A trigger that steps aside for a click, because it may not fire now or none of its lines' checks hold, says why in the server log, and `/bark triggers <npc>` shows why as well (see [The trigger commands](#the-trigger-commands)):

```
Barks trigger mypack:quest_thanks stepped aside for Steve's right-click on Brann: its checks don't hold (logged once for each reason, until the data reloads)
```

### Sneaking and hand-off

- **Sneaking:** a sneaking right-click passes by every trigger unless its file says `"sneak_skips": false`, which only a `right_click` trigger can say. So a player can always get to a chatty merchant's trading, even in the middle of a conversation. A conversation that has to happen turns it off.
- **Hand-off:** `"hand_off": true` lets the click go on to its usual action after all. On a trigger that plays lines, it goes on at once, so a merchant can say "Welcome!" and open trading. On a trigger that plays a conversation or scene, or on a reply or a moment in that conversation, the usual action comes when it ends finished, as with the smith's "Show me your wares", if the player is still close enough to click the NPC. In a conversation that no right-click started, `hand_off` does nothing.

### While it plays

A shared conversation or scene that a trigger started holds its NPC until it ends. Every player's plain right-click on that NPC is taken, so nothing restarts it and no trading screen opens in the middle of it. A private copy that a trigger started holds the NPC the same way, for its player alone.

- A sneaking right-click still goes to the NPC's usual action, and the conversation or scene goes on behind it, unless a `right_click` trigger with `"sneak_skips": false` started it.
- A conversation or scene that `/bark talk`, `/bark play` or Java started holds no click. The NPC's triggers are skipped because it is busy, and the click does its usual thing. It has no one-minute limit.

### A minute without an answer

A conversation or scene that a trigger started never waits more than a minute for an answer. At a moment with replies and no `time_limit`, or a scene's waiting step with replies and no `timeout`, it ends after 60 seconds with none picked. It ends cancelled, not finished: no finish is recorded, a conversation's `on_end` runs its `cancelled`, and there is no hand-off.

A file's own `time_limit` or `timeout` is kept as written, shorter or longer, and is the way to end with a farewell, as the smith's `goodbye` does.

### Switching

A right-click switches the player to the clicked NPC's conversation or scene when the player's own conversation, or a private copy of theirs that holds one of its speakers, is all that keeps it from starting, whoever started the old one.

- The old conversation or copy ends as `PLAYER_LEFT`, as walking away ends one: its `on_end` runs its `player_left`, and the ConversationEnded event fires. Then the clicked NPC's conversation or scene starts.
- Every other reason the start could be refused is decided first, such as the trigger's checks or a role no free entity can play. While one of them refuses it, nothing of the player's ends.
- Only what is in the way ends. A scene that needs none of the conversation's speakers plays beside it.
- Only `right_click` triggers switch. Any other trigger's start, such as `near` or `event`, is still refused for a player in a conversation.

## Memory

Memory lets an NPC remember each player, so a first meeting can differ from the next, and a finished quest can change what an NPC says. Barks keeps two memories of each player:
- **An NPC's own:** kept on the NPC and saved with it. It goes when the NPC dies, despawns or turns into another mob, as a villager struck by lightning does. The smith you helped knows; the next smith doesn't.
- **The shared memory:** kept on the player, through death, so every NPC whose file checks it with `"shared": true` knows.

Only an entity has a memory of its own: a block, a point, a screen spot or a player speaking uses the shared memory. Both memories last through `/reload`.

What Barks records on its own:
- **Meetings:** as any conversation starts, whatever started it, each NPC in it has met the conversation's player, even if the player walks off in the middle of the greeting. A scene records no meeting.
- **Picks:** each reply picked, in the shared memory of the player who picked it and in each NPC's memory of them. A reply picked stays picked. For "changed their mind", set and clear a mark from the replies instead.
- **Finishes:** a conversation that reaches an end, in the player's shared memory and in each NPC's memory of them. Walking away, being stopped or being interrupted doesn't count.
- **Firings** of triggers with `once` or a `wait` (see [Once, wait and shared](#once-wait-and-shared)).

Picks and finishes are remembered under the conversation's or scene's id. A conversation built in Java needs an id for them to be remembered (see [Memory in Java](#memory-in-java)).

### Marks

A mark is a named deed, such as `mypack:helped_smith`, set or not in each memory.

A file sets and clears marks with `set_marks` and `clear_marks`, each a list:
- on a reply, as it is picked, in the memory of the player who picked it;
- on a moment, as it begins, before its lines' checks are asked;
- on a conversation's `on_end`, written as an object, `{ "run": ..., "set_marks": [...], "clear_marks": [...] }`, each key optional, in place of a plain action;
- on a scene's reply, as on a conversation's.

A mark in the list is an id, for this NPC's memory, or an object saying whose: `{ "mark": "mypack:helped_smith", "shared": true }` for the shared memory, or `{ "mark": "mypack:paid", "role": "smith" }` for the NPC playing that role (see [Whose memory a check reads](#whose-memory-a-check-reads)). The marks are cleared first and then set, so a mark in both lists ends up set, and the `run` commands come after. This ending records every finished visit in the player's shared memory:

```json
"on_end": {
  "finished": { "set_marks": [ { "mark": "mypack:visited_smith", "shared": true } ], "run": "tag @s add visited_smith" },
  "player_left": "tag @s add walked_off"
}
```

A command sets and clears marks too (see [Quest events](#quest-events)), and so does a mod (see [Memory in Java](#memory-in-java)).

## Trigger checks

These are all the checks a file can use. They go on a trigger, on a trigger's lines, on a conversation's `start`, on a moment's lines and on replies (see [Remembering in a conversation](#remembering-in-a-conversation)). Every check in a list must hold. A check is an object with one key naming its kind:

| Check | It holds when |
|---|---|
| `{ "predicate": ... }` | a Minecraft predicate holds for the player, by id or written inline |
| `{ "condition": "mymod:has_quest" }` | a check a mod registered in Java holds (see [Checks from Java](#checks-from-java)) |
| `{ "holding": "minecraft:iron_sword" }` | the player holds the item in their main hand; `"#minecraft:swords"` names an item tag |
| `{ "met": true }` | this NPC has talked with the player; `false` when it hasn't |
| `{ "finished": "mypack:smith" }` | the player reached an end of the conversation |
| `{ "picked": { "conversation": "mypack:smith", "moment": "offer", "reply": "help" } }` | the player ever picked the reply, named by its `id`; `{ "scene": ..., "step": ..., "reply": ... }` names a scene's waiting step |
| `{ "mark": "mypack:helped_smith" }` | the mark is set |
| `{ "not": <check> }` | the check inside doesn't hold |

- A predicate is named by id (`"mypack:shrine/has_belt"` is `data/mypack/predicate/shrine/has_belt.json`) or written inline, such as `{ "type": "minecraft:weather_check", "raining": true }`. It is evaluated as `/execute if predicate` evaluates one, with the player as `this`, at their position.
- An inline predicate is checked as the data loads, and a broken one makes the file a problem. A predicate or condition named by id that nothing holds is reported then too, but the file still loads, as either can be added later. The check doesn't hold while it is missing.
- A check that fails with an error doesn't hold, and the log says so.
- `met`, `finished`, `picked` and `mark` read this NPC's memory unless they say whose (see [Whose memory a check reads](#whose-memory-a-check-reads)).
- For "either", write two triggers, or use a predicate with Minecraft's `minecraft:any_of`.

A reply also takes `predicate` and `condition` as keys of its own, beside `checks` (see [Checks](modder-guide-06-conversations.md#checks)).

A predicate checks what Barks doesn't remember: advancements, statistics, scores and what a player carries. This trigger (not among the examples) greets a player who has killed the Ender Dragon, the first time they visit each smith:

```json
{
  "on": "right_click",
  "who": { "type": "minecraft:villager", "tag": "smith" },
  "priority": 1,
  "once": true,
  "checks": [ { "predicate": {
    "type": "minecraft:entity_properties",
    "entity": "this",
    "predicate": { "minecraft:type_specific/player": { "advancements": { "minecraft:end/kill_dragon": true } } }
  } } ],
  "lines": [ { "text": "The dragon slayer, in my forge! It's an honour." } ]
}
```

Its `priority` puts it before the smith's other right-click triggers, and `once` makes it one greeting for each smith: after it, a click goes on to them as before.

For an item anywhere in the hotbar or the inventory, use the `minecraft:slots` entity predicate, as in `"predicate": { "minecraft:slots": { "container.*": { "items": "minecraft:diamond" } } }`. `container.*` is the hotbar and the 27 slots above it, not the armour or the off hand.

### Whose memory a check reads

A memory check reads:
- the player's shared memory with `"shared": true`, as in `{ "mark": "mypack:quest", "shared": true }`;
- with `"role"`, the memory of the NPC playing that role in the conversation or scene, as in `{ "met": true, "role": "smith" }`. `"role": "player"`, or a role that a block, a point or a screen spot plays, reads the shared memory;
- otherwise, this NPC's memory.

"This NPC" is the NPC the trigger fired on. A conversation or scene started with no NPC, by a trigger with none or by `/bark talk`, `/bark play` or Java, takes as "this NPC" the one entity among its speakers that isn't a player. So the smith's conversation reads and writes the smith's memory however it starts.

- With no such entity, or two or more, as in the dojo with its sensei and its student, "this NPC" is the shared memory, and `{ "met": true }` doesn't hold. Name the NPC instead: `{ "met": true, "role": "sensei" }`.
- A trigger's own checks, and its lines' checks, are asked before any roles are filled, so for a trigger with no NPC they read the shared memory. A trigger's lines have no roles, so their checks can't name one.
- `met` takes `role` but never `shared`.

### Remembering in a conversation

A conversation file reads memory in three places:
- **Where it starts:** `start` may be a list of choices instead of one moment's name. Each is a moment's name, or `{ "moment": ..., "checks": [...] }`, and the conversation starts at the first whose checks hold. The last has no checks, as in the smith's file.
- **Which lines are said:** a moment's line may have `checks`. A line whose checks don't hold is skipped as the moment begins, after the moment's marks are set. A reply's own lines can't have checks.
- **Which replies show:** a reply takes `checks` beside `predicate` and `condition`, and shows only when all of them hold (see [Checks](modder-guide-06-conversations.md#checks)).

The smith's `again` could thank a helper too:

```json
"again": {
  "lines": [
    { "role": "smith", "text": "Back again?" },
    { "role": "smith", "text": "Thanks again for the help at the forge.", "checks": [ { "mark": "mypack:helped_smith", "shared": true } ] }
  ],
  "next": "offer"
}
```

A meeting is recorded as the conversation starts, before its first moment begins. So in the conversation's own lines and replies, `{ "met": false }` never holds, even on a first meeting. Choose between a first meeting and a later visit with the `start` choices.

### Checks from Java

A check that needs your mod's state is registered in Java, and a file names it as a `condition`, on a reply or in a list of checks:

```java
BarkConditions.register(Identifier.fromNamespaceAndPath("mymod", "has_quest"),
        player -> QuestLog.of(player).has("amulet"));
```

```json
{ "id": "amulet", "text": "About the amulet...", "condition": "mymod:has_quest", "go_to": "amulet" }
```

- Register it once, in your mod's common initializer. Registering an id twice throws `IllegalArgumentException`.
- It is asked for the conversation's player, on the server thread, each time the reply could be shown.
- One that throws, such as with the `LinkageError` from touching an optional mod that isn't installed, hides the reply and logs the error. In a list of checks, it doesn't hold.

`BarkConditions`'s Javadoc has the details.

## Quest events

A quest mod reaches Barks through commands, which any quest mod can run as a reward, in one of two ways.

**Something to say now.** An `event` trigger listens for a named event, which `/bark fire <event> <player> [<npc>]` fires for a player, and a mod fires with `BarkTriggers.fire` (see [Triggers in Java](#triggers-in-java)). `triggers/quest_done.json`:

```json
{
  "on": "event",
  "event": "mypack:quest_done",
  "who": { "type": "minecraft:villager", "tag": "smith" },
  "lines": [ { "text": "Word travels fast. Well done!" } ]
}
```

- `/bark fire mypack:quest_done @p` makes the nearest free smith within 16 blocks of the player say it. An event that nothing plays, because no smith is near, is gone: it isn't kept for later.
- `/bark fire mypack:quest_done @p @e[tag=smith,limit=1,sort=nearest]` names the NPC instead. It says it at any distance, if it matches `who` and is free; no other smith stands in.
- An `event` trigger with no `who` plays through its `speaker`. Its lines with neither `who` nor `speaker` are said by the NPC that the command or the mod names, and play nothing when none is named.

**The blacksmith thanks you next time.** For something an NPC says at the next visit, the quest sets a mark as it ends, and the NPC's right-click trigger checks it. The quest's reward command:

```mcfunction
/bark mark set @p mypack:quest
```

sets `mypack:quest` in the player's shared memory: a mark with no third argument is a shared one. `triggers/quest_thanks.json` checks it:

```json
{
  "on": "right_click",
  "who": { "type": "minecraft:villager", "tag": "smith" },
  "checks": [ { "mark": "mypack:quest", "shared": true } ],
  "lines": [ { "text": "You found my hammer! I'm in your debt." } ]
}
```

It has a check that `smith_talk` doesn't, so it is tried first: a player with the mark is thanked, and one without starts the smith's conversation as before. As written, the smith thanks them on every click while the mark is set. With `"once": true` each smith thanks them once.

## The trigger commands

All of these need permission level 2. `<npc>` is an entity selector that must match exactly one entity, such as `@e[tag=smith,limit=1,sort=nearest]`.

- `/bark fire <event> <player> [<npc>]` fires an event (see [Quest events](#quest-events)), and answers "The event mypack:quest_done played for Steve", or fails with "The event mypack:quest_done played nothing for Steve".
- `/bark memory <player> [<npc>]` shows the NPC's memory of the player, or with no NPC the player's shared memory: met (an NPC's alone), finished, picks, marks, and when each trigger with `once` or a `wait` last fired. For a smith named Brann, after Steve's first talk, in which he offered to help:

  ```
  Brann's memory of Steve:
  Met: yes
  Finished: mypack:smith
  Picks: mypack:smith offer: help
  Marks: none
  Fired: none
  ```

  `/bark memory Steve` shows the same finish and pick, and `Marks: mypack:helped_smith`. A firing shows as `Fired: mypack:dragon_slayer at tick 48213`.

- `/bark memory <player> clear shared` and `/bark memory <player> clear npc <npc>` empty one memory, its firings included.
- `/bark mark set|clear <player> <mark> [shared|<npc>]` sets or clears a mark: in the shared memory with `shared` or nothing, or in the NPC's memory of the player.
- A player has no memory of their own: `clear npc` and `/bark mark` refuse a player as the NPC, with "Steve is a player; use shared".
- `/bark triggers <npc> [<player>]` lists the triggers about the NPC, by event and in the order they are tried, with each one's priority and whether it would fire now for the player, or the first reason it wouldn't. The player is the one running the command unless named. For the smith:

  ```
  Triggers about Brann, for Steve:
  mypack:quest_thanks, on right_click, priority 0: its checks don't hold
  mypack:smith_talk, on right_click, priority 0: can fire now
  mypack:quest_done, on event, priority 0: can fire now
  ```

  The reasons are "it's in a scene or conversation", "it's speaking", "used once already", "waiting N more ticks", "its checks don't hold", "the player is sneaking" and "none of its lines' checks hold". "Can fire now" asks only the trigger's own rules: its start can still be refused, such as for a role that can't be filled, and the log says why. An `event` trigger with no `who` isn't listed.
- `/bark info trigger <id>` names the data pack and file a trigger came from, and what it replaced (see [Starting and looking up files](modder-guide-08-data-packs.md#starting-and-looking-up-files)).

## Triggers in Java

A mod makes the same triggers in Java, for when what plays depends on its own state. `BarkTrigger` starts a builder with the event, the builder says who and when, and ends with what it plays. `BarkTriggers.register` registers it under an id, from the mod's common initializer:

```java
Identifier smithGreeting = Identifier.fromNamespaceAndPath("mymod", "smith_greeting");

BarkTriggers.register(Identifier.fromNamespaceAndPath("mymod", "smith_greet"),
        BarkTrigger.onRightClick()
                .who(EntityTypes.VILLAGER, "smith")
                .check(MyQuests::hasStarted)
                .talks(context -> {
                    Entity smith = context.npc().orElseThrow();
                    ServerPlayer player = context.player().orElseThrow();
                    String key = BarkMemory.hasMet(smith, player) ? "again" : "greet";
                    return BarkConversation.builder("hello")
                            .id(smithGreeting)
                            .moment(BarkMoment.builder("hello")
                                    .then(smith, Bark.of(Component.translatable("chat.mymod.smith." + key)).build())
                                    .build())
                            .build();
                }));
```

- The events are `onRightClick()`, `onNear(blocks)`, `onEntering(Predicate<ServerPlayer> inside)` for a place, `onHurt()`, `onDeath()`, `onIdle(everyTicks)`, `onNightfall()`, `onDaybreak()`, `onRainStarts()`, `onRainStops()`, `onAdvancement(id)` and `onEvent(id)`. They fire as the files' events do; `onEntering` fires as its test turns true for a player.
- The builder has `who(type)`, `who(tag)` and `who(type, tag)`; `distance(blocks)`, at most 128; `check(Predicate<ServerPlayer>)`, as many as needed, each one check in the order triggers are tried; `priority(n)`; `once()`, `waitTicks(ticks)` and `shared()`; and for a right-click, `sneakSkips(false)` and `handOff()`.
- What it plays ends the builder. `talks(conversation, role)` and `plays(scene, role)` play a file's conversation or scene by id. `talks(...)`, `plays(...)` and `says(...)` also take a function that builds a `BarkConversation`, a `BarkScene` or a `Bark` for each firing, from a `BarkTrigger.Context`: `trigger()`, `level()`, `player()` and `npc()`, the last two empty when the firing has none. A function that returns null plays nothing, and the event passes on to the next trigger.
- The builder throws `IllegalStateException` for what a file can't say, such as checks on an event that never has a player, and `IllegalArgumentException` for a distance past 128.
- A check, an `onEntering` test or a function that throws counts as not holding, or as playing nothing, and the event passes on. The error is logged once for that trigger, until the data reloads.
- What the function builds starts as a file's does, and is refused for the same reasons. Unlike `Barks.talk`, it never waits for busy speakers. The one-minute limit holds (see [A minute without an answer](#a-minute-without-an-answer)).
- `register` throws `IllegalArgumentException` for an id already registered. A trigger file or a live source's trigger of the same id replaces the Java trigger (see [A live source](modder-guide-08-data-packs.md#a-live-source)), and one with `"enabled": false` switches it off.

`BarkTrigger`'s Javadoc has the details.

`BarkTriggers.fire` fires an event, as `/bark fire` does. Call it on the server thread; elsewhere it throws `IllegalStateException`:

```java
BarkTriggers.fire(Identifier.fromNamespaceAndPath("mymod", "quest_done"), player);
BarkTriggers.fire(Identifier.fromNamespaceAndPath("mymod", "quest_done"), player, smith); // through this NPC alone
```

### Memory in Java

`BarkMemory` reads and writes the same memories, on the server thread, and throws `IllegalStateException` elsewhere:

```java
Identifier helped = Identifier.fromNamespaceAndPath("mymod", "helped_smith");
BarkMemory.shared(player).mark(helped);         // the player's shared memory, as { "mark": "mymod:helped_smith", "shared": true } reads it
BarkMemory.of(smith, player).clearMark(helped); // this smith's memory of the player

Identifier smithTalk = Identifier.fromNamespaceAndPath("mypack", "smith");
boolean met = BarkMemory.hasMet(smith, player);
boolean finished = BarkMemory.shared(player).finished(smithTalk);
boolean wares = BarkMemory.of(smith, player).picked(smithTalk, "offer", "wares");
```

- `finished`, `picked` and `hasMark` read; `mark` and `clearMark` write.
- A conversation built in Java has its picks and its finish remembered only with an id, `BarkConversation.Builder.id(id)`, as the smith's greeting above has. Without one, it is remembered only as a meeting.

Previous: [Conversations](modder-guide-06-conversations.md) · [Contents](modder-guide.md) · Next: [Data packs](modder-guide-08-data-packs.md)
