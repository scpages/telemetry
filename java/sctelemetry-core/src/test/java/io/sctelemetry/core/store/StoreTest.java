package io.sctelemetry.core.store;

import com.google.gson.JsonParser;
import io.sctelemetry.core.config.Config;
import io.sctelemetry.core.model.Frame;
import io.sctelemetry.core.model.Group;
import io.sctelemetry.core.model.Source;
import io.sctelemetry.core.model.User;
import org.junit.jupiter.api.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StoreTest {

    // Config defaults to ${user.home}/sctelemetry-data/data.json when no JNDI/env is set.
    // Override user.home per test so each Store gets an isolated temp file.

    private Path tempHome;
    private Store store;

    @BeforeEach
    void setUp() throws IOException {
        tempHome = Files.createTempDirectory("sctelemetry-test");
        System.setProperty("user.home", tempHome.toString());
        store = new Store(new Config());
    }

    @AfterEach
    void tearDown() throws IOException {
        System.clearProperty("user.home");
        Files.walk(tempHome).sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(java.io.File::delete);
    }

    // ---- users ----------------------------------------------------------------

    @Test
    void upsertUserCreatesUser() {
        User u = store.upsertUserByDiscord("discord:1", "alice", null);
        assertNotNull(u.id);
        assertEquals("alice", u.username);
        assertEquals("discord:1", u.discordId);
    }

    @Test
    void upsertUserUpdatesExisting() {
        User first = store.upsertUserByDiscord("discord:1", "alice", null);
        User second = store.upsertUserByDiscord("discord:1", "alice2", "avatar.png");
        assertEquals(first.id, second.id);
        assertEquals("alice2", second.username);
        assertEquals("avatar.png", second.avatar);
    }

    @Test
    void getUserReturnsNullForUnknownId() {
        assertNull(store.getUser("nonexistent"));
    }

    // ---- sources --------------------------------------------------------------

    @Test
    void createSourceAndLookupByToken() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        assertNotNull(src.token);
        Source found = store.getSourceByToken(src.token);
        assertNotNull(found);
        assertEquals(src.id, found.id);
    }

    @Test
    void createSourceRejectsNonLetterName() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        assertThrows(IllegalArgumentException.class, () -> store.createSource(u.id, "my_ship"));
        assertThrows(IllegalArgumentException.class, () -> store.createSource(u.id, "ship1"));
        assertThrows(IllegalArgumentException.class, () -> store.createSource(u.id, ""));
    }

    @Test
    void unknownTokenReturnsNull() {
        assertNull(store.getSourceByToken("not-a-token"));
    }

    @Test
    void deleteSourceRemovesToken() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        assertTrue(store.deleteSource(u.id, src.id));
        assertNull(store.getSourceByToken(src.token));
    }

    @Test
    void deleteSourceWrongOwnerFails() {
        User alice = store.upsertUserByDiscord("d:1", "alice", null);
        User bob   = store.upsertUserByDiscord("d:2", "bob",   null);
        Source src = store.createSource(alice.id, "Ship");
        assertFalse(store.deleteSource(bob.id, src.id));
        assertNotNull(store.getSourceByToken(src.token));
    }

    // ---- data / ring buffer ---------------------------------------------------

    @Test
    void addDataAndRetrieve() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        store.addData(src.id, JsonParser.parseString("{\"speed\":100}"));
        Frame latest = store.latest(src.id);
        assertNotNull(latest);
        assertEquals(100, latest.frame.getAsJsonObject().get("speed").getAsInt());
    }

    @Test
    void historyRingBufferEnforcesLimit() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        store.setHistoryLimit(u.id, src.id, 3);
        for (int i = 1; i <= 5; i++) {
            store.addData(src.id, JsonParser.parseString("{\"n\":" + i + "}"));
        }
        List<Frame> hist = store.history(src.id);
        assertEquals(3, hist.size());
        assertEquals(3, hist.get(0).frame.getAsJsonObject().get("n").getAsInt());
        assertEquals(5, hist.get(2).frame.getAsJsonObject().get("n").getAsInt());
    }

    @Test
    void nthLatestReturnsCorrectFrame() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        for (int i = 1; i <= 4; i++) {
            store.addData(src.id, JsonParser.parseString("{\"n\":" + i + "}"));
        }
        assertEquals(4, store.nthLatest(src.id, 1).frame.getAsJsonObject().get("n").getAsInt());
        assertEquals(3, store.nthLatest(src.id, 2).frame.getAsJsonObject().get("n").getAsInt());
        assertNull(store.nthLatest(src.id, 100));
    }

    @Test
    void emptySourceHasNoLatest() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        assertNull(store.latest(src.id));
        assertTrue(store.history(src.id).isEmpty());
    }

    // ---- groups ---------------------------------------------------------------

    @Test
    void createGroupAndLookupByInvite() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Group g = store.createGroup(u.id, "mygroup");
        assertNotNull(g.inviteCode);
        Group found = store.getGroupByInvite(g.inviteCode);
        assertNotNull(found);
        assertEquals(g.id, found.id);
    }

    @Test
    void addAndRemoveSourceFromGroup() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        Group g = store.createGroup(u.id, "fleet");
        store.addSourceToGroup(g.id, src.id);
        assertEquals(1, store.groupSourceCount(g.id));
        store.removeSourceFromGroup(u.id, g.id, src.id);
        assertEquals(0, store.groupSourceCount(g.id));
    }

    @Test
    void deleteGroupCleansUpInviteIndex() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Group g = store.createGroup(u.id, "fleet");
        String invite = g.inviteCode;
        assertTrue(store.deleteGroup(u.id, g.id));
        assertNull(store.getGroupByInvite(invite));
    }

    @Test
    void rotateReadKeyUpdatesIndex() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Group g = store.createGroup(u.id, "fleet");
        String oldKey = g.readKey;
        String newKey = store.rotateReadKey(u.id, g.id);
        assertNotEquals(oldKey, newKey);
        assertNull(store.getGroupByReadKey(oldKey));
        assertNotNull(store.getGroupByReadKey(newKey));
    }

    // ---- persistence ----------------------------------------------------------

    @Test
    void persistsAcrossReload() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        store.addData(src.id, JsonParser.parseString("{\"speed\":42}"));

        // Reload from the same file (user.home still points to tempHome)
        Store reloaded = new Store(new Config());

        assertNotNull(reloaded.getUser(u.id));
        assertNotNull(reloaded.getSourceByToken(src.token));
        // In-memory frame data is not persisted (by design)
        assertTrue(reloaded.history(src.id).isEmpty());
    }

    // ---- metrics --------------------------------------------------------------

    @Test
    void statsTrackSubmits() {
        User u = store.upsertUserByDiscord("d:1", "alice", null);
        Source src = store.createSource(u.id, "Ship");
        store.addData(src.id, JsonParser.parseString("{}"));
        store.addData(src.id, JsonParser.parseString("{}"));
        assertEquals(2, store.stats().totalSubmits());
    }

    @Test
    void statsTrackBadCreds() {
        store.recordBadCred();
        store.recordBadCred();
        assertEquals(2, store.stats().totalBadCreds());
    }
}
