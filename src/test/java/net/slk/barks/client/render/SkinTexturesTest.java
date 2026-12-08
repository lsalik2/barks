package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.skin.SkinStyle;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.SkinPainter;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import org.junit.jupiter.api.Test;

/**
 * The pool of textures skinned bubbles are drawn from: one slot for each bubble drawn, its texture sized in steps of 16 and
 * written in place as its look changes, made bigger only when an image outgrows it; a slot is handed on once its bubble is
 * gone, and its texture freed, once, after 100 ticks free, only in the client tick.
 */
class SkinTexturesTest {
    private final Recorder gpu = new Recorder();
    private final SkinTextures textures = new SkinTextures(gpu);

    @Test
    void aTextureIsSizedInStepsAndWrittenInPlace() {
        Object owner = new Object();
        SkinTextures.Texture texture = textures.slotFor(owner, look(4, 3));
        assertEquals(new SkinTextures.Texture(id(0), 16, 16), texture, "16 by 16 for a 4 by 3 image");
        assertEquals(List.of("register " + id(0) + " 16x16", "upload " + id(0) + " 4x3"), gpu.calls);
        assertEquals(texture, textures.slotFor(owner, look(16, 16)), "an image that fits is written into it");
        assertEquals(new SkinTextures.Texture(id(0), 32, 16), textures.slotFor(owner, look(17, 2)),
                "one a pixel wider makes it a step wider");
        assertEquals(new SkinTextures.Texture(id(0), 32, 32), textures.slotFor(owner, look(3, 20)),
                "and it never shrinks: as wide as before, and a step taller");
        assertEquals(List.of("register " + id(0) + " 16x16", "upload " + id(0) + " 4x3", "upload " + id(0) + " 16x16",
                "register " + id(0) + " 32x16", "upload " + id(0) + " 17x2", "register " + id(0) + " 32x32",
                "upload " + id(0) + " 3x20"), gpu.calls);
        assertTrue(gpu.releases().isEmpty(), "the old texture is never freed apart: registering over it closes it");
        assertEquals(16, SkinTextures.stepped(1));
        assertEquals(16, SkinTextures.stepped(16));
        assertEquals(512, SkinTextures.stepped(512));
    }

    @Test
    void anUnchangedLookIsNotWrittenAgain() {
        Object owner = new Object();
        Painted look = look(6, 2);
        SkinTextures.Texture texture = textures.slotFor(owner, look);
        for (int frame = 0; frame < 50; frame++) {
            assertEquals(texture, textures.slotFor(owner, look));
            textures.frame();
            if (frame % 3 == 0) {
                textures.releaseUnkept();
            }
        }
        assertEquals(List.of("register " + id(0) + " 16x16", "upload " + id(0) + " 6x2"), gpu.calls,
                "nothing more is sent while the look stays the same");
    }

    @Test
    void slotsAreHandedOnAndNoMoreThanAreDrawnAtOnce() {
        // A crowd churning: each tick one bubble leaves and a new one comes, 200 bubbles in all, 5 at once. A slot whose
        // bubble left is handed on, texture and all, at the first tick it wasn't drawn since: between that and the tick
        // before, the one that left still holds it, so 6 are held at once.
        List<Object> live = new ArrayList<>();
        int made = 0;
        while (made < 200) {
            while (live.size() < 5) {
                live.add(new Object());
                made++;
            }
            for (int frame = 0; frame < 3; frame++) {
                for (Object owner : live) {
                    textures.slotFor(owner, look(8, 8));
                }
                textures.frame();
            }
            textures.releaseUnkept();
            live.removeFirst();
        }
        assertEquals(Set.of(id(0), id(1), id(2), id(3), id(4), id(5)), gpu.registered(), "the lowest ids, handed on");
        assertEquals(6, gpu.calls.stream().filter(call -> call.startsWith("register ")).count(),
                "each texture made once, and written into by each bubble it is handed to");
    }

