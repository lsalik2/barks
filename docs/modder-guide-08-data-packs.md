# Data packs

Emotions, voices, line settings, scenes, conversations and triggers can all be JSON files, in a data pack or a mod's resources, with no Java: files are for what is said and how it looks, and Java is for when and why. This chapter is for anyone who writes those files: where they go, how roles fill, starting, overriding and checking them, and, for mod makers, starting files from Java and holding live entries.

## Where the files go

Each kind of file has a folder under `data/<namespace>/barks/`. A file in `lines/` holds settings for any number of translation keys; in the others, one file is one emotion, voice, scene, conversation or trigger:

```
mypack/
  pack.mcmeta
  data/mypack/barks/
    emotions/stern.json          -> the emotion  mypack:stern
    voices/low.json              -> the voice    mypack:low
    lines/dojo.json              -> settings for the keys inside it
    scenes/banter.json           -> the scene    mypack:banter
    conversations/dojo.json      -> the conversation  mypack:dojo
    triggers/smith_talk.json     -> the trigger  mypack:smith_talk
```

Each kind's chapter describes its file: [Emotions and voices](modder-guide-03-emotions-and-voices.md), [Line settings by translation key](modder-guide-01-lines-and-speakers.md#line-settings-by-translation-key), [Scenes](modder-guide-05-scenes.md), [Conversations](modder-guide-06-conversations.md) and [Triggers and memory](modder-guide-07-triggers-and-memory.md).

- A file's id is its namespace plus its path under the folder, without `.json`, as with Minecraft's own data files: `conversations/npc/elder.json` in `mypack` is `mypack:npc/elder`.
- A data pack needs its `pack.mcmeta`. A mod puts the same `data/` folder in its resources, and Fabric loads it like a built-in pack.
- Files load as the server starts and again on `/reload`, so you can change a conversation and try it without restarting. A scene or conversation that is playing keeps the version it started with.
- Text is written straight in, as `"text": "Hello"`, where Barks's tags such as `<wave>…</wave>` work as in Java (see [Inline tags](modder-guide-02-text-and-tags.md#inline-tags)), or as a text component, usually to give a translation key with a fallback: `{ "translate": "mypack.dojo.goodbye", "fallback": "Come back when you're ready." }`.

The files this guide names by path are in [docs/examples/data/mypack/barks](examples/data/mypack/barks), and load as written. The functions, predicate and condition they name are yours to write: the functions `mypack:dojo/give_gear`, `mypack:dojo/start_test`, `mypack:dojo/take_gear`, `mypack:shrine/open` and `mypack:shrine/bless`, the predicate `mypack:shrine/has_belt` and the condition `mypack:is_vip`. Until they exist, a command that names a missing function fails and the log says so, and a reply whose predicate or condition is missing is hidden.

## Roles

A scene or conversation file names its speakers by role, and says what can play each one, so it can be written before any particular villager exists. A role is one of:
- `{ "tag": "dojo_sensei" }`: an entity with that tag (give it one with `/tag`);
- `{ "type": "minecraft:villager" }`: any entity of that type;
- both, as `{ "type": "minecraft:villager", "tag": "dojo_student" }`: an entity of that type with that tag;
- `{ "block": [100, 64, -20] }`: the block there, in the player's level;
- `{ "point": [100.5, 66, -19.5] }`: a point in the world;
- `{ "screen": [0.5, 0.15] }`: a spot on the player's screen, each coordinate from 0 to 1. Replies can't hang under it.

The name `player` always means the player, so a line with `"role": "player"` shows over their head, such as an echo of a reply. A file can't define a role of that name.

As the scene or conversation starts, Barks fills the roles in the order written. For a tag or type role it takes the nearest matching entity to the player, or to the place for a scene played at one, within the search distance (16 blocks unless the file sets `search_distance`). It passes over an entity that is dead, is the player, is busy, or already plays another role in this file. So two roles never share one speaker, and a start never queues behind a busy NPC. A speaker is busy:
- for a shared file, while a shared scene or conversation holds it. Players' private copies with it don't count. But a shared conversation passes over an NPC its player has a private copy with, which would hide the conversation from them, and takes a free one farther off; a speaker named for it that the player has a copy with is refused.
- for a file for one player (`"audience": "player"`), only while that player already has a scene or conversation with it: a private copy of theirs, or a shared conversation of theirs. Other players' copies, and a shared scene, don't count.

