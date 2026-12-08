package net.slk.barks.api;

import static net.slk.barks.api.BarkLiveSource.Kind.CONVERSATION;
import static net.slk.barks.api.BarkLiveSource.Kind.SCENE;
import static net.slk.barks.api.BarkLiveSource.Kind.TRIGGER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/** A mod's live source, with no server: what it refuses straight away, and that a change needs a running server. */
class BarkLiveSourceTest {
    private static final JsonElement TRIGGER_JSON = JsonParser.parseString("""
            {"on": "right_click", "who": {"tag": "smith"}, "lines": ["Hello!"]}""");

    private static Identifier id(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }

    @Test
    void ofGivesOneSourceANamespace() {
        assertSame(BarkLiveSource.of("klatch"), BarkLiveSource.of("klatch"));
        assertEquals("klatch", BarkLiveSource.of("klatch").namespace());
    }

    @Test
    void ofRejectsReservedAndInvalidNamespaces() {
        assertThrows(IllegalArgumentException.class, () -> BarkLiveSource.of("minecraft"));
        assertThrows(IllegalArgumentException.class, () -> BarkLiveSource.of("barks"));
        assertThrows(IllegalArgumentException.class, () -> BarkLiveSource.of("Not Valid"));
        assertThrows(IllegalArgumentException.class, () -> BarkLiveSource.of(""));
        assertThrows(NullPointerException.class, () -> BarkLiveSource.of(null));
    }

    @Test
    void aChangeRejectsAnIdOutsideItsNamespace() {
        BarkLiveSource.Change change = BarkLiveSource.of("klatch").change();
        assertThrows(IllegalArgumentException.class, () -> change.put(TRIGGER, id("other", "t"), TRIGGER_JSON));
        assertThrows(IllegalArgumentException.class, () -> change.remove(CONVERSATION, id("other", "c")));
        assertThrows(IllegalArgumentException.class, () -> BarkLiveSource.of("klatch").remove(SCENE, id("other", "s")));
    }

    @Test
    void aChangeRejectsNullArguments() {
        BarkLiveSource.Change change = BarkLiveSource.of("klatch").change();
        Identifier id = id("klatch", "t");
        assertThrows(NullPointerException.class, () -> change.put(null, id, TRIGGER_JSON));
        assertThrows(NullPointerException.class, () -> change.put(TRIGGER, null, TRIGGER_JSON));
        assertThrows(NullPointerException.class, () -> change.put(TRIGGER, id, null));
        assertThrows(NullPointerException.class, () -> change.remove(null, id));
        assertThrows(NullPointerException.class, () -> change.remove(TRIGGER, null));
    }

    @Test
    void applyingWithNoServerThrows() {
        BarkLiveSource klatch = BarkLiveSource.of("klatch");
        Identifier id = id("klatch", "t");
        assertThrows(IllegalStateException.class, () -> klatch.put(TRIGGER, id, TRIGGER_JSON));
        assertThrows(IllegalStateException.class, () -> klatch.remove(TRIGGER, id));
        // An empty change needs a running server too, so a call off it is found before it has edits.
        assertThrows(IllegalStateException.class, () -> klatch.change().apply());
    }

    @Test
    void idsAreEmptyAtFirst() {
        BarkLiveSource fresh = BarkLiveSource.of("fresh_ns");
        for (BarkLiveSource.Kind kind : BarkLiveSource.Kind.values()) {
            assertTrue(fresh.ids(kind).isEmpty(), kind.name());
            assertThrows(UnsupportedOperationException.class, () -> fresh.ids(kind).add(id("fresh_ns", "x")));
        }
        assertTrue(fresh.json(TRIGGER, id("fresh_ns", "t")).isEmpty());
        assertTrue(fresh.json(TRIGGER, id("other", "t")).isEmpty());
    }
}
