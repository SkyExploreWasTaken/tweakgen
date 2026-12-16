package dev.tweakgen.request;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Optional;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class RequestManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void adminApprovedFlowAndPersistence() throws Exception {
        Path storage = tempDir.resolve("requests.json");
        Logger logger = Logger.getLogger("RequestManagerTest");
        RequestManager rm = new RequestManager(storage, logger, TweakMode.ADMIN_APPROVED, 30);

        TweakRequest playerReq = rm.createRequest("Steve", "uuid-1", false, "Double jump");
        assertEquals(RequestStatus.PENDING_APPROVAL, playerReq.getStatus());
        assertTrue(rm.nextQueued(0).isEmpty());

        TweakRequest opReq = rm.createRequest("Admin", "uuid-2", true, "Fast minecart");
        assertEquals(RequestStatus.QUEUED, opReq.getStatus());
        assertEquals(opReq.getId(), rm.nextQueued(0).orElseThrow().getId());

        assertTrue(rm.approve(playerReq.getId()));
        assertEquals(RequestStatus.QUEUED, rm.getRequest(playerReq.getId()).orElseThrow().getStatus());

        assertTrue(rm.claim(opReq.getId()));
        assertEquals(RequestStatus.IN_PROGRESS, rm.getRequest(opReq.getId()).orElseThrow().getStatus());
        rm.markCompleted(opReq.getId(), "fast-minecart");

        // Reload from disk and verify persistence
        RequestManager reloaded = new RequestManager(storage, logger, TweakMode.ADMIN_APPROVED, 30);
        reloaded.load();
        Optional<TweakRequest> persisted = reloaded.getRequest(opReq.getId());
        assertTrue(persisted.isPresent());
        assertEquals(RequestStatus.COMPLETED, persisted.get().getStatus());
        assertEquals("fast-minecart", persisted.get().getTweakId());
    }

    @Test
    void hourlyLimitBlocksUnprivilegedAfterFiveRequests() {
        RequestManager rm = new RequestManager(tempDir.resolve("req-limit.json"), Logger.getLogger("RateLimitTest"), TweakMode.EVERYONE, 0, 5);
        for (int i = 0; i < 5; i++) {
            assertEquals(0, rm.getRemainingHourlyLimitSeconds("player-1", false));
            rm.createRequest("Steve", "player-1", false, "Tweak " + i);
        }
        assertTrue(rm.getRemainingHourlyLimitSeconds("player-1", false) > 0);
        // Privileged players bypass the hourly limit
        assertEquals(0, rm.getRemainingHourlyLimitSeconds("player-1", true));
    }
}
