package net.slk.barks.core.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.slk.barks.api.BarkShape;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.TagKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigFilesTest {
    @TempDir Path dir;

    @Test
    void missingFileIsCreatedWithDefaults() throws IOException {
        Path file = dir.resolve("barks-client.json");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new);
        assertEquals(0.35, config.darkness);
        assertEquals(BubbleStyleKind.DEFAULT, config.style);
        assertTrue(Files.exists(file));
        assertTrue(Files.readString(file).contains("\"darkness\": 0.35"));
    }

    @Test
    void invalidJsonKeepsTheFileAndUsesDefaults() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{not json");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new);
        assertEquals(0.35, config.darkness);
        assertEquals("{not json", Files.readString(file));
    }

    @Test
    void unknownKeysAreIgnored() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"darkness\":0.5,\"sparkles\":true}");
        assertEquals(0.5, ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).darkness);
    }

    @Test
    void outOfRangeValuesAreClamped() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"darkness\":3,\"bubblesPerSpeaker\":0}");
        ClientConfig config =
                ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(1.0, config.darkness);
        assertEquals(1, config.bubblesPerSpeaker);
    }

    @Test
    void oldFileGetsDefaultBubbleSize() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"style\": \"SILVER\", \"darkness\": 0.5}");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(ClientConfig.DEFAULT_BUBBLE_SIZE, config.bubbleSize, "a file from before the option has the default size");
        assertEquals(0.75, ClientConfig.DEFAULT_BUBBLE_SIZE, "three quarters of a name tag's size");
        assertEquals(BubbleStyleKind.SILVER, config.style);
    }

    @Test
    void bubbleSizeIsClamped() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"bubbleSize\": 0.1}");
        assertEquals(0.5, ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().bubbleSize);
        Files.writeString(file, "{\"bubbleSize\": 9}");
        assertEquals(1.5, ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().bubbleSize);
        Files.writeString(file, "{\"bubbleSize\": 1.2}");
        assertEquals(1.2, ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().bubbleSize);
        Files.writeString(file, "{\"bubbleSize\": NaN}");
        assertEquals(ClientConfig.DEFAULT_BUBBLE_SIZE,
                ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().bubbleSize, "NaN is the default");
    }

    @Test
    void theDistanceFadeIsOnFrom8BlocksTo35PercentAndClampedOnLoad() throws IOException {
        ClientConfig defaults = new ClientConfig();
        assertTrue(defaults.distanceFade);
        assertEquals(8, defaults.fadeStart);
        assertEquals(0.35, defaults.farOpacity);
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"style\": \"PIXEL\"}");
        ClientConfig old = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertTrue(old.distanceFade, "a file from before the options has the fade on");
        assertEquals(8, old.fadeStart);
        assertEquals(0.35, old.farOpacity);
        Files.writeString(file, "{\"fadeStart\": 2, \"farOpacity\": 0}");
        ClientConfig low = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(4, low.fadeStart);
        assertEquals(0.1, low.farOpacity);
        Files.writeString(file, "{\"fadeStart\": 50, \"farOpacity\": 2}");
        ClientConfig high = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(32, high.fadeStart);
        assertEquals(1, high.farOpacity);
        Files.writeString(file, "{\"fadeStart\": NaN, \"farOpacity\": Infinity}");
        ClientConfig nonFinite = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(8, nonFinite.fadeStart, "NaN is the default");
        assertEquals(0.35, nonFinite.farOpacity, "infinity is the default");
        Files.writeString(file, "{\"distanceFade\": false, \"fadeStart\": 12.5, \"farOpacity\": 0.6}");
        ClientConfig set = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertFalse(set.distanceFade);
        assertEquals(12.5, set.fadeStart, "a value in range stays as it is");
        assertEquals(0.6, set.farOpacity);
        ConfigFiles.save(file, set);
        ClientConfig again = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertFalse(again.distanceFade, "and round-trips");
        assertEquals(12.5, again.fadeStart);
        assertEquals(0.6, again.farOpacity);
    }

    @Test
    void serverRangesHaveSpecDefaults() {
        ServerConfig config = new ServerConfig();
        assertEquals(64, config.range(BarkShape.SHOUT));
        assertEquals(8, config.range(BarkShape.WHISPER));
    }

    @Test
    void saveThenLoadRoundTrips() {
        Path file = dir.resolve("barks-client.json");
        ClientConfig saved = new ClientConfig();
        saved.style = BubbleStyleKind.PIXEL;
        saved.copyToChat = true;
        saved.maxRange = 12.5;
        ConfigFiles.save(file, saved);
        ClientConfig loaded = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new);
        assertEquals(BubbleStyleKind.PIXEL, loaded.style);
        assertTrue(loaded.copyToChat);
        assertEquals(12.5, loaded.maxRange);
    }

    @Test
    void nameTabsDefaultOnAndRoundTrip() throws IOException {
        assertTrue(new ClientConfig().nameTabs);
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"style\": \"PIXEL\"}");
        assertTrue(ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().nameTabs,
                "a file from before the option shows them");
        ClientConfig saved = new ClientConfig();
        saved.nameTabs = false;
        ConfigFiles.save(file, saved);
        assertTrue(Files.readString(file).contains("\"nameTabs\": false"), Files.readString(file));
        assertFalse(ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().nameTabs);
    }

    @Test
    void brokenFileIsCopiedAside() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{not json");
        ConfigFiles.load(file, ClientConfig.class, ClientConfig::new);
        assertEquals("{not json", Files.readString(dir.resolve("barks-client.json.broken")));
        assertEquals("{not json", Files.readString(file));
    }

    @Test
    void wrongTypesAreTreatedAsBroken() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"darkness\":\"dark\"}");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new);
        assertEquals(0.35, config.darkness);
        assertTrue(Files.exists(dir.resolve("barks-client.json.broken")));
    }

    @Test
    void saveLeavesNoTempFiles() throws IOException {
        ConfigFiles.save(dir.resolve("barks-client.json"), new ClientConfig());
        try (var files = Files.list(dir)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void nonFiniteClientValuesFallBackToDefaults() {
        ClientConfig config = new ClientConfig();
        config.darkness = Double.NaN;
        config.maxRange = Double.POSITIVE_INFINITY;
        config.sanitized();
        assertEquals(0.35, config.darkness);
        assertEquals(0, config.maxRange);
        config.darkness = Double.NEGATIVE_INFINITY;
        config.maxRange = Double.NaN;
        config.sanitized();
        assertEquals(0.35, config.darkness);
        assertEquals(0, config.maxRange);
    }

    @Test
    void nonFiniteServerRangesFallBackToDefaults() {
        ServerConfig config = new ServerConfig();
        config.ranges.speech = Double.NaN;
        config.ranges.thought = Double.NEGATIVE_INFINITY;
        config.ranges.shout = Double.POSITIVE_INFINITY;
        config.ranges.whisper = 4;
        config.sanitized();
        assertEquals(24, config.range(BarkShape.SPEECH));
        assertEquals(24, config.range(BarkShape.THOUGHT));
        assertEquals(64, config.range(BarkShape.SHOUT));
        assertEquals(4, config.range(BarkShape.WHISPER));
    }

    @Test
    void nanAndInfinityInAFileParseAndAreReset() throws IOException {
        Path client = dir.resolve("barks-client.json");
        Files.writeString(client, "{\"darkness\":NaN,\"maxRange\":Infinity}");
        ClientConfig clientConfig = ConfigFiles.load(client, ClientConfig.class, ClientConfig::new).sanitized();
        assertFalse(Files.exists(dir.resolve("barks-client.json.broken")), "Gson parses NaN and Infinity, so the file is not broken");
        assertEquals(0.35, clientConfig.darkness);
        assertEquals(0, clientConfig.maxRange);
        Path server = dir.resolve("barks-server.json");
        Files.writeString(server, "{\"ranges\":{\"speech\":NaN,\"shout\":-Infinity}}");
        ServerConfig serverConfig = ConfigFiles.load(server, ServerConfig.class, ServerConfig::new).sanitized();
        assertEquals(24, serverConfig.range(BarkShape.SPEECH));
        assertEquals(64, serverConfig.range(BarkShape.SHOUT));
    }

    @Test
    void aSaveThatCannotSerializeLogsAndKeepsTheFile() throws IOException {
        Path file = dir.resolve("barks-client.json");
        ConfigFiles.save(file, new ClientConfig());
        String before = Files.readString(file);
        ClientConfig unsavable = new ClientConfig();
        unsavable.darkness = Double.NaN; // Gson refuses to write NaN
        assertDoesNotThrow(() -> ConfigFiles.save(file, unsavable));
        assertEquals(before, Files.readString(file));
        try (var files = Files.list(dir)) {
            assertEquals(1, files.count(), "no temp file is left behind");
        }
    }

    @Test
    void aConfigWithoutKindColorsGetsTheDefaults() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"style\": \"PIXEL\"}");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(KindColors.DEFAULTS, config.kindColors);
        assertEquals(BubbleStyleKind.PIXEL, config.style);
    }

    @Test
    void aConfigNamingTheRemovedNameTagStyleLoadsAsDefault() throws IOException {
        assertStyleLoadsAsDefault("NAME_TAG");
    }

    @Test
    void aConfigNamingAnUnknownStyleLoadsAsDefault() throws IOException {
        assertStyleLoadsAsDefault("BOGUS");
    }

    /** A file naming {@code style} loads with the Default style and keeps its other settings. */
    private void assertStyleLoadsAsDefault(String style) throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"style\": \"" + style + "\", \"darkness\": 0.6}");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals(BubbleStyleKind.DEFAULT, config.style, style);
        assertEquals(0.6, config.darkness, style + ": the file isn't broken, so its other settings stay");
        assertFalse(Files.exists(dir.resolve("barks-client.json.broken")), style);
    }

    @Test
    void aBadKindColourFallsBackToItsKindsDefault() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"kindColors\": {\"item\": \"NOPE\", \"danger\": \"GOLD\"}}");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertFalse(Files.exists(dir.resolve("barks-client.json.broken")), "a misspelled colour doesn't make the file broken");
        assertEquals(NamedColor.AQUA, config.kindColors.item());
        assertEquals(NamedColor.GOLD, config.kindColors.danger());
        assertEquals(KindColors.DEFAULTS.with(TagKind.DANGER, NamedColor.GOLD), config.kindColors, "the other four are their defaults");
    }

    @Test
    void a014ConfigLoadsWithNoSkinAndNpcSkinsOn() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, """
                {
                  "style": "PARCHMENT",
                  "darkness": 0.5,
                  "nameTabs": false,
                  "seeThroughWalls": false,
                  "copyToChat": true,
                  "bubblesPerSpeaker": 4,
                  "maxRange": 0.0,
                  "reducedMotion": false,
                  "kindColors": {
                    "item": "AQUA",
                    "achievement": "GOLD",
                    "quest": "YELLOW",
                    "character": "GREEN",
                    "danger": "RED",
                    "place": "LIGHT_PURPLE"
                  }
                }""");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertFalse(Files.exists(dir.resolve("barks-client.json.broken")));
        assertEquals("", config.skin, "no skin: the player's style");
        assertTrue(config.npcSkins);
        assertEquals(BubbleStyleKind.PARCHMENT, config.style);
        assertEquals(0.5, config.darkness);
        assertFalse(config.nameTabs);
        assertTrue(config.copyToChat);
        assertEquals(4, config.bubblesPerSpeaker);
    }

    @Test
    void aSkinNameRoundTrips() throws IOException {
        Path file = dir.resolve("barks-client.json");
        ClientConfig saved = new ClientConfig();
        saved.style = BubbleStyleKind.MARBLE;
        saved.skin = "mypack:wood_sign";
        saved.npcSkins = false;
        ConfigFiles.save(file, saved);
        String json = Files.readString(file);
        assertTrue(json.contains("\"skin\": \"mypack:wood_sign\""), json);
        assertTrue(json.contains("\"npcSkins\": false"), json);
        ClientConfig loaded = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals("mypack:wood_sign", loaded.skin);
        assertFalse(loaded.npcSkins);
        assertEquals(BubbleStyleKind.MARBLE, loaded.style, "the style beneath the skin is kept");
    }

    @Test
    void aNullSkinLoadsAsNone() throws IOException {
        Path file = dir.resolve("barks-client.json");
        Files.writeString(file, "{\"style\": \"PIXEL\", \"skin\": null}");
        ClientConfig config = ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized();
        assertEquals("", config.skin);
        assertEquals(BubbleStyleKind.PIXEL, config.style);
        assertFalse(Files.exists(dir.resolve("barks-client.json.broken")));
    }

    @Test
    void kindColorsRoundTrip() {
        Path file = dir.resolve("barks-client.json");
        ClientConfig saved = new ClientConfig();
        saved.kindColors = KindColors.DEFAULTS.with(TagKind.PLACE, NamedColor.BLUE);
        ConfigFiles.save(file, saved);
        assertEquals(saved.kindColors, ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized().kindColors);
    }
}
