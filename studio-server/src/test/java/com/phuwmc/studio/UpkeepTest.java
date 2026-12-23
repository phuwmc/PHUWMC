package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UpkeepTest {

    private static String release(String tag, boolean pre, String file, String digest) {
        return "{\"tag_name\":\"" + tag + "\",\"prerelease\":" + pre + ",\"draft\":false,\"published_at\":\"2026-12-24T00:00:00Z\",\"body\":\"notes\","
                + "\"assets\":[{\"name\":\"" + file + "\",\"size\":5,\"digest\":" + digest + "}]}";
    }

    @Test
    void onlyApprovedVersionsWithAFingerprintAreOffered() {
        String good = "\"sha256:" + "b".repeat(64) + "\"";
        var found = Upkeep.parse("[" + String.join(",",
                release("v3.9.0", false, "phuwmc-core-3.9.0.jar", good),
                release("v3.76.0", false, "phuwmc-core-3.76.0.jar", good),
                release("v3.77.0", true, "phuwmc-core-3.77.0.jar", good),
                release("dev-build", false, "phuwmc-core-3.77.0.jar", good),
                release("v3.75.0", false, "phuwmc-core-3.75.0.jar", "null"),
                release("v3.74.0", false, "phuwmc-velocity-3.74.0.jar", good)) + "]");
        assertEquals(java.util.List.of("3.76.0", "3.9.0"), found.stream().map(Upkeep.Release::version).toList());
        assertEquals("b".repeat(64), found.get(0).hash());
    }
}
