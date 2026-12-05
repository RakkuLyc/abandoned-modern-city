package com.abandonedmoderncity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The loot table of the park fountain's chest: scrap only, 2 to 4 stacks, never empty. */
class ParkLootTest {

    private static final Set<String> SCRAP = Set.of("iron_nugget", "copper_ingot", "chain", "tripwire_hook", "flint",
            "bucket", "shears", "stick", "string", "bowl", "glass_bottle", "rotten_flesh", "bone", "paper");

    @Test
    void theFountainChestHasScrapOnly() throws IOException {
        String path = "/data/abandonedmoderncity/loot_table/chests/park/chest.json";
        String json;
        try (InputStream in = ParkLootTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertEquals(1, count(json, "\"rolls\""), "one pool");
        assertFalse(json.contains("\"conditions\""), "a chance would let the chest come out empty");
        Matcher rolls = Pattern.compile("\"rolls\": \\{[^}]*\"min\": (\\d+),[^}]*\"max\": (\\d+)").matcher(json);
        assertTrue(rolls.find());
        assertEquals("2", rolls.group(1));
        assertEquals("4", rolls.group(2));
        Matcher names = Pattern.compile("\"name\": \"minecraft:([a-z_]+)\"").matcher(json);
        List<String> found = new java.util.ArrayList<>();
        while (names.find()) {
            found.add(names.group(1));
        }
        assertEquals(SCRAP.size(), found.size());
        for (String n : found) {
            assertTrue(SCRAP.contains(n), "not scrap: " + n);
        }
    }

    private static int count(String s, String what) {
        return s.split(Pattern.quote(what), -1).length - 1;
    }
}
