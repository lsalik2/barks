# Motion reference

This chapter lists every move an emotion can use, with a GIF of each, for anyone building an emotion in a file or in Java (see [Making your own](modder-guide-03-emotions-and-voices.md#making-your-own)).

The moves and settings below have their Java names. An emotion file writes the same names in snake case: `popOut()` is `"pop_out"`, `everyTicks` is `"every_ticks"`, and `untilItGoes()` is `"until_it_goes": true`.

**Contents:** [The eight kinds](#the-eight-kinds) · [Arriving](#arriving) · [Leaving](#leaving) · [Text motion](#text-motion) · [Letters appearing](#letters-appearing) · [Bubble motion](#bubble-motion) · [Reacting to typing](#reacting-to-typing) · [Emphasis](#emphasis) · [Edge](#edge) · [How a line moves](#how-a-line-moves)

## The eight kinds

An emotion has exactly one move of each kind. Each kind has its own class in `net.slk.barks.api`, with a static factory per move.

| Kind | Class | What it decides | Neutral emotion's move |
|---|---|---|---|
| Arriving | `BarkArrival` | how the bubble appears | `fade()` |
| Leaving | `BarkLeaving` | how it goes | `fade()` |
| Text motion | `BarkTextMotion` | how the letters on show move, for the bubble's whole life | `still()` |
| Letters | `BarkLetters` | how each letter shows up as it is typed | `instant()` |
| Bubble motion | `BarkBubbleMotion` | how the whole bubble moves while it is up | `still()` |
| Typing reaction | `BarkTypingReaction` | how the bubble reacts as words are typed | `nothing()` |
| Emphasis | `BarkEmphasis` | what `<em>...</em>` does | `swell()` with size 1.5 |
| Edge | `BarkEdge` | the outline of the box | `plain()` |

Every factory gives an immutable value with that move's defaults. Each setting has a method of the same name that returns a changed copy, and a getter with no argument:

```java
BarkArrival arrival = BarkArrival.pop().ticks(8).startSize(0.4f);
float start = arrival.startSize(); // 0.4
```

- Each class has a `move()` getter, value equality and a readable `toString`.
- Setting something a move doesn't have, such as `BarkArrival.fade().startSize(0.5f)`, throws `IllegalStateException`.
- A value that can't work throws `IllegalArgumentException`: a number that isn't finite, a length under 1 tick (an emphasis's `holdTicks` may be 0), a size or speed of 0 or less (a pop's `startSize` may be 0), or a negative distance or amount. There are no upper limits, but some edge sizes are drawn at most 16 px (see [Edge](#edge)).

Units: lengths are ticks (20 a second) and are `int`; distances, heights and amounts are pixels (the bubble's own, the font's pixels) and are `float`; sizes, overshoots and squashes are fractions, where `0.1f` means 10% more; speeds are cycles a second. A size that is "a multiple" is a factor, where `2f` means twice as big.

In the tables below, each move's GIF shows that move alone, on the neutral emotion, at its defaults. Each setting gives its default, then in brackets the range that looks right. You can go past the range: the API accepts any value allowed above.

## Arriving

Factories on `BarkArrival`. `opensBeforeTyping()` is true for the moves whose text starts once the box is open: `unroll`, `unfold` and `puff`.

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-arrival-fade.gif" width="400" alt="The bubble fades in above the villager as “Off to the laboratory!” types out."></td><td>

**`fade()`** Fades in where it is.

**Settings:** `ticks` 3 (1-20)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-pop.gif" width="400" alt="The bubble starts small, grows a little past its full size and settles as “Off to the laboratory!” types out."></td><td>

**`pop()`** Starts small, grows past full size, settles.

**Settings:** `ticks` 6 (2-20); `startSize` 0.6 (0-1); `overshoot` 0.1 (0-0.6)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-rise.gif" width="400" alt="The bubble floats up out of the villager's head as it fades in, and “Off to the laboratory!” types out."></td><td>

**`rise()`** Floats up out of the speaker's head as it fades in.

**Settings:** `ticks` 8 (2-30); `distance` 8 px (1-24)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-drop.gif" width="400" alt="The bubble falls in from above and bounces to a stop as “Off to the laboratory!” types out."></td><td>

**`drop()`** Falls in from above and bounces to a stop.

**Settings:** `ticks` 12 (4-30); `distance` 14 px, the height it falls from (2-30); `bounciness` 0.6 (0-1)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-unroll.gif" width="400" alt="The bubble opens sideways from its tail, and once it is open “Off to the laboratory!” types out."></td><td>

**`unroll()`** Opens sideways from the tail. The text starts once it is open.

**Settings:** `ticks` 7 (2-24); `overshoot` 0.1 (0-0.4)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-unfold.gif" width="400" alt="The bubble grows upward from its tail, and once it is open “Off to the laboratory!” types out."></td><td>

**`unfold()`** Grows upward from the tail. The text starts once it is open.

**Settings:** `ticks` 7 (2-24); `overshoot` 0.1 (0-0.4)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-jelly.gif" width="400" alt="The bubble lands squashed flat and wobbles into shape as “Off to the laboratory!” types out."></td><td>

**`jelly()`** Lands squashed flat, then wobbles into shape.

**Settings:** `ticks` 14 (4-30); `squash` 0.35 (0.05-0.6); `wobbles` 2, an `int` (1-5)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-burst.gif" width="400" alt="The bubble slams in oversized and shudders down to its size as “Off to the laboratory!” types out."></td><td>

**`burst()`** Slams in oversized and shudders.

**Settings:** `ticks` 8 (3-20); `overshoot` 0.3 (0-0.8); `shudder` 1.5 px (0-3)

</td></tr>
<tr><td width="400"><img src="images/move-arrival-puff.gif" width="400" alt="The tail grows up from the villager's head, the bubble puffs out above it, and once it is open “Off to the laboratory!” types out."></td><td>

**`puff()`** Made for thoughts: the tail's dots appear from the head up, then the box puffs out. The text starts once it is open.

**Settings:** `ticks` 14 (6-30); `overshoot` 0.15 (0-0.4)

</td></tr>
</table>

## Leaving

Factories on `BarkLeaving`.

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-leaving-fade.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble fades out where it is."></td><td>

**`fade()`** Fades out where it is.

**Settings:** `ticks` 10 (1-30)

</td></tr>
<tr><td width="400"><img src="images/move-leaving-pop-out.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble swells and pops."></td><td>

**`popOut()`** Swells for a moment, then pops.

**Settings:** `ticks` 5 (2-15); `swell` 0.15 (0-0.5)

</td></tr>
<tr><td width="400"><img src="images/move-leaving-shrink.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble shrinks back down into its tail."></td><td>

**`shrink()`** Shrinks back down into the tail.

**Settings:** `ticks` 6 (2-20)

</td></tr>
<tr><td width="400"><img src="images/move-leaving-float-away.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble drifts up and fades."></td><td>

**`floatAway()`** Drifts up and fades.

**Settings:** `ticks` 12 (4-30); `distance` 10 px (2-30)

</td></tr>
<tr><td width="400"><img src="images/move-leaving-sink.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble sinks down into the villager and fades."></td><td>

**`sink()`** Sinks down into the speaker and fades.

**Settings:** `ticks` 16 (4-30); `distance` 8 px (2-20)

</td></tr>
<tr><td width="400"><img src="images/move-leaving-roll-up.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble closes in from the sides."></td><td>

**`rollUp()`** Unroll in reverse: closes in from the sides.

**Settings:** `ticks` 8 (2-20)

</td></tr>
<tr><td width="400"><img src="images/move-leaving-deflate.gif" width="400" alt="“Off to the laboratory!” rests for a moment, then the bubble squashes flat as it fades."></td><td>

**`deflate()`** Squashes flat as it fades.

**Settings:** `ticks` 10 (3-24)

</td></tr>
</table>

## Text motion

Factories on `BarkTextMotion`. This moves the letters that are showing, for the bubble's whole life. A move tag such as `<wave>` adds one of these moves to a few words (see [Moving words](modder-guide-02-text-and-tags.md#moving-words)).

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-text-motion-still.gif" width="400" alt="Nothing moves: the letters of “Off to the laboratory!” stay put."></td><td>

**`still()`** The letters stay put. Tags can still move single words.

**Settings:** none

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-wave.gif" width="400" alt="The letters of “Off to the laboratory!” bob up and down in a smooth wave that runs along the line."></td><td>

**`wave()`** Letters bob in a smooth wave.

**Settings:** `height` 1.5 px (0.5-4); `speed` 0.95 cycles a second (0.2-3); `spread` 0.6 (0-1.5)

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-hop.gif" width="400" alt="The letters of “Off to the laboratory!” jump one after another, a ripple running along the line."></td><td>

**`hop()`** Letters jump one after another, like a ripple running along the line.

**Settings:** `height` 2.5 px (1-6); `speed` 0.7 ripples a second (0.2-2); `gap` 4 letters of rest between hops, an `int` (0-12)

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-shake.gif" width="400" alt="Each letter of “Off to the laboratory!” jumps to a new spot every tick."></td><td>

**`shake()`** Each letter jumps to a new spot every few ticks.

**Settings:** `amount` 1 px (0.25-3); `everyTicks` 1, an `int` (1-6)

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-shiver.gif" width="400" alt="The letters of “Off to the laboratory!” tremble in a tiny, fast shiver, with the odd flinch."></td><td>

**`shiver()`** A tiny, fast tremor with the odd flinch.

**Settings:** `amount` 0.5 px (0.1-1.5); `flinches` 0.3 a second (0-1)

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-droop.gif" width="400" alt="The letters of “Off to the laboratory!” sag below the line and sway slowly."></td><td>

**`droop()`** Letters sag lower the longer they are up, with a slow sway.

**Settings:** `sag` 2 px (0-5); `sway` 0.5 px (0-2)

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-wobble.gif" width="400" alt="The letters of “Off to the laboratory!” drift in small circles, out of step with each other."></td><td>

**`wobble()`** Letters drift in small circles, out of step.

**Settings:** `size` 1 px (0.25-3); `speed` 0.5 a second (0.1-2)

</td></tr>
<tr><td width="400"><img src="images/move-text-motion-pulse.gif" width="400" alt="The letters of “Off to the laboratory!” swell and shrink in a wave that runs along the line."></td><td>

**`pulse()`** Letters swell and shrink in a wave.

**Settings:** `size` 0.25, a fraction (0.05-0.8); `speed` 0.8 a second (0.2-3)

</td></tr>
</table>

## Letters appearing

Factories on `BarkLetters`. This is how each letter shows up as it is typed.

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-letters-instant.gif" width="400" alt="“Off to the laboratory!” types out, each letter just appearing."></td><td>

**`instant()`** Each letter just appears.

**Settings:** none

</td></tr>
<tr><td width="400"><img src="images/move-letters-fade.gif" width="400" alt="“Off to the laboratory!” types out, each letter fading in."></td><td>

**`fade()`** Each letter fades in.

**Settings:** `ticks` 4 (1-12)

</td></tr>
<tr><td width="400"><img src="images/move-letters-drop.gif" width="400" alt="“Off to the laboratory!” types out, each letter falling into place from above."></td><td>

**`drop()`** Each letter falls into place.

**Settings:** `ticks` 5 (2-12); `distance` 6 px, the height it falls from (1-12)

</td></tr>
<tr><td width="400"><img src="images/move-letters-rise.gif" width="400" alt="“Off to the laboratory!” types out, each letter rising into place from below."></td><td>

**`rise()`** Each letter rises into place.

**Settings:** `ticks` 5 (2-12); `distance` 4 px (1-12)

</td></tr>
<tr><td width="400"><img src="images/move-letters-pop.gif" width="400" alt="“Off to the laboratory!” types out, each letter popping in past its size and settling."></td><td>

**`pop()`** Each letter pops in past its size.

**Settings:** `ticks` 4 (2-12); `overshoot` 0.4 (0-1)

</td></tr>
<tr><td width="400"><img src="images/move-letters-slam.gif" width="400" alt="“Off to the laboratory!” types out, each letter slamming down from big to its normal size."></td><td>

**`slam()`** Each letter slams down from big to normal.

**Settings:** `ticks` 4 (2-12); `startSize` 2.5, a multiple (1.5-5)

</td></tr>
<tr><td width="400"><img src="images/move-letters-slide.gif" width="400" alt="“Off to the laboratory!” types out, each letter sliding in from the right."></td><td>

**`slide()`** Each letter slides in from the right.

**Settings:** `ticks` 5 (2-12); `distance` 6 px (1-16)

</td></tr>
</table>

## Bubble motion

Factories on `BarkBubbleMotion`. This moves the whole bubble while it is up. It eases in over the bubble's first 8 ticks.

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-bubble-motion-still.gif" width="400" alt="Nothing moves: the bubble holding “Off to the laboratory!” stays put."></td><td>

**`still()`** The bubble stays put.

**Settings:** none

</td></tr>
<tr><td width="400"><img src="images/move-bubble-motion-bob.gif" width="400" alt="The bubble holding “Off to the laboratory!” floats gently up and down."></td><td>

**`bob()`** Floats gently up and down.

**Settings:** `amount` 1 px (0.25-4); `speed` 0.5 a second (0.1-2)

</td></tr>
<tr><td width="400"><img src="images/move-bubble-motion-breathe.gif" width="400" alt="The bubble holding “Off to the laboratory!” slowly swells and shrinks a little."></td><td>

**`breathe()`** Swells and shrinks a little, slowly.

**Settings:** `amount` 0.03, a fraction (0.01-0.1); `speed` 0.4 a second (0.1-2)

</td></tr>
<tr><td width="400"><img src="images/move-bubble-motion-shake.gif" width="400" alt="The whole bubble holding “Off to the laboratory!” shakes."></td><td>

**`shake()`** The whole bubble shakes.

**Settings:** `amount` 1 px (0.25-3); `everyTicks` 1, an `int` (1-6)

</td></tr>
<tr><td width="400"><img src="images/move-bubble-motion-shiver.gif" width="400" alt="The whole bubble holding “Off to the laboratory!” trembles sideways."></td><td>

**`shiver()`** The whole bubble trembles sideways.

**Settings:** `amount` 0.5 px (0.1-1.5)

</td></tr>
<tr><td width="400"><img src="images/move-bubble-motion-sink.gif" width="400" alt="The bubble holding “Off to the laboratory!” sags lower and sways a little."></td><td>

**`sink()`** Sags slowly lower, swaying a little.

**Settings:** `amount` 3 px, the sag (0.5-8); `sway` 0.5 px (0-2)

</td></tr>
</table>

## Reacting to typing

Factories on `BarkTypingReaction`. Every move except `nothing()` has one setting, `amount`.

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-typing-reaction-nothing.gif" width="400" alt="“Off to the laboratory!” types out, and the bubble stays still."></td><td>

**`nothing()`** The bubble ignores the typing.

**Settings:** none

</td></tr>
<tr><td width="400"><img src="images/move-typing-reaction-hop-each-word.gif" width="400" alt="As “Off to the laboratory!” types out, the bubble hops up a little as each word starts."></td><td>

**`hopEachWord()`** Hops up a little as each word starts.

**Settings:** `amount` 1 px (0.25-4)

</td></tr>
<tr><td width="400"><img src="images/move-typing-reaction-hop-each-letter.gif" width="400" alt="As “Off to the laboratory!” types out, the bubble flutters with every letter."></td><td>

**`hopEachLetter()`** Flutters with every letter.

**Settings:** `amount` 0.5 px (0.25-3)

</td></tr>
<tr><td width="400"><img src="images/move-typing-reaction-squash-each-word.gif" width="400" alt="As “Off to the laboratory!” types out, the bubble squashes down as each word starts, like a beat."></td><td>

**`squashEachWord()`** Squashes down as each word starts, like a beat.

**Settings:** `amount` 0.08, a fraction of the bubble's height (0.02-0.25)

</td></tr>
<tr><td width="400"><img src="images/move-typing-reaction-jolt-each-word.gif" width="400" alt="As “Off to the laboratory!” types out, the bubble jerks sideways as each word starts, one side then the other."></td><td>

**`joltEachWord()`** Jerks sideways as each word starts, alternating sides.

**Settings:** `amount` 1 px (0.25-4)

</td></tr>
</table>

## Emphasis

Factories on `BarkEmphasis`. This is what `<em>...</em>` does (see [Inline tags](modder-guide-02-text-and-tags.md#inline-tags)).

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-emphasis-nothing.gif" width="400" alt="“Off to the laboratory!” types out at an even pace, “laboratory” looking like the rest."></td><td>

**`nothing()`** Emphasised words look like the rest, and type at the normal speed.

**Settings:** none

</td></tr>
<tr><td width="400"><img src="images/move-emphasis-stretch.gif" width="400" alt="“Off to the laboratory!” types out with “laboratory” typed slowly and wide, the bubble widening with each letter, then the word snaps back."></td><td>

**`stretch()`** The word types out wide, and the bubble widens with each letter. Then it snaps back.

**Settings:** `width` 1.7, a multiple (1.1-3); `typingSpeed` 0.4, a multiple of the normal speed inside the word (0.1-1); `holdTicks` 20 (0-59) or `untilItGoes()`; `snapBack` 0.3 (0-0.8), how far each letter dips below its normal room on the way back, as a fraction of the stretch: (`width` − 1) × `snapBack`, never below no room

</td></tr>
<tr><td width="400"><img src="images/move-emphasis-swell.gif" width="400" alt="“Off to the laboratory!” types out with “laboratory” growing tall and wide and the bubble growing with it, then both settle back."></td><td>

**`swell()`** The word grows tall and wide, and the bubble grows with it. Then both settle back.

**Settings:** `size` 1.8, a multiple (1.1-3); `typingSpeed` 0.4 (0.1-1); `holdTicks` 20 (0-59) or `untilItGoes()`; `bounceBack` 0.3 (0-0.8), how far each letter dips below its normal room, across and up, on the way back, as a fraction of the swell: (`size` − 1) × `bounceBack`, never below no room

</td></tr>
<tr><td width="400"><img src="images/move-emphasis-stamp.gif" width="400" alt="“Off to the laboratory!” types out, each letter of “laboratory” slamming down big as the bubble jolts."></td><td>

**`stamp()`** Each letter slams down big, and the bubble jolts.

**Settings:** `size` 3, the size each letter starts at (1.5-5); `ticks` 4 (2-10); `typingSpeed` 0.3 (0.1-1); `jolt` 2 px (0-4)

</td></tr>
</table>

- Each emphasised letter grows over the 3 ticks after it is typed.
- `holdTicks` counts from 3 ticks after the word's last letter, and settling back then takes 6 ticks. `untilItGoes()` keeps the word big until the bubble leaves, and calling `holdTicks(...)` again clears it. `heldUntilItGoes()` tells which one is set.
- `swell` grows letters upward from the baseline, so the box grows taller as well as wider.
- A stretched word is laid out at most 4 times its normal width, and a swollen one at most 4 times its normal size: a larger `width` or `size` is held at 4. Stamp's starting `size` isn't held.

## Edge

Factories on `BarkEdge`. Its sizes are whole pixels (`int`), not `float`. The edge replaces the outline of the box but not the tail, and a thought keeps its dots. The shape still decides the tail, the size and the transparency, so an angry whisper is small, faint and spiky.

<table>
<tr><th>Move</th><th>What it does</th></tr>
<tr><td width="400"><img src="images/move-edge-plain.gif" width="400" alt="The bubble holding “Off to the laboratory!” keeps its plain outline, and nothing moves."></td><td>

**`plain()`** Each shape's own edge. A shout stays jagged.

**Settings:** none

</td></tr>
<tr><td width="400"><img src="images/move-edge-spiky.gif" width="400" alt="Sharp spikes all round the bubble holding “Off to the laboratory!” crackle."></td><td>

**`spiky()`** Sharp spikes all round. Flicker makes them crackle.

**Settings:** `size` 2 px (1-3); `gap` 6 px between spikes (3-12); `flicker` on, a `boolean`

</td></tr>
<tr><td width="400"><img src="images/move-edge-puffy.gif" width="400" alt="Round bumps like a cloud's line the bubble holding “Off to the laboratory!”, and hold still."></td><td>

**`puffy()`** Round bumps, like a cloud.

**Settings:** `size` 3 px (2-4)

</td></tr>
<tr><td width="400"><img src="images/move-edge-wobbly.gif" width="400" alt="The outline of the bubble holding “Off to the laboratory!” ripples."></td><td>

**`wobbly()`** The outline ripples.

**Settings:** `amount` 1 px (1-2); `speed` 1 a second (0.2-3)

</td></tr>
<tr><td width="400"><img src="images/move-edge-droopy.gif" width="400" alt="The bottom of the bubble holding “Off to the laboratory!” sags, its corners slump and a drip forms."></td><td>

**`droopy()`** The bottom sags, the corners slump and a drip forms.

**Settings:** `sag` 3 px (1-5); `drip` on, a `boolean`

</td></tr>
</table>

Barks draws a spike or bump `size`, a wobbly `amount` or a droopy `sag` above 16 px at 16, so a wild value can't ask for a huge bubble. `gap` has no such cap. Every style draws each edge in its own colours: the outline and the bands inside it follow the edge.

## How a line moves

1. The arriving move plays from the moment the bubble shows. A thinking pause's dots appear inside the arriving bubble.
2. Typing starts. With `unroll`, `unfold` and `puff`, it waits until the box is open. The server counts that wait, and the slower typing of an emphasised word, in the line's turn, so callbacks and the queue stay in step with what players see (see [A line's life](modder-guide-01-lines-and-speakers.md#a-lines-life)).
3. Each letter appears with the letters move. The text motion moves the letters already showing, and the bubble motion and typing reaction run alongside.
4. The line holds, then lingers for 80 ticks.
5. The leaving move plays.

A line that is cancelled (`Barks.stop`, a cancelled handle) or whose speaker is gone plays the emotion's leaving move from that moment. An interrupted line, or one pushed out by the per-speaker limit, fades out in 4 ticks instead, so the next line is not held up.

A line wraps at its resting sizes, so a bubble at rest looks the same with or without emphasis, and an emphasised word never moves to another row. While the word is big, its row is laid out at its current sizes, and the box may grow past 140 px.

Stacks make room for motion that lasts. The gap between a speaker's stacked bubbles (5 px) grows by how far each one's edge sticks out and how far its bubble motion and typing reactions reach, so they never touch. Arriving and leaving may pass over a neighbour for their few ticks.

A player with reduced motion on sees a still bubble, whatever the emotion says (see [Reduced motion](modder-guide-12-reference.md#reduced-motion)).

Previous: [Emotions and voices](modder-guide-03-emotions-and-voices.md) · [Contents](modder-guide.md) · Next: [Scenes](modder-guide-05-scenes.md)