If a role can't be filled, nothing starts, and the command says which role and why: no match nearby, every match busy, or a speaker named by the command that is already talking. A player already in a conversation is refused too, and so, for a shared conversation, is a player in a private copy with one of its speakers. A shared scene near them still plays, their copy winning for them until it ends. The reason is also logged once, until that file next starts or the data reloads, so a command block that runs `/bark talk` every tick starts one conversation, not a pile of them.

## Starting and looking up files

All of these need permission level 2.

```mcfunction
/bark talk mypack:dojo @p
/bark talk mypack:dojo @p {sensei: "@e[tag=dojo_sensei,limit=1]"}
/bark play mypack:banter at 100 64 -20
/bark play mypack:banter near @p
/bark info conversation mypack:dojo
```

- `/bark talk <conversation> <player> [roles]` starts a conversation with the player.
- `/bark play <scene> at <pos> [roles]` plays a scene at a place, filling roles nearest that place. `/bark play <scene> near <player> [roles]` plays it near a player, as `talk` does, and a scene for one player as their private copy. A scene that is for one player, has a screen spot, or has a line for the role `player` needs a player, so `at` refuses it.
- `roles` is an SNBT compound of role names to entity selectors, each of which must match exactly one entity. That entity plays the role, and the other roles fill as above.
- Starting says which file started, and for whom or where, or fails with the reason.
- `/bark info <kind> <id>` says where an item came from. The kinds are `emotion`, `voice`, `scene`, `conversation` and `trigger`, and `/bark info line <translation key>` does it for line settings. It names the data pack and file, or the live source a mod put the item in, and what the item replaced, or says it was registered in Java.

## Overrides

