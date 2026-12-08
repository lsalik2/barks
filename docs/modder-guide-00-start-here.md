# Start here

Barks shows what NPCs say as speech bubbles. This chapter is for everyone who makes something with it, with data packs, Java or resource packs: what Barks gives you, which chapters to read, how to add it to a mod, and a first line and a first conversation.

## What Barks gives you

- **Lines in bubbles.** A line shows as a bubble over an entity, above a block, at a point in the world, or at a spot on one player's screen. Each player picks one of eight bubble styles or a resource pack's skin, and a speaker with a name of its own shows it on a tab over its bubble.
- **Emotions and voices.** Nine built-in emotions each set how a bubble arrives, how its text moves, its edge and how it leaves. A voice plays a sound as the text types. You can make your own of both.
- **Inline tags.** Colours, item pictures, moving words, pauses, and values that differ for each reader, such as how many diamonds they carry.
- **Scenes.** Several speakers take turns, cut in, shout over each other and react.
- **Conversations.** The player answers with reply bubbles under the NPC's, and the talk branches on what they pick.
- **Triggers and memory.** A right-click, a player coming near or walking into a place, a hurt NPC, nightfall or a quest's event starts talk on its own, and NPCs remember each player.
- **Lines for everyone.** Players without Barks get every line in chat, and replies as clickable words (see [Players without Barks](modder-guide-12-reference.md#players-without-barks)).

![The nine emotions in a 3-by-3 grid, each bubble arriving its own way (fading, popping, bursting, dropping, unfolding or landing like jelly) and typing its line with one word swelled, stretched or stamped, then moving: happy's text waves, angry's shakes inside crackling spikes, sad's droops, scared's shivers, excited's hops, sleepy's drifts and dizzy's circles, while neutral's and surprised's stay still](images/readme-emotions.gif)

## Three ways in

### Pack makers: no code

Lines, scenes, conversations, emotions, voices and triggers are all JSON files in a data pack, started by a command or a trigger. Each chapter shows a feature's data file first, so you can skip the Java.

Start with [A first conversation](#a-first-conversation) below, then [Data packs](modder-guide-08-data-packs.md) for where files go and how to start them. [Scenes](modder-guide-05-scenes.md), then [Conversations](modder-guide-06-conversations.md) and [Triggers and memory](modder-guide-07-triggers-and-memory.md) cover what NPCs say and when. [Text and tags](modder-guide-02-text-and-tags.md), [Emotions and voices](modder-guide-03-emotions-and-voices.md) and [Motion reference](modder-guide-04-motion-reference.md) cover how it looks, and [Reference](modder-guide-12-reference.md) has the `/bark` command.

### Mod makers: Java

Your mod calls Barks on the server, and can ship data files too.

Start with [Adding Barks to a mod](#adding-barks-to-a-mod) and [A first line](#a-first-line) below, then [Lines and speakers](modder-guide-01-lines-and-speakers.md). [Scenes](modder-guide-05-scenes.md), [Conversations](modder-guide-06-conversations.md), [Triggers and memory](modder-guide-07-triggers-and-memory.md) and [Data packs](modder-guide-08-data-packs.md) each have a Java part. [Events](modder-guide-11-events.md) lets you change or watch lines, picks and conversation ends, and [Custom effects](modder-guide-10-custom-effects.md) adds tags and moves of your own. [Reference](modder-guide-12-reference.md) covers making Barks optional.

### Skin artists

A skin is a picture and a small JSON file in a resource pack, with no code. Read [Skins](modder-guide-09-skins.md). The [edges](modder-guide-04-motion-reference.md#edge) a skin can draw are in the motion reference, and how a player picks a skin is under [Show NPC Skins](modder-guide-09-skins.md#show-npc-skins).

## Adding Barks to a mod

Add the Modrinth Maven repository and the dependency in `build.gradle`:

```groovy
repositories {
    maven { url = "https://api.modrinth.com/maven" }
}

dependencies {
    implementation "maven.modrinth:barks:1.0.0"
}
```

Declare it in your `fabric.mod.json`:

```json
"depends": { "barks": ">=1.0.0" }
```

Barks needs Fabric API. Players install Barks next to your mod. To work with or without it, see [Making Barks optional](modder-guide-12-reference.md#making-barks-optional).

Everything public is in two packages: `net.slk.barks.api`, and `net.slk.barks.api.client` for the client. Both are stable. Types outside them are internal and may change.

Call `net.slk.barks.api` on the server, after mod initialization. The `Barks` facade, `BarkTriggers.fire` and applying a [live source](modder-guide-08-data-packs.md#a-live-source)'s change throw `IllegalStateException` if Barks has not finished loading. Registering emotions, voices and listeners works from your mod initializer.

## A first line

With no code, `/bark say` makes an entity say a line. It needs permission level 2, as most `/bark` commands do (see [The /bark command](modder-guide-12-reference.md#the-bark-command)):

```mcfunction
/bark say @e[type=villager,limit=1,sort=nearest] {"text":"Hello <wave>there</wave>!"} {emotion:"barks:happy"}
```

From Java, `Barks.say` does the same. Use translation keys, so each player reads the line in their own language. `Bark.of` gives a line options, and the handle `say` returns tells you how it ended:

```java
Barks.say(researcher, Component.translatable("chat.mymod.researcher.first"));

Barks.say(boss, Bark.of(Component.translatable("boss.mymod.taunt"))
        .emotion(BarkEmotions.ANGRY)
        .shape(BarkShape.SHOUT)
        .interrupt())
    .onFinish(outcome -> {
        if (outcome == BarkOutcome.FINISHED) { // not INTERRUPTED, CANCELLED or SPEAKER_GONE
            startPhaseTwo();
        }
    });
```

A block, a point in the world or a spot on one player's screen can speak too:

```java
Barks.say(BarkSpeaker.atBlock(level, statuePos), Component.translatable("chat.mymod.statue.wakes"));
Barks.say(BarkSpeaker.at(level, new Vec3(10.5, 64, 10.5)), Bark.of(Component.literal("Psst...")).shape(BarkShape.WHISPER));
Barks.say(BarkSpeaker.onScreen(player, 0.5f, 0.3f), Component.literal("Do you hear it?"));
```

Every option, speaker and outcome is in [Lines and speakers](modder-guide-01-lines-and-speakers.md).

## A first conversation

A conversation with a player is a JSON file in a data pack or a mod's resources. This one is `data/mypack/barks/conversations/dojo.json`, so its id is `mypack:dojo`. It is a shortened copy of [examples/data/mypack/barks/conversations/dojo.json](examples/data/mypack/barks/conversations/dojo.json). Its speakers are roles, each filled by tag or entity type with the nearest free match:

```json
{
  "start": "greet",
  "roles": {
    "sensei": { "tag": "dojo_sensei" },
    "student": { "type": "minecraft:villager", "tag": "dojo_student" }
  },
  "moments": {
    "greet": {
      "lines": [ { "role": "sensei", "text": "You've returned. Ready for your test?" } ],
      "replies": [
        { "id": "ready", "text": "I'm ready.", "go_to": "test", "run": "function mypack:dojo/give_gear" },
        { "id": "not_yet", "text": "Not yet.", "end": true }
      ]
    },
    "test": {
      "lines": [ { "role": "sensei", "text": "Then begin." } ],
      "end": true
    }
  }
}
```

Tag a villager `dojo_sensei` and another `dojo_student`, then start it:

```mcfunction
/bark talk mypack:dojo @p
```

The full file adds a time limit, an interruption, commands on picks and endings, and an [aside](modder-guide-05-scenes.md#reactions) from the student. All the example files are in [examples/data/mypack/barks](examples/data/mypack/barks).

A trigger can start it instead. This file in `data/mypack/barks/triggers/` makes a right-click on the sensei start the conversation, ahead of what the click usually does. A sneak and right-click still gets past it:

```json
{
  "on": "right_click",
  "conversation": "mypack:dojo",
  "role": "sensei"
}
```

More trigger files are in [examples/data/mypack/barks/triggers](examples/data/mypack/barks/triggers), and every way to start talk is in [Triggers and memory](modder-guide-07-triggers-and-memory.md).

### The same from Java

A mod starts the file's conversation by its id with `Barks.talk(id, player)` (see [Starting files from Java](modder-guide-08-data-packs.md#starting-files-from-java)), or builds a conversation in Java:

```java
Barks.talk(BarkConversation.builder("greet")
        .moment(BarkMoment.builder("greet")
                .then(sensei, Bark.of(Component.translatable("chat.mymod.dojo.greet")).build())
                .replies(BarkReplies.of(
                        BarkReply.of("ready", Component.translatable("chat.mymod.dojo.ready")).end(),
                        BarkReply.of("notyet", Component.translatable("chat.mymod.dojo.notyet")).end()))
                .build())
        .build(), player);
```

[Conversations](modder-guide-06-conversations.md) has the rest: moments, replies, checks, time limits, going back and endings.

[Contents](modder-guide.md) · Next: [Lines and speakers](modder-guide-01-lines-and-speakers.md)
