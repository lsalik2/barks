package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.slk.barks.core.network.ServerHelloPayload;
import org.junit.jupiter.api.Test;

class BarkPicturesTest {
    private static Identifier id(String ns, String path) {
        return Identifier.fromNamespaceAndPath(ns, path);
    }

    @Test
    void aLargePictureIsKeptAndAskingTwiceIsFine() {
        Identifier item = id("picturestest", "scroll");
        assertTrue(!BarkPictures.usesLargePicture(item));
        BarkPictures.useLargePicture(item);
        BarkPictures.useLargePicture(item);
        assertTrue(BarkPictures.usesLargePicture(item));
        assertTrue(BarkPictures.largePictures().contains(item));
    }

    @Test
    void anIdOver128CharactersIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> BarkPictures.useLargePicture(id("picturestest", "x".repeat(ServerHelloPayload.MAX_ITEM_ID_LENGTH))));
    }

    @Test
    void the1025thItemIsRefused() {
        Set<Identifier> held = new HashSet<>();
        for (int i = 0; i < ServerHelloPayload.MAX_LARGE_ITEMS; i++) {
            held.add(id("full", "i" + i));
        }
        assertTrue(BarkPictures.refusal(id("full", "one_more"), held).isPresent());
        assertEquals(Optional.empty(), BarkPictures.refusal(id("full", "i0"), held));
    }
}
