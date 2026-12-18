package app.hito.kit.catalog

import app.hito.kit.FakeServer
import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerAddressInput
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEditTests {
    private val address = ServerAddressInput.parse("http://192.168.1.20:8080").candidates[0]

    private fun playlists(fake: FakeServer): Playlists =
        Playlists(api = HitoAPI(address = address, token = "session-token-1", client = fake.client))

    private fun slots(positions: List<Int>): List<PlaylistDraft.Slot> =
        positions.mapIndexed { index, position -> PlaylistDraft.Slot(id = "e$index", position = position) }

    private fun moves(pairs: List<Pair<String, Int>>): List<PlaylistDraft.Change> =
        pairs.map { PlaylistDraft.Change.Move(it.first, to = it.second) }

    @Test
    fun movingDownSwapsPositionWithTheNeighbour() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(0, 1, 2)))
        val moved = draft.move("e0", by = 1)
        assertTrue(moved)
        assertEquals(listOf("e1", "e0", "e2"), draft.entries)
        assertEquals(moves(listOf("e1" to 0, "e0" to 1)), draft.changes)
    }

    @Test
    fun movingUpSwapsWithTheOneAboveKeepingSparsePositions() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(10, 20, 30)))
        val moved = draft.move("e2", by = -1)
        assertTrue(moved)
        assertEquals(moves(listOf("e2" to 20, "e1" to 30)), draft.changes)
    }

    @Test
    fun movingPastTheEndsChangesNothing() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(0, 1)))
        assertTrue(draft.move("e0", by = -1))
        assertTrue(draft.move("e1", by = 1))
        assertEquals(listOf("e0", "e1"), draft.entries)
        assertTrue(draft.changes.isEmpty())
    }

    @Test
    fun tiedPositionsAreRenumberedOnlyAroundTheMove() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(5, 5, 5)))
        assertTrue(draft.move("e0", by = 1))
        assertEquals(listOf("e1", "e0", "e2"), draft.entries)
        assertEquals(moves(listOf("e0" to 6, "e2" to 7)), draft.changes)
    }

    @Test
    fun oneMoveInALargePlaylistChangesTwoPositions() {
        val draft = PlaylistDraft(name = "Mix", entries = slots((0 until 5000).toList()))
        assertTrue(draft.move("e2500", by = 1))
        assertEquals(moves(listOf("e2501" to 2500, "e2500" to 2501)), draft.changes)
    }

    @Test
    fun aTieThatWouldShiftThousandsIsRefused() {
        val draft = PlaylistDraft(name = "Mix", entries = slots((0 until 5000).map { if (it <= 2500) it else it - 1 }))
        assertFalse(draft.move("e2500", by = 1))
        assertEquals("e0", draft.entries.first())
        assertTrue(draft.changes.isEmpty())
    }

    @Test
    fun aSequenceOfMovesSendsOnlyTheNetPositions() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(0, 1, 2)))
        draft.move("e0", by = 1)
        draft.move("e0", by = 1)
        assertEquals(listOf("e1", "e2", "e0"), draft.entries)
        assertEquals(moves(listOf("e1" to 0, "e2" to 1, "e0" to 2)), draft.changes)
    }

    @Test
    fun movingBackLeavesNothingToSave() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(0, 1, 2)))
        draft.move("e1", by = -1)
        draft.move("e1", by = 1)
        assertEquals(listOf("e0", "e1", "e2"), draft.entries)
        assertTrue(draft.changes.isEmpty())
    }

    @Test
    fun removedEntriesLeaveTheOrderAndAreSentFirst() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(0, 1, 2, 3)))
        draft.remove("e1")
        draft.move("e3", by = -1)
        assertEquals(listOf("e0", "e3", "e2"), draft.entries)
        assertEquals(
            listOf(PlaylistDraft.Change.Remove("e1")) + moves(listOf("e3" to 2, "e2" to 3)),
            draft.changes
        )
    }

    @Test
    fun aRenameIsSentOnlyWhenTheNameChanged() {
        val draft = PlaylistDraft(name = "Mix", entries = slots(listOf(0)))
        assertTrue(draft.changes.isEmpty())
        draft.name = "  Road trip "
        assertEquals(listOf(PlaylistDraft.Change.Rename("Road trip")), draft.changes)
        draft.name = "   "
        assertTrue(draft.changes.isEmpty())
    }

    @Test
    fun savingSendsEveryChangeInOneSyncBatch() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        playlists(fake).apply(
            listOf(
                PlaylistDraft.Change.Rename("Road trip"),
                PlaylistDraft.Change.Remove("e2"),
                PlaylistDraft.Change.Move("e4", to = 1)
            ),
            to = "p1",
            device = "d1"
        )
        val operations = fake.requests.first().jsonObject!!["operations"]!!.jsonArray
        val actions = operations.map { it.jsonObject["action"]!!.jsonObject }
        assertEquals(listOf("playlist_rename", "entry_remove", "entry_move"), actions.map { it["kind"]?.jsonPrimitive?.content })
        assertEquals("Road trip", actions[0]["name"]?.jsonPrimitive?.content)
        assertEquals(1, actions[2]["position"]?.jsonPrimitive?.int)
        assertTrue(actions.all { it["playlist_id"]?.jsonPrimitive?.content == "p1" })
    }

    @Test
    fun aNewPlaylistGetsItsOwnId() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        val id = playlists(fake).create(named = "Fresh", device = "d1")
        val action = fake.requests.first().jsonObject!!["operations"]!!.jsonArray.first().jsonObject["action"]!!.jsonObject
        assertEquals("playlist_create", action["kind"]?.jsonPrimitive?.content)
        assertEquals(id, action["playlist_id"]?.jsonPrimitive?.content)
        assertEquals("Fresh", action["name"]?.jsonPrimitive?.content)
    }

    @Test
    fun deletingAPlaylistIsOneChange() = runTest {
        val fake = FakeServer(routes = mapOf("POST /api/v1/sync" to FakeServer.Answer.Acknowledging))
        playlists(fake).delete("p1", device = "d1")
        val action = fake.requests.first().jsonObject!!["operations"]!!.jsonArray.first().jsonObject["action"]!!.jsonObject
        assertEquals("playlist_delete", action["kind"]?.jsonPrimitive?.content)
    }
}
