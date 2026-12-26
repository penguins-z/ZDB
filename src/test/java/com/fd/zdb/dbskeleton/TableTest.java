package com.fd.zdb.dbskeleton;

import com.fd.zdb.exception.DuplicateKeyException;
import com.fd.zdb.exception.SchemaMismatchException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class TableTest {

    private Schema schema;
    private Table table;

    @BeforeEach
    void setUp() {
        schema = new Schema(
                "users",
                "id",
                new Column("id", DataType.INT, false),
                new Column("name", DataType.VARCHAR, false),
                new Column("bio", DataType.VARCHAR, true),
                new Column("points", DataType.BIGINT, false),
                new Column("active", DataType.BOOLEAN, false)
        );
        table = new Table(schema);
    }

    // --- Constructor & Metadata ---

    @Test
    void constructorRejectsNullSchema() {
        assertThrows(IllegalArgumentException.class, () -> new Table(null));
    }

    @Test
    void getSchemaReturnsTableSchema() {
        assertSame(schema, table.getSchema());
    }

    // --- Insert & Lookup ---

    @Test
    void insertMultipleRowsAndGetByPrimaryKeyReturnsCorrectRows() {
        table.insert(new Row(1, "Ferdin", "Backend dev", 100L, true));
        table.insert(new Row(2, "Sam", null, 50L, false));
        table.insert(new Row(3, "Alex", "", Long.MAX_VALUE, true));

        Optional<Row> row1 = table.getByPrimaryKey(1);
        assertTrue(row1.isPresent());
        assertEquals(1, row1.get().get(0));
        assertEquals("Ferdin", row1.get().get(1));
        assertEquals("Backend dev", row1.get().get(2));
        assertEquals(100L, row1.get().get(3));
        assertEquals(true, row1.get().get(4));

        Row row2 = table.getByPrimaryKey(2).orElseThrow();
        assertEquals("Sam", row2.get(1));
        assertNull(row2.get(2));

        Row row3 = table.getByPrimaryKey(3).orElseThrow();
        assertEquals("", row3.get(2));
        assertEquals(Long.MAX_VALUE, row3.get(3));
    }

    @Test
    void insertDuplicatePrimaryKeyThrowsAndPreservesOriginalRow() {
        table.insert(new Row(1, "Original", "keep", 10L, true));

        assertThrows(DuplicateKeyException.class, () ->
                table.insert(new Row(1, "Duplicate", "overwrite", 99L, false))
        );

        Row stored = table.getByPrimaryKey(1).orElseThrow();
        assertEquals(1, stored.get(0));
        assertEquals("Original", stored.get(1));
        assertEquals("keep", stored.get(2));
        assertEquals(10L, stored.get(3));
        assertEquals(true, stored.get(4));
        assertEquals(1, table.getAll().size());
    }

    @Test
    void insertRejectsInvalidRowsAndPreservesExistingTableState() {
        Row existing = new Row(1, "Valid", null, 10L, true);
        table.insert(existing);

        assertThrows(SchemaMismatchException.class, () -> table.insert(null));
        assertThrows(SchemaMismatchException.class, () -> table.insert(new Row(2, "TooShort")));
        assertThrows(SchemaMismatchException.class, () -> table.insert(new Row("2", "WrongPkType", null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> table.insert(new Row(2, null, null, 10L, true)));

        assertEquals(1, table.getAll().size());
        assertSame(existing, table.getByPrimaryKey(1).orElseThrow());
    }

    @Test
    void getByPrimaryKeyHandlesMissingWrongTypeHashCollisionAndNullKeys() {
        table.insert(new Row(1, "Sam", null, 10L, true));
        // "1".hashCode() == 49 == Integer.valueOf(49).hashCode() -> forces a real HashMap bucket collision
        assertEquals("1".hashCode(), Integer.valueOf(49).hashCode());
        table.insert(new Row(49, "CollisionTarget", null, 20L, true));

        assertTrue(table.getByPrimaryKey(999).isEmpty());
        assertTrue(table.getByPrimaryKey("1").isEmpty());
        assertTrue(table.getByPrimaryKey(1L).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> table.getByPrimaryKey(null));
    }

    // --- Update ---

    @Test
    void updateExistingRowReplacesDataHandlesNullTransitionsAndLeavesOtherRowsUntouched() {
        table.insert(new Row(1, "OldName", null, 10L, false));
        table.insert(new Row(2, "Bystander", "untouched", 50L, true));

        // null -> non-null in nullable column
        assertTrue(table.update(new Row(1, "NewName", "Updated bio", 200L, true)));
        Row updated = table.getByPrimaryKey(1).orElseThrow();
        assertEquals("NewName", updated.get(1));
        assertEquals("Updated bio", updated.get(2));
        assertEquals(200L, updated.get(3));
        assertEquals(true, updated.get(4));

        // non-null -> null in nullable column
        assertTrue(table.update(new Row(1, "NewName", null, 200L, true)));
        assertNull(table.getByPrimaryKey(1).orElseThrow().get(2));

        // Row 2 completely untouched
        Row bystander = table.getByPrimaryKey(2).orElseThrow();
        assertEquals("Bystander", bystander.get(1));
        assertEquals("untouched", bystander.get(2));
        assertEquals(2, table.getAll().size());
    }

    @Test
    void updateNonExistentRowReturnsFalseAndDoesNotModifyTable() {
        table.insert(new Row(1, "Existing", null, 10L, true));

        assertFalse(table.update(new Row(99, "Ghost", null, 0L, false)));
        assertTrue(table.getByPrimaryKey(99).isEmpty());
        assertEquals(1, table.getAll().size());
        assertEquals("Existing", table.getByPrimaryKey(1).orElseThrow().get(1));
    }

    @Test
    void updateValidatesSchemaBeforeLookupAndPreservesExistingData() {
        table.insert(new Row(1, "Sam", "original", 10L, true));

        // Invalid rows targeting existing PK
        assertThrows(SchemaMismatchException.class, () -> table.update(null));
        assertThrows(SchemaMismatchException.class, () ->
                table.update(new Row(1, null, "corrupt", 10L, true))
        );
        assertThrows(SchemaMismatchException.class, () ->
                table.update(new Row(1, "Short"))
        );

        // Invalid row targeting NON-EXISTENT PK must still throw SchemaMismatchException (not return false)
        assertThrows(SchemaMismatchException.class, () ->
                table.update(new Row(999, "WrongType", null, "not-a-long", true))
        );

        Row stored = table.getByPrimaryKey(1).orElseThrow();
        assertEquals("Sam", stored.get(1));
        assertEquals("original", stored.get(2));
    }

    // --- Delete & Re-insert ---

    @Test
    void deleteExistingRowRemovesOnlyTargetRowAndSecondDeleteReturnsFalse() {
        table.insert(new Row(1, "Target", null, 10L, true));
        table.insert(new Row(2, "Survivor", "safe", 20L, false));

        assertTrue(table.delete(1));
        assertTrue(table.getByPrimaryKey(1).isEmpty());
        assertFalse(table.delete(1));

        // Row 2 remains intact
        assertTrue(table.getByPrimaryKey(2).isPresent());
        assertEquals("Survivor", table.getByPrimaryKey(2).orElseThrow().get(1));
        assertEquals(1, table.getAll().size());
    }

    @Test
    void deleteHandlesMissingWrongTypeHashCollisionAndNullKeys() {
        table.insert(new Row(1, "Sam", null, 10L, true));
        table.insert(new Row(49, "CollisionTarget", null, 20L, true));

        assertFalse(table.delete(404));
        assertFalse(table.delete("1")); // collides with hashCode of 49, must not delete 1 or 49
        assertFalse(table.delete(1L));

        assertTrue(table.getByPrimaryKey(1).isPresent());
        assertTrue(table.getByPrimaryKey(49).isPresent());
        assertThrows(IllegalArgumentException.class, () -> table.delete(null));
    }

    @Test
    void deleteAllowsReinsertingSamePrimaryKey() {
        table.insert(new Row(1, "First", null, 10L, true));
        assertTrue(table.delete(1));

        assertDoesNotThrow(() -> table.insert(new Row(1, "Second", "pk reused", 20L, false)));
        Row stored = table.getByPrimaryKey(1).orElseThrow();
        assertEquals("Second", stored.get(1));
        assertEquals("pk reused", stored.get(2));
    }

    // --- Scan All ---

    @Test
    void getAllReturnsEmptyListOnNewOrEmptiedTable() {
        assertTrue(table.getAll().isEmpty());

        table.insert(new Row(1, "OnlyRow", null, 10L, true));
        table.delete(1);

        assertTrue(table.getAll().isEmpty());
    }

    @Test
    void getAllReturnsExactRowsAsUnmodifiableSnapshot() {
        Row alice = new Row(1, "Alice", null, 10L, true);
        Row bob = new Row(2, "Bob", "hi", 20L, false);
        table.insert(alice);
        table.insert(bob);

        List<Row> snapshot = table.getAll();
        assertEquals(2, snapshot.size());
        assertTrue(snapshot.contains(alice));
        assertTrue(snapshot.contains(bob));
        assertThrows(UnsupportedOperationException.class, snapshot::clear);

        // Mutating the table afterward must NOT affect the already-returned snapshot
        table.insert(new Row(3, "Charlie", null, 30L, true));
        table.delete(1);
        assertEquals(2, snapshot.size());
        assertTrue(snapshot.contains(alice));
    }

    // --- Alternative Primary Key Types & Positions ---

    @Test
    void tableWorksWithNonZeroVarcharPrimaryKeyAndIsCaseSensitiveOnValues() {
        Schema emailSchema = new Schema(
                "subscribers",
                "email",
                new Column("name", DataType.VARCHAR, false),
                new Column("email", DataType.VARCHAR, false),
                new Column("verified", DataType.BOOLEAN, false)
        );
        Table subscribers = new Table(emailSchema);

        subscribers.insert(new Row("Alice", "alice@test.com", false));
        subscribers.insert(new Row("Bob", "bob@test.com", true));
        // Primary key values are case-sensitive (distinct from "alice@test.com")
        subscribers.insert(new Row("Upper Alice", "ALICE@test.com", true));

        assertThrows(DuplicateKeyException.class, () ->
                subscribers.insert(new Row("Fake Alice", "alice@test.com", true))
        );

        assertEquals("Alice", subscribers.getByPrimaryKey("alice@test.com").orElseThrow().get(0));
        assertEquals("Upper Alice", subscribers.getByPrimaryKey("ALICE@test.com").orElseThrow().get(0));

        assertTrue(subscribers.update(new Row("Alice Updated", "alice@test.com", true)));
        assertEquals("Alice Updated", subscribers.getByPrimaryKey("alice@test.com").orElseThrow().get(0));
        assertEquals(true, subscribers.getByPrimaryKey("alice@test.com").orElseThrow().get(2));

        assertTrue(subscribers.delete("bob@test.com"));
        assertEquals(2, subscribers.getAll().size());
    }

    @Test
    void tableWorksWithBigIntPrimaryKey() {
        Schema eventSchema = new Schema(
                "events",
                "event_id",
                new Column("event_id", DataType.BIGINT, false),
                new Column("label", DataType.VARCHAR, false)
        );
        Table events = new Table(eventSchema);

        long bigId = 9_000_000_000L;
        events.insert(new Row(bigId, "login"));

        assertEquals("login", events.getByPrimaryKey(bigId).orElseThrow().get(1));
        assertTrue(events.delete(bigId));
        assertTrue(events.getByPrimaryKey(bigId).isEmpty());
    }
}