    @Test
    void aSlotsTextureIsFreedAtTheHundredthTickSinceItWasDrawnFrom() {
        Object gone = new Object();
        SkinTextures.Texture goneTexture = textures.slotFor(gone, look(4, 4));
        Object newcomer = new Object();
        SkinTextures.Texture newTexture = textures.slotFor(newcomer, look(4, 4));
        assertNotEquals(goneTexture.id(), newTexture.id(), "a slot not yet handed back isn't handed on");
        textures.frame();
        textures.releaseUnkept();
        textures.slotFor(newcomer, look(4, 4)); // the newcomer's last draw
        textures.frame();
        textures.releaseUnkept(); // the first tick since; the gone bubble's slot is free now
        Object third = new Object();
        assertEquals(goneTexture, textures.slotFor(third, look(5, 4)), "the freed slot is the lowest, and handed on");
        assertEquals("upload " + goneTexture.id() + " 5x4", gpu.calls.getLast(), "written into, as the image fits");
        // the newcomer's slot, free from the next tick on, keeps its texture until the 100th tick since its last draw
        for (int tick = 2; tick < SkinTextures.FREE_TICKS; tick++) {
            textures.slotFor(third, look(5, 4));
            textures.frame();
            textures.releaseUnkept();
        }
        assertEquals(List.of(), gpu.releases(), "99 ticks since its last draw, it is kept");
        textures.slotFor(third, look(5, 4));
        textures.frame();
        textures.releaseUnkept();
        assertEquals(List.of(newTexture.id()), gpu.releases(), "at the 100th, in the tick, its texture is freed");
        assertEquals(newTexture.id(), textures.slotFor(new Object(), look(4, 4)).id(), "the id is reused");
        assertEquals("upload " + newTexture.id() + " 4x4", gpu.calls.getLast(), "with a new texture");
        assertEquals("register " + newTexture.id() + " 16x16", gpu.calls.get(gpu.calls.size() - 2));
    }

    @Test
    void aTickWithNoFrameBeforeItHandsNothingBack() {
        // The game lagging: two ticks run between two frames. The second has seen no frame, so it can't tell who is gone.
        Object owner = new Object();
        Painted look = look(4, 4);
        SkinTextures.Texture texture = textures.slotFor(owner, look);
        textures.frame();
        textures.releaseUnkept();
        textures.releaseUnkept();
        assertEquals(texture, textures.slotFor(owner, look));
        assertEquals(2, gpu.calls.size(), "the owner kept its slot, and its image is already there");
        textures.frame();
        textures.releaseUnkept();
        textures.frame(); // a frame without the owner
        textures.releaseUnkept();
        assertEquals(texture, textures.slotFor(new Object(), look), "the frame that left it out handed its slot on");
    }

    @Test
    void aReloadFreesEveryTextureOnce() {
        Object first = new Object();
        Object second = new Object();
        Object third = new Object();
        SkinTextures.Texture a = textures.slotFor(first, look(4, 4));
        SkinTextures.Texture b = textures.slotFor(second, look(4, 4));
        SkinTextures.Texture c = textures.slotFor(third, look(4, 4));
        textures.frame();
        textures.tick(0);
        textures.slotFor(first, look(4, 4));
        textures.slotFor(second, look(4, 4));
        textures.frame();
        textures.tick(0); // the third's slot is free, its texture kept
        assertEquals(List.of(), gpu.releases());
        textures.tick(1); // the skins reloaded
        assertEquals(Set.of(a.id(), b.id(), c.id()), Set.copyOf(gpu.releases()), "every texture is freed, the free slot's too");
        assertEquals(3, gpu.releases().size(), "each once");
        assertEquals(a.id(), textures.slotFor(second, look(4, 4)).id(), "every slot is free again, the lowest first");
        assertEquals("register " + a.id() + " 16x16", gpu.calls.get(gpu.calls.size() - 2), "with a new texture");
        textures.releaseAll(); // as on a new level or a disconnect
        assertEquals(List.of(a.id(), b.id(), c.id(), a.id()), gpu.releases());
        textures.releaseAll();
        assertEquals(4, gpu.releases().size(), "a texture already freed isn't freed again");
    }

    @Test
    void theScratchBufferGrowsToAtMostTheLargestImage() {
        // Every write goes through one buffer, doubled as an image needs: from over half the largest image, doubling would
        // give just under 2 MiB, which no image needs.
        int largest = 4 * SkinPainter.MAX_IMAGE * SkinPainter.MAX_IMAGE;
        assertEquals(1024 * 1024, largest, "the largest image, 512 by 512 pixels of 4 bytes, takes 1 MiB");
        assertEquals(largest, SkinTextures.grownScratch(largest / 2 + 4, largest / 2 + 8), "stopped at the largest image");
        assertEquals(largest, SkinTextures.grownScratch(largest - 4, largest), "and grown to it");
        assertEquals(2048, SkinTextures.grownScratch(1024, 1028), "doubled below that");
        assertEquals(5000, SkinTextures.grownScratch(1024, 5000), "or grown to the image, if that's more");
        assertEquals(64, SkinTextures.grownScratch(0, 64), "from nothing, to the image");
    }

