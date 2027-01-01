package com.phuwmc.core.motd;

import com.phuwmc.core.motd.MotdModule.Listed;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The names under the player count in the server list: everyone on the network, once each. */
class OnlineListTest {

    @Test
    void highestRankFirstThenByNameAndNobodyTwice() {
        UUID moving = new UUID(0, 1);
        List<Listed> out = MotdModule.inOrder(List.of(
                new Listed(moving, "zed", 1, null),
                new Listed(new UUID(0, 2), "Bea", 1, null),
                new Listed(new UUID(0, 3), "Owner", 100, null),
                new Listed(moving, "zed", 1, null)));
        assertEquals(List.of("Owner", "Bea", "zed"), out.stream().map(Listed::name).toList());
    }
}