The same id from two places is replaced by the later one, as Minecraft's data packs replace each other in load order. So a pack can fit a mod to itself: give `mymod:sensei_greet` a file of your own, and yours is used.
- A file also replaces a Java registration with the same id.
- Line settings are replaced per translation key, so a pack restyles one of a mod's lines with a one-entry lines file.
- A mod's live source loads before every pack, so a pack's file replaces a live entry of the same id too, and a live trigger replaces a Java one (see [Data packs win](#data-packs-win)).
- A trigger file holding `{ "enabled": false }` switches a trigger off (see [A trigger file](modder-guide-07-triggers-and-memory.md#a-trigger-file)).

Nothing is replaced quietly. Each replacement is logged as the data loads, such as `Data pack "mypack" overrides emotion mymod:smug (from a Java registration)`, and `/bark info` shows it later.

Barks can't stop a resource pack replacing a mod's lang file, which holds the words, so it doesn't pretend to lock anything. A mod that wants a conversation packs can't touch builds it in Java (see [Building in Java instead](#building-in-java-instead)).

## When a file is wrong

A file with a mistake is reported with its path, its pack, the field and what is wrong: in the server log and, after `/reload`, to operators in chat, as a count, the first five and "…and N more in the log". Players without permission level 2 are told nothing. A problem reads like this:

```
data/mypack/barks/conversations/dojo.json (pack "file/mypack"): moments.greet.replies[0].go_to: there's no moment "tset"; the moments are greet, test, explain, goodbye
```

- The pack is named because a pack's override of a mod's file has the same path as the mod's own. A data pack in a world's `datapacks` folder is `file/` and its folder's name, and a mod's resources are the mod's id. A problem with the whole file has no field.
- The broken file is skipped and every other file loads. If it overrides another file of the same id, that one stays in use.
- A reference to something missing, such as an emotion, a voice, a role's entity type, a moment or an inline predicate, is reported the same way as the data loads. A predicate or condition named by id is reported then too, but its file still loads, as either can be added later (see [Trigger checks](modder-guide-07-triggers-and-memory.md#trigger-checks)).
- A problem that can only be known later, such as a role with no entity nearby, is reported when the file starts.
- A live source's entry has no path or pack, so its problem names its kind, its id and the source instead (see [When a change is refused](#when-a-change-is-refused)).

`Barks.dataProblems()` gives the problems of the most recent load: the server's start, a `/reload`, or a live source's kept change. A mod's game tests can use it to check the mod's own files. Each problem is the text the log prints after `Barks data file problem: `, and starts with its file's path and pack, or with a live entry's kind, id and source. The list can't be changed, the next load replaces it, and it is empty when the load had nothing to report.

```java
List<String> mine = Barks.dataProblems().stream().filter(problem -> problem.startsWith("data/mymod/")).toList();
helper.assertTrue(mine.isEmpty(), "mymod's files load, got " + mine);
```

## Checking files in VS Code

Barks ships a JSON schema for each kind of file: `emotion.schema.json`, `voice.schema.json`, `lines.schema.json`, `scene.schema.json`, `conversation.schema.json` and `trigger.schema.json`, and for a resource pack's skins `skin.schema.json` and `skin_rule.schema.json` (see [Skins](modder-guide-09-skins.md)). They are in `docs/schemas` in the repository and under `barks/schemas` in the jar, and are published at `https://lsalik2.github.io/barks/schemas/v1/`. The published ones are the newest 1.x schemas, which only gain keys within 1.x, so a file that checks against them stays valid. Point VS Code at them in `.vscode/settings.json`:

```json
{
  "json.schemas": [
    { "fileMatch": ["**/barks/emotions/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/emotion.schema.json" },
    { "fileMatch": ["**/barks/voices/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/voice.schema.json" },
    { "fileMatch": ["**/barks/lines/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/lines.schema.json" },
    { "fileMatch": ["**/barks/scenes/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/scene.schema.json" },
    { "fileMatch": ["**/barks/conversations/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/conversation.schema.json" },
    { "fileMatch": ["**/barks/triggers/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/trigger.schema.json" },
    { "fileMatch": ["**/barks/skins/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/skin.schema.json" },
    { "fileMatch": ["**/barks/skin_rules/*.json"], "url": "https://lsalik2.github.io/barks/schemas/v1/skin_rule.schema.json" }
  ]
}
```

To work offline, or to pin your files to the schemas of the Barks you build against, copy the schemas into a `schemas` folder at the root of your workspace and use `./schemas/emotion.schema.json` and so on as the urls.

VS Code then completes keys and values and underlines mistakes as you type. The schemas check a file's shape. Whether an emotion, a voice, a predicate or a condition exists is only known to the game, and comes back after `/reload`.

A file can also name its schema with a `$schema` key at its top: the address, like `"$schema": "https://lsalik2.github.io/barks/schemas/v1/emotion.schema.json"`, or a path from the file, like `"$schema": "../../../../schemas/emotion.schema.json"` in `data/mypack/barks/emotions/stern.json` when the pack's folder is the workspace. VS Code uses it over `json.schemas`. Barks takes the key out of a file's top before reading the file, and nowhere else: a `$schema` that isn't a string is a problem, and a `$schema` deeper in the file is an unknown key, like any other.

## Starting files from Java

A mod starts a file's conversation or scene by its id, when and why it likes:

```java
Identifier dojo = Identifier.fromNamespaceAndPath("mypack", "dojo");

BarkStart<BarkConversationHandle> start = Barks.talk(dojo, player);
start.handle().ifPresentOrElse(
        handle -> handle.onFinish(outcome -> {
            if (outcome == BarkOutcome.FINISHED) {
                giveReward(player);
            }
        }),
        () -> player.sendSystemMessage(start.problem().orElseThrow()));
```

- `Barks.talk(id, player)` fills the roles from the player's surroundings. `Barks.talk(id, player, roles)` takes a `Map<String, BarkSpeaker>` naming the speaker for some roles. `Barks.play(id, nearPlayer, roles)` and `Barks.play(id, level, at, roles)` do the same for scenes.
- Call them on the server thread. Like the command, a start by id never waits for busy speakers.
- The result is a `BarkStart`, with `started()`, `handle()` and `problem()`. The handle is the one a conversation or scene built in Java gets, with `onPick`, `onFinish` and the rest (see [Handles and outcomes](modder-guide-01-lines-and-speakers.md#handles-and-outcomes)). A start that doesn't happen has no handle, and `problem()` says why: for the reasons under [Roles](#roles), or because no file has that id. `BarkStart.of(handle)` and `BarkStart.refused(problem)` make one, for a mod's tests.
- There's no lookup of a file's conversation or scene by id, and a file's conversation isn't handed to Java to change, since its roles fill only as it starts.

A check that a file names as a `condition` is registered from Java too (see [Checks from Java](modder-guide-07-triggers-and-memory.md#checks-from-java)).

## Building in Java instead

A pack can replace any file a mod ships. A mod that wants a conversation that packs can't override builds it in Java, with `BarkConversation.builder` (see [Conversations](modder-guide-06-conversations.md)), and its own text and lang keys. A scene or conversation built in Java and started with `Barks.play` or `Barks.talk` waits for busy speakers, where a start by id is refused (see [Busy speakers](modder-guide-05-scenes.md#busy-speakers)).

A Java line still takes a lines file's settings for its translation key. `Bark.withDefaults(other)` fills in the options a bark didn't set from another bark's, which is how the lines files work: a Java line that sets its own emotion keeps it.

## A live source

A mod can hold triggers, conversations and scenes of its own while the server runs, and change them without `/reload`. It is for data a mod keeps itself: what its own editor saves, or what it stores with the world, such as each NPC's talk. A live source holds entries in one namespace, each written in JSON exactly as a data file of its kind, and Barks loads each entry as it would load that file: the trigger `mymod:brann_talk` in `BarkLiveSource.of("mymod")` loads as `data/mymod/barks/triggers/brann_talk.json` would. Everything in this chapter and in [Triggers and memory](modder-guide-07-triggers-and-memory.md) holds for it.

A mod's editor saves a smith's talk, his conversation and the right-click trigger that plays it, in one change:

```java
private static final BarkLiveSource TALK = BarkLiveSource.of("mymod");

static void saveBrann(ServerPlayer editor, JsonElement conversation) {
    JsonElement click = JsonParser.parseString("""
            { "on": "right_click", "who": { "type": "minecraft:villager", "tag": "brann" },
              "conversation": "mymod:brann", "role": "smith" }""");
    BarkLiveSource.Result result = TALK.change()
            .put(BarkLiveSource.Kind.CONVERSATION, Identifier.fromNamespaceAndPath("mymod", "brann"), conversation)
            .put(BarkLiveSource.Kind.TRIGGER, Identifier.fromNamespaceAndPath("mymod", "brann_talk"), click)
            .apply();
    if (!result.applied()) {
        result.problems().forEach(problem -> editor.sendSystemMessage(Component.literal(problem)));
    }
}
```

`conversation` is what the editor wrote, as a conversation file holds it, with a role `smith`. Once the change is kept, the next right-click on a villager tagged `brann` starts the new conversation.

### Sources, changes and results

- `BarkLiveSource.of(namespace)` gives a namespace's source, the same object each time. Use your mod id, or another namespace of your own. It throws `IllegalArgumentException` for `minecraft` and `barks`, and for a namespace that isn't valid: lowercase letters, digits, `_`, `-` and `.`.
- A source holds ids in its own namespace only. Putting or removing an id outside it throws `IllegalArgumentException`.
- `put(kind, id, json)` puts one entry, replacing the source's entry of that kind and id. `remove(kind, id)` removes one, and removing one the source doesn't hold does nothing. Each applies at once, as a change of one edit.
- `change()` starts a change of several edits. Its `put` and `remove` add edits, made in order, so a later put of an entry replaces an earlier one. `apply()` applies them together: all are kept, or none, and the files load once for them all. A change with no edits applies, changing nothing.
- A change is applied once. It is spent as `apply()` starts on the server thread, so from then on another `apply()`, `put` or `remove` on it throws `IllegalStateException`, whether the change was kept or refused, or the load threw.
- The kinds are `BarkLiveSource.Kind.TRIGGER`, `CONVERSATION` and `SCENE`. `Kind` may gain values in 1.x, so a `switch` over it needs a default branch (see [Values that may grow](modder-guide-12-reference.md#values-that-may-grow)).
- Barks keeps a copy of the JSON it is given, so changing the JSON afterwards changes nothing. `ids(kind)` lists the ids the source holds of a kind, and `json(kind, id)` gives a copy of an entry as it was put, or is empty.

`apply()`, and the source's own `put` and `remove`, return a `BarkLiveSource.Result`:
- `applied()` is true if the change was kept, and false if it was refused, which changes nothing.
- `problems()` gives the problems that refused it, each once, and is empty if it was kept. Barks doesn't log them: show them in your editor, or log them yourself.
- `overrides()` gives the override lines the change added, such as a pack's file winning over an entry it put, which Barks also logs. It is empty if the change added none, or was refused.

### When a change is refused

A change is checked as data files are: every Barks file is loaded again with it. It is refused, changing nothing, if that load has any problem the data didn't have before, or any problem about an entry the change puts, even one that entry had before. So what a mod puts must load with no problem, or the version before it stays and goes on working.

- A put differs from a file in one case: a predicate or condition named by id that nothing holds leaves a file loaded, with a problem reported, but refuses a put of the entry that names it.
- A removal is refused only for a problem it adds, such as a trigger left playing a conversation that is gone. To take the smith's talk out, remove the trigger and the conversation in one change, or the trigger first.
- That is also why the smith's conversation and trigger go in one change. The trigger put alone, before its conversation, is refused with this problem:

  ```
  trigger mymod:brann_talk (live source "mymod"): conversation: there's no conversation mymod:brann; a conversation file is data/<namespace>/barks/conversations/<name>.json
  ```

- A live entry's problem reads `<kind> <id> (live source "<namespace>"): <field path>: <message>`. A problem about a pack's file, such as a pack's trigger left playing a conversation the change removes, has a file's form, `<file path> (pack "<pack id>"): <field path>: <message>`.
- Problems are compared by their text, so a change that rewords a problem another file already has is refused too. A pack's trigger that names a role a live conversation lacks, for one, has a problem that lists the conversation's roles, and a put that changes those roles rewords it.

A kept change applies at once, with no `/reload`: the next trigger that fires, and the next conversation or scene that starts, use it. One that is playing keeps the version it started with.

### When to put

Live sources are emptied when the server stops, so one world's entries never reach the next. A mod puts its entries as the server starts, at Fabric's `SERVER_STARTED`, or later:

```java
// in onInitialize
ServerLifecycleEvents.SERVER_STARTED.register(server -> putSaved(server));
// A put refused at the start leaves nothing in the source, so the saved talk is put again after each reload.
ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> putSaved(server));

static void putSaved(MinecraftServer server) {
    BarkLiveSource.Change change = TALK.change();
    MyTalks.of(server).forEach(saved -> change.put(saved.kind(), saved.id(), saved.json()));
    change.apply().problems().forEach(problem -> LOGGER.warn("A saved talk doesn't load: {}", problem));
}
```

- `MyTalks` stands for the mod's own storage. One change for every entry loads the files once, but one entry with a problem keeps them all out. A change for each NPC loads the files once for each, and one NPC's broken talk doesn't hold back the rest.
- The packs the server starts with may break a saved entry, such as a conversation that names an emotion from a pack that has since been turned off. Its put at the start is refused, so the source never holds it, and it doesn't come back at a `/reload` until the mod puts it again. So a mod that restores stored data puts its entries again after each reload, at Fabric's `END_DATA_PACK_RELOAD`, which runs on the server thread once the reload's data is in use.
- A data pack's trigger may play a live conversation. The server's start loads the packs before any mod has put its entries, so such a trigger is reported as a problem then, and loads once the conversation is put.

### Through /reload

Live entries are kept through `/reload`, and checked again with the new data, as files are. One that the new data breaks is left out and reported as a broken file is, in the log and to operators, until a change fixes it or a later reload's data lets it load. The source still holds it: `ids` lists it, and `json` gives it. The example above puts every saved entry again after a reload, the broken one with the rest, and its problem refuses that whole change, so no entry refused earlier comes back until the broken one loads. A change for each NPC keeps the rest coming back. A change kept while a reload runs is in the reload's data too.

### Data packs win

Live entries load before every data pack, a mod's resources included. So a pack's file of the same kind and id wins over a live entry, as it does over a Java trigger, and a pack can still fit a mod's live talk to itself (see [Overrides](#overrides)). It is logged as an override:

```
Data pack "file/mypack" overrides trigger mymod:brann_talk (from the live source "mymod")
```

- A put that a pack's file wins over is still kept, and the override line comes back in its result's `overrides()`, once: the same put made again adds no line. The source holds the entry, which loads again at the first `/reload` without the pack's file.
- A live trigger wins over a Java trigger of the same id, logged as `The live source "mymod" overrides trigger mymod:brann_talk (from a Java registration)`.
- `/bark info trigger mymod:brann_talk` on a live entry answers `The trigger mymod:brann_talk comes from the live source "mymod"`. On a pack's file that won over one, it names the pack and file, then `It replaced: the live source "mymod"`.

### Cost and threads

- Each change loads every Barks data file again, as a reload does, on the server thread. The packs' files are those the last reload read, so a file changed on disk since then still waits for `/reload`. A change is meant for saves, not for every tick, and entries saved together go in one change.
- `of`, `namespace()`, `change()`, `ids` and `json` may be called from any thread, and so may a change's `put` and `remove`. `apply()`, and so the source's own `put` and `remove`, run on the server thread while a server runs, and throw `IllegalStateException` with no server running or off the server thread. A change that threw for either was neither kept nor refused, and may be applied later on the server thread. So a mod that reads its storage on another thread builds the change there and applies it on the server thread, as with `server.execute(...)`.

Previous: [Triggers and memory](modder-guide-07-triggers-and-memory.md) · [Contents](modder-guide.md) · Next: [Skins](modder-guide-09-skins.md)
