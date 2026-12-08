package net.slk.barks.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.slk.barks.api.Barks;
import net.slk.barks.client.render.BubbleRenderState.Image;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.style.SkinPainter;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * The textures skinned bubbles are drawn from: a pool of slots, one for each skinned bubble being drawn, named
 * {@code barks:skin/<n>}. A slot's texture is sized in steps of {@link #STEP} pixels, at least its image's size, and the
 * bubble's look's image ({@link Painted#image}) is written into its top-left corner, in place, only when the look changes;
 * the bubble draws that corner. A texture is made again, bigger, only when an image outgrows it, so a bubble whose image
 * grows by a pixel, as a wobbly edge or a stretching word makes it, writes into the texture it has. The pool keeps no
 * image of its own: each write converts the look's own image into one scratch buffer every write shares, and the GPU
 * backend copies it out before the write returns. The buffer is kept for the next write, so it holds the last image
 * written until then, and it grows only as an image needs, to at most the largest image a skin paints
 * ({@link #grownScratch}). Textures follow the bubbles drawn, never the looks kept ({@link LookCache}), so a crowd of
 * skinned bubbles holds one texture each, whatever looks they go through.
 *
 * <p>A slot whose bubble wasn't drawn since the last tick goes back to the pool, lowest first, and is handed on to the next
 * bubble that needs one, so the pool makes no more ids than there were bubbles drawn between two ticks. A bubble that has
 * gone holds its slot until the next tick, so a crowd in which one bubble comes as another goes, each tick, makes one more
 * id than it draws at once. A free slot keeps its texture, in case the next image fits, and the texture is freed at the
 * {@link #FREE_TICKS}th tick since the slot was last drawn from ({@link #releaseUnkept}). Slots are given back, and free
 * slots' textures freed, only in the client tick, between frames, each once, and so is every texture when the skins
 * reload, on a new level and on a disconnect ({@link #releaseAll}). The one texture closed inside a frame is a grown
 * slot's old one, below.
 *
 * <p>One texture is closed inside a frame: a grown slot's old one. When an image outgrows its slot's texture,
 * {@link #slotFor} registers a bigger texture under the slot's id, and the uploader closes the old one there and
 * then, while the frame's bubbles are being made ready. That is safe:
 * <ul>
 * <li>each owner's slot is resolved once a frame, when its render state is made, before any of the frame's draws, and a
 * slot never changes owner within a frame, so no draw of this frame reads the old texture;</li>
 * <li>on Vulkan, closing a texture queues its destruction ({@code queueForDestroy}) until the frames already sent with it
 * are done;</li>
 * <li>on OpenGL, deleting a texture leaves it to the driver, which keeps it until the commands already sent with it are
 * done.</li>
 * </ul>
 * It is used on the client thread only.
 */
public final class SkinTextures {
    /**
     * How many ticks a slot keeps its texture after it was last drawn from: free by then, the texture is freed, and until
     * then it is kept in case the slot is handed on.
     */
    static final int FREE_TICKS = 100;
    /** A slot's texture's width and height are multiples of this, in pixels. */
    static final int STEP = 16;
    /**
     * The most bytes the scratch buffer every write goes through grows to: the largest image a skin paints,
     * {@link SkinPainter#MAX_IMAGE} squared pixels of 4 bytes, 1 MiB.
     */
    static final int MAX_SCRATCH = 4 * SkinPainter.MAX_IMAGE * SkinPainter.MAX_IMAGE;
    /** The pool the game draws from, on the GPU through the texture manager. */
    private static final SkinTextures SHARED = new SkinTextures(new GameUploader());

    private final Uploader uploader;
    /** Every slot made, by its number: as many as were ever drawn from at once. */
    private final List<Slot> slots = new ArrayList<>();
    /** The numbers of the slots no owner holds. */
    private final BitSet free = new BitSet();
    /** Each owner's slot. */
    private final Map<Object, Slot> owned = new IdentityHashMap<>();
    /** The ticks so far. */
    private long ticks;
    /** Whether a frame was read since the last tick: a tick with no frame before it, as when the game lags, frees nothing. */
    private boolean framed;
    /** The generation of the skins the textures were made from ({@link #tick}). */
    private long generation;

    /**
     * A slot's texture as a bubble draws from it this frame: its image is in the top-left corner, as many pixels as the
     * image has.
     *
     * @param id     the slot's id, {@code barks:skin/<n>}
     * @param width  the texture's width, a multiple of {@link #STEP} and at least the image's
     * @param height the texture's height, a multiple of {@link #STEP} and at least the image's
     */
    public record Texture(Identifier id, int width, int height) {
        /** Refuses a missing id. */
        public Texture {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * What the pool asks of the GPU: the game's textures, or a fake in tests.
     */
    interface Uploader {
        /**
         * Makes an empty texture of a size under an id, in place of any texture the id had, which this closes.
         *
         * @param id     the slot's id
         * @param width  the texture's width
         * @param height the texture's height
         */
        void register(Identifier id, int width, int height);

        /**
         * Writes an image into the top-left corner of the texture an id has, which is at least the image's size.
         *
         * @param id     the slot's id
         * @param width  the image's width
         * @param height the image's height
         * @param argb   its pixels row by row, as 0xAARRGGBB with straight alpha
         */
        void upload(Identifier id, int width, int height, int[] argb);

        /**
         * Frees the texture an id has.
         *
         * @param id the slot's id
         */
        void release(Identifier id);
    }

    /**
     * A pool that asks this of the GPU.
     *
     * @param uploader what makes, writes and frees the textures
     */
    SkinTextures(Uploader uploader) {
        this.uploader = Objects.requireNonNull(uploader, "uploader");
    }

    /**
     * Returns the pool the game's bubbles are drawn from.
     *
     * @return the shared pool
     */
    public static SkinTextures shared() {
        return SHARED;
    }

    /**
     * Gives an owner its slot, for this frame: the one it holds, or else the lowest free one, or else a new one. It writes
     * the look's image into the slot's texture when the look isn't the one last written there, and marks the owner drawn.
     * An image bigger than the slot's texture, either way, has a texture made for it first, as big as the old one and the
     * image both, rounded up to {@link #STEP}s, under the slot's id, which closes the old one (see the class's notes on why
     * that is safe mid-frame).
     *
     * @param owner what the slot is for: what is kept of one bubble
     * @param look  the bubble's look, which has an image with a row or more
     * @return the slot's texture, whose top-left corner holds the look's image
     */
    Texture slotFor(Object owner, Painted look) {
        Slot slot = owned.get(owner);
        if (slot == null) {
            int number = free.nextSetBit(0);
            if (number < 0) {
                number = slots.size();
                slots.add(new Slot(number));
            } else {
                free.clear(number);
            }
            slot = slots.get(number);
            owned.put(owner, slot);
        }
        slot.kept = true;
        slot.drawnAt = ticks;
        framed = true;
        if (slot.look != look) {
            Image image = Objects.requireNonNull(look.image(), "a look painted as an image");
            if (slot.texture == null || image.width() > slot.texture.width() || image.height() > slot.texture.height()) {
                int width = stepped(Math.max(image.width(), slot.texture == null ? 0 : slot.texture.width()));
                int height = stepped(Math.max(image.height(), slot.texture == null ? 0 : slot.texture.height()));
                uploader.register(slot.id, width, height);
                slot.texture = new Texture(slot.id, width, height);
            }
            uploader.upload(slot.id, image.width(), image.height(), image.argb());
            slot.look = look;
        }
        return slot.texture;
    }

    /** A size rounded up to a whole number of {@link #STEP}s, at least one. */
    static int stepped(int size) {
        return Math.max(1, (size + STEP - 1) / STEP) * STEP;
    }

    /**
     * Returns how big the scratch buffer grows to when a write needs more than it holds: twice as big, so a few writes of
     * growing images make few buffers, but no bigger than {@link #MAX_SCRATCH}, and at least as big as the write.
     *
     * @param capacity how many bytes it holds
     * @param bytes    how many the write needs, more than that
     * @return how many it is grown to hold
     */
    static int grownScratch(int capacity, int bytes) {
        return Math.max(bytes, Math.min(2 * capacity, MAX_SCRATCH));
    }

    /**
     * Notes that a frame was read: run once a frame, after its bubbles have their slots, so the next tick hands back the
     * slots of the bubbles it didn't draw.
     */
    void frame() {
        framed = true;
    }

    /**
     * Runs at the end of each client tick: frees every texture when the skins have reloaded since the last tick, then hands
     * back the slots of the bubbles not drawn ({@link #releaseUnkept}).
     *
     * @param skinsGeneration the current skins' {@link net.slk.barks.client.skin.Skins#generation}
     */
    public void tick(long skinsGeneration) {
        if (skinsGeneration != generation) {
            generation = skinsGeneration;
            releaseAll();
        }
        releaseUnkept();
    }

    /**
     * A tick of the pool: hands back to the pool the slot of every owner not drawn since the last tick, keeping its
     * texture, and frees the texture of every free slot at the {@link #FREE_TICKS}th tick since it was last drawn from.
     * When no frame was read since the last tick, as when two ticks run between frames, no slot is handed back: no frame
     * has said which owners are gone.
     */
    void releaseUnkept() {
        ticks++;
        if (framed) {
            framed = false;
            for (Iterator<Slot> it = owned.values().iterator(); it.hasNext(); ) {
                Slot slot = it.next();
                if (slot.kept) {
                    slot.kept = false;
                    continue;
                }
                it.remove();
                slot.look = null;
                free.set(slot.number);
            }
        }
        for (int number = free.nextSetBit(0); number >= 0; number = free.nextSetBit(number + 1)) {
            Slot slot = slots.get(number);
            if (slot.texture != null && ticks - slot.drawnAt >= FREE_TICKS) {
                release(slot);
            }
        }
    }

    /**
     * Frees every texture and hands every slot back to the pool, keeping their ids: when the skins reload, on a new level
     * and on a disconnect. A bubble still showing is given a slot again, and its image written again, the next time it is
     * drawn. Runs between frames.
     */
    public void releaseAll() {
        owned.clear();
        for (Slot slot : slots) {
            if (slot.texture != null) {
                release(slot);
            }
            slot.look = null;
            slot.kept = false;
        }
        free.set(0, slots.size());
        framed = false;
    }

    private void release(Slot slot) {
        uploader.release(slot.id);
        slot.texture = null;
    }

    /** A slot of the pool: its number and id, and what its texture holds. */
    private static final class Slot {
        final int number;
        final Identifier id;
        /** The texture the id has, and its size; null while it has none. */
        @Nullable Texture texture;
        /** The look whose image the texture holds; null while the slot is free. */
        @Nullable Painted look;
        /** Whether its owner was drawn since the last tick. */
        boolean kept;
        /** The ticks there had been when it was last drawn from: the first tick after that is the first it wasn't. */
        long drawnAt;

        Slot(int number) {
            this.number = number;
            this.id = Identifier.fromNamespaceAndPath(Barks.MOD_ID, "skin/" + number);
        }
    }

    /**
     * The game's textures: each a texture of its own, with no pixels on the CPU, its sampling nearest, which the texture
     * manager hands out under the slot's id but never closes ({@link ExternalTextureProvider}): the uploader closes it when
     * the id gets another or is released. Every image is written through one direct buffer, grown as an image needs
     * ({@link SkinTextures#grownScratch}) and reused for the next write: the GPU backend copies the pixels out of it before
     * the write returns, and it holds them only until the next write.
     */
    private static final class GameUploader implements Uploader {
        private final Map<Identifier, TextureResources> textures = new HashMap<>();
        /** The buffer every write goes through, as RGBA bytes; at most {@link SkinTextures#MAX_SCRATCH} bytes. */
        private ByteBuffer scratch = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder());

        @Override
        public void register(Identifier id, int width, int height) {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture gpuTexture = device.createTexture(() -> "barks skin", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            TextureResources texture = new TextureResources(gpuTexture, device.createTextureView(gpuTexture),
                    RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
            Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
            TextureResources old = textures.put(id, texture);
            if (old != null) {
                old.close(); // the texture the id had
            }
        }

        @Override
        public void upload(Identifier id, int width, int height, int[] argb) {
            TextureResources texture = Objects.requireNonNull(textures.get(id), "a texture to write into");
            int bytes = 4 * argb.length;
            if (scratch.capacity() < bytes) {
                scratch = ByteBuffer.allocateDirect(grownScratch(scratch.capacity(), bytes)).order(ByteOrder.nativeOrder());
            }
            // each pixel as the texture's RGBA bytes: one int in the native order, as a native image holds it
            ByteBuffer pixels = scratch.clear().limit(bytes);
            long address = MemoryUtil.memAddress(pixels);
            for (int i = 0; i < argb.length; i++) {
                MemoryUtil.memPutInt(address + 4L * i, ARGB.toABGR(argb[i]));
            }
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture.texture(), pixels, 0, 0, 0, 0, width,
                    height);
        }

        @Override
        public void release(Identifier id) {
            Minecraft.getInstance().getTextureManager().release(id);
            TextureResources texture = textures.remove(id);
            if (texture != null) {
                texture.close();
            }
        }
    }
}