    @Test
    void thirtySkinnedBubblesHoldThirtyTexturesWhateverTheirLooks() {
        // 30 bubbles in the animated sign saying lines of 30 widths, each drawn each tick through 3 rounds of their 120
        // pictures, then gone
        SkinStyle sign = LookCacheTest.animatedSign();
        BarkEdge dizzy = BarkEmotions.DIZZY.edge();
        LookCache looks = new LookCache();
        List<Object> bubbles = new ArrayList<>();
        for (int bubble = 0; bubble < 30; bubble++) {
            bubbles.add(new Object());
        }
        Map<Identifier, Integer> madeAt = new HashMap<>();
        int uploads = 0;
        int seen = 0;
        for (int t = 0; t < 3 * 120; t++) {
            Set<Identifier> drawn = new HashSet<>();
            for (int bubble = 0; bubble < 30; bubble++) {
                BubbleBox box = LookCacheTest.box(dizzy, 82 + 2 * bubble, t, sign);
                Painted look = looks.get(LookCache.key(sign, box, true, false, 0, null),
                        () -> BubbleRenderer.paint(sign, box, true, false, 0, null));
                SkinTextures.Texture texture = textures.slotFor(bubbles.get(bubble), look);
                Image image = look.image();
                assertTrue(image.width() <= texture.width() && image.height() <= texture.height(), "the image fits");
                drawn.add(texture.id());
            }
            assertEquals(30, drawn.size(), "a slot for each bubble");
            for (String call : gpu.calls.subList(seen, gpu.calls.size())) {
                if (call.startsWith("register ")) {
                    madeAt.put(gpu.id(call), t);
                } else if (call.startsWith("upload ")) {
                    uploads++;
                }
            }
            seen = gpu.calls.size();
            textures.frame();
            textures.tick(0); // after the last round's last draw, the first tick since
        }
        long made = gpu.calls.stream().filter(call -> call.startsWith("register ")).count();
        assertEquals(30, gpu.registered().size(), "30 ids");
        int resizes = (int) made - 30;
        assertTrue(resizes >= 0 && resizes < 30, "30 textures, and " + resizes + " made again a step bigger");
        assertTrue(madeAt.values().stream().allMatch(t -> t < 120),
                "none made after the first round: each slot's texture is big enough for its bubble's pictures " + madeAt);
        assertEquals(30 * 3 * 120, uploads, "each bubble's picture written into its slot as it changes, each tick");
        // gone: frames go on without them
        for (int tick = 2; tick < SkinTextures.FREE_TICKS; tick++) {
            textures.frame();
            textures.tick(0);
        }
        assertEquals(List.of(), gpu.releases(), "nothing is freed in the 99 ticks after the last draw");
        textures.frame();
        textures.tick(0);
        assertEquals(gpu.registered(), Set.copyOf(gpu.releases()), "then, at the 100th, every texture is freed");
        assertEquals(30, gpu.releases().size(), "each once");
        for (int tick = 0; tick < 300; tick++) {
            textures.frame();
            textures.tick(0);
        }
        textures.releaseAll();
        assertEquals(30, gpu.releases().size(), "and never again");
    }

    private static Identifier id(int n) {
        return Identifier.fromNamespaceAndPath("barks", "skin/" + n);
    }

    /** A look painted as an image {@code width} by {@code height}, a new one each call. */
    private static Painted look(int width, int height) {
        Image image = new Image(0, 0, width, height, new int[width * height]);
        BubbleBox box = BubbleBox.of(1, 1, BarkShape.SPEECH, false, OptionalInt.empty(), 0.35f);
        return new Painted(Styles.of(BubbleStyleKind.DEFAULT), box, List.of(), image, List.of(), width, height, height, 0,
                width / 2, 0, 0, 0xFF000000, false, true, null, 0, 0, 0xFF000000, false, 0);
    }

    /** Records what the pool asks of the GPU, each call as {@code "<what> <id> <width>x<height>"}. */
    static final class Recorder implements SkinTextures.Uploader {
        final List<String> calls = new ArrayList<>();
        /** Each id's texture's size, while it has one. */
        private final Map<Identifier, int[]> sizes = new HashMap<>();

        @Override
        public void register(Identifier id, int width, int height) {
            assertTrue(width % SkinTextures.STEP == 0 && height % SkinTextures.STEP == 0, width + "x" + height);
            sizes.put(id, new int[] {width, height});
            calls.add("register " + id + " " + width + "x" + height);
        }

        @Override
        public void upload(Identifier id, int width, int height, int[] argb) {
            assertEquals(width * height, argb.length);
            int[] size = sizes.get(id);
            assertTrue(size != null && width <= size[0] && height <= size[1], "a " + width + "x" + height + " image fits");
            calls.add("upload " + id + " " + width + "x" + height);
        }

        @Override
        public void release(Identifier id) {
            assertTrue(sizes.remove(id) != null, "a texture to free under " + id);
            calls.add("release " + id);
        }

        /** The ids freed, in order. */
        List<Identifier> releases() {
            return ids("release ");
        }

        /** Every id a texture was made under. */
        Set<Identifier> registered() {
            return Set.copyOf(ids("register "));
        }

        /** The id a call names. */
        Identifier id(String call) {
            return Identifier.parse(call.split(" ")[1]);
        }

        private List<Identifier> ids(String what) {
            return calls.stream().filter(call -> call.startsWith(what)).map(this::id).toList();
        }
    }
}
