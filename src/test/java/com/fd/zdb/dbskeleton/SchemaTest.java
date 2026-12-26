package com.fd.zdb.dbskeleton;

import com.fd.zdb.exception.SchemaMismatchException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchemaTest {

    private Column idCol;
    private Column nameCol;
    private Column bioCol;
    private Column pointsCol;
    private Column activeCol;
    private Schema schema;

    @BeforeEach
    void setUp() {
        idCol = new Column("id", DataType.INT, false);
        nameCol = new Column("name", DataType.VARCHAR, false);
        bioCol = new Column("bio", DataType.VARCHAR, true);
        pointsCol = new Column("points", DataType.BIGINT, false);
        activeCol = new Column("active", DataType.BOOLEAN, false);

        schema = new Schema("users", "id", idCol, nameCol, bioCol, pointsCol, activeCol);
    }

    // --- Constructor: Valid Cases ---

    @Test
    void constructorSetsMetadataPrimaryKeyIndexAndPreservesColumnOrder() {
        assertEquals("users", schema.getTableName());
        assertEquals(0, schema.getPrimaryKeyIndex());

        List<Column> cols = schema.getColumnList();
        assertEquals(5, cols.size());
        assertSame(idCol, cols.get(0));
        assertSame(nameCol, cols.get(1));
        assertSame(bioCol, cols.get(2));
        assertSame(pointsCol, cols.get(3));
        assertSame(activeCol, cols.get(4));
    }

    @Test
    void constructorSupportsSingleColumnSchema() {
        Schema single = new Schema("ids", "id", new Column("id", DataType.INT, false));
        assertEquals(0, single.getPrimaryKeyIndex());
        assertEquals(1, single.getColumnList().size());
    }

    @Test
    void constructorMatchesPrimaryKeyCaseInsensitivelyInBothDirectionsAtNonZeroIndex() {
        Schema upperPkParam = new Schema(
                "accounts",
                "EMAIL",
                new Column("name", DataType.VARCHAR, false),
                new Column("email", DataType.VARCHAR, false)
        );
        assertEquals(1, upperPkParam.getPrimaryKeyIndex());

        Schema lowerPkParam = new Schema(
                "accounts",
                "email",
                new Column("name", DataType.VARCHAR, false),
                new Column("EMAIL", DataType.VARCHAR, false)
        );
        assertEquals(1, lowerPkParam.getPrimaryKeyIndex());
    }

    @Test
    void constructorDefensivelyCopiesInputColumnsArray() {
        Column[] input = new Column[]{
                new Column("id", DataType.INT, false),
                new Column("name", DataType.VARCHAR, false)
        };
        Schema s = new Schema("users", "id", input);

        Column replacement = new Column("hacked", DataType.BOOLEAN, true);
        input[1] = replacement;

        assertNotSame(replacement, s.getColumnList().get(1));
    }

    // --- Constructor: Invalid Arguments ---

    @Test
    void constructorRejectsInvalidTableName() {
        Column id = new Column("id", DataType.INT, false);
        assertThrows(IllegalArgumentException.class, () -> new Schema(null, "id", id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("", "id", id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("   ", "id", id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("\t\n", "id", id));
    }

    @Test
    void constructorRejectsInvalidPrimaryKeyName() {
        Column id = new Column("id", DataType.INT, false);
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", null, id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "", id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "   ", id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "\t\n", id));
    }

    @Test
    void constructorRejectsMissingPrimaryKeyColumn() {
        Column id = new Column("id", DataType.INT, false);
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "user_id", id));
    }

    @Test
    void constructorRejectsNullablePrimaryKeyColumnAtZeroOrNonZeroIndex() {
        assertThrows(IllegalArgumentException.class, () ->
                new Schema("users", "id", new Column("id", DataType.INT, true))
        );
        assertThrows(IllegalArgumentException.class, () ->
                new Schema("users", "EMAIL",
                        new Column("name", DataType.VARCHAR, false),
                        new Column("email", DataType.VARCHAR, true))
        );
    }

    @Test
    void constructorRejectsNullEmptyOrNullElementColumns() {
        Column id = new Column("id", DataType.INT, false);

        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "id", (Column[]) null));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "id"));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "id", (Column) null));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "id", null, id));
        assertThrows(IllegalArgumentException.class, () -> new Schema("users", "id", id, null));
    }

    @Test
    void constructorRejectsDuplicateColumnsExactAndCaseInsensitive() {
        // Duplicate non-PK column (exact)
        assertThrows(IllegalArgumentException.class, () ->
                new Schema("users", "id",
                        new Column("id", DataType.INT, false),
                        new Column("name", DataType.VARCHAR, false),
                        new Column("name", DataType.VARCHAR, true))
        );
        // Duplicate non-PK column (case-insensitive)
        assertThrows(IllegalArgumentException.class, () ->
                new Schema("users", "id",
                        new Column("id", DataType.INT, false),
                        new Column("name", DataType.VARCHAR, false),
                        new Column("NAME", DataType.INT, false))
        );
        // Duplicate PK column (exact, non-nullable so only duplicate check triggers)
        assertThrows(IllegalArgumentException.class, () ->
                new Schema("users", "id",
                        new Column("id", DataType.INT, false),
                        new Column("id", DataType.INT, false))
        );
        // Duplicate PK column (case-insensitive, non-nullable so only duplicate check triggers)
        assertThrows(IllegalArgumentException.class, () ->
                new Schema("users", "id",
                        new Column("id", DataType.INT, false),
                        new Column("ID", DataType.VARCHAR, false))
        );
    }

    // --- Column Lookup & Immutability ---

    @Test
    void getColumnIndexIsCaseInsensitive() {
        assertEquals(0, schema.getColumnIndex("id"));
        assertEquals(0, schema.getColumnIndex("ID"));
        assertEquals(1, schema.getColumnIndex("Name"));
        assertEquals(2, schema.getColumnIndex("bIo"));
        assertEquals(3, schema.getColumnIndex("points"));
        assertEquals(4, schema.getColumnIndex("ACTIVE"));
    }

    @Test
    void getColumnIndexRejectsNullBlankPaddedAndUnknownNames() {
        assertThrows(IllegalArgumentException.class, () -> schema.getColumnIndex(null));
        assertThrows(IllegalArgumentException.class, () -> schema.getColumnIndex(""));
        assertThrows(IllegalArgumentException.class, () -> schema.getColumnIndex("   "));
        assertThrows(IllegalArgumentException.class, () -> schema.getColumnIndex(" id "));
        assertThrows(IllegalArgumentException.class, () -> schema.getColumnIndex("nonexistent"));
    }

    @Test
    void getColumnListIsUnmodifiable() {
        List<Column> cols = schema.getColumnList();
        assertThrows(UnsupportedOperationException.class, cols::clear);
        assertThrows(UnsupportedOperationException.class, () -> cols.remove(0));
        assertThrows(UnsupportedOperationException.class, () ->
                cols.add(new Column("extra", DataType.INT, true))
        );
    }

    // --- Row Validation ---

    @Test
    void validateRowAcceptsValidRowsBoundaryValuesAndNullsInNullableColumns() {
        assertDoesNotThrow(() -> schema.validateRow(new Row(1, "Ferdin", "dev", 100L, true)));
        assertDoesNotThrow(() -> schema.validateRow(new Row(2, "Sam", null, 0L, false)));

        // Boundary values: MIN/MAX primitives, empty string, Unicode
        assertDoesNotThrow(() -> schema.validateRow(
                new Row(Integer.MIN_VALUE, "", "தமிழ் 🚀", Long.MIN_VALUE, false)
        ));
        assertDoesNotThrow(() -> schema.validateRow(
                new Row(Integer.MAX_VALUE, "max", "", Long.MAX_VALUE, true)
        ));

        Schema allNullableNonPk = new Schema(
                "nullable_test",
                "id",
                new Column("id", DataType.INT, false),
                new Column("c_int", DataType.INT, true),
                new Column("c_bigint", DataType.BIGINT, true),
                new Column("c_varchar", DataType.VARCHAR, true),
                new Column("c_bool", DataType.BOOLEAN, true)
        );
        assertDoesNotThrow(() -> allNullableNonPk.validateRow(new Row(1, null, null, null, null)));
        assertDoesNotThrow(() -> allNullableNonPk.validateRow(new Row(1, 42, 42L, "ok", true)));
    }

    @Test
    void validateRowRejectsNullAndWrongColumnCount() {
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(null));
        // Off-by-one too few (4 instead of 5) and significantly fewer (2)
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam")));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, 10L)));
        // Off-by-one too many (6 instead of 5)
        assertThrows(SchemaMismatchException.class, () ->
                schema.validateRow(new Row(1, "Sam", null, 10L, true, "extra"))
        );
    }

    @Test
    void validateRowRejectsNullInEveryNonNullableColumn() {
        // Null primary key (INT)
        assertThrows(SchemaMismatchException.class, () ->
                schema.validateRow(new Row(null, "Sam", null, 10L, true))
        );
        // Null in non-nullable VARCHAR
        assertThrows(SchemaMismatchException.class, () ->
                schema.validateRow(new Row(1, null, "bio", 10L, true))
        );
        // Null in non-nullable BIGINT
        assertThrows(SchemaMismatchException.class, () ->
                schema.validateRow(new Row(1, "Sam", "bio", null, true))
        );
        // Null in non-nullable BOOLEAN
        assertThrows(SchemaMismatchException.class, () ->
                schema.validateRow(new Row(1, "Sam", "bio", 10L, null))
        );

        // Null in a non-PK non-nullable INT column
        Schema nonPkIntSchema = new Schema(
                "scores",
                "user_name",
                new Column("user_name", DataType.VARCHAR, false),
                new Column("score", DataType.INT, false)
        );
        assertThrows(SchemaMismatchException.class, () ->
                nonPkIntSchema.validateRow(new Row("Sam", null))
        );
    }

    @Test
    void validateRowRejectsTypeMismatchesForEveryDataTypeIncludingNullableColumns() {
        // INT column given String, Long, Float, Short, Byte
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row("1", "Sam", null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1L, "Sam", null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1.5f, "Sam", null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row((short) 1, "Sam", null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row((byte) 1, "Sam", null, 10L, true)));

        // Non-nullable VARCHAR given Integer, Boolean, Character
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, 123, null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, true, null, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, 'S', null, 10L, true)));

        // Nullable VARCHAR (bio) still rejects wrong non-null types
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", 3.14, 10L, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", 99, 10L, true)));

        // BIGINT column given Integer, Short, String, Double
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, 10, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, (short) 10, true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, "10", true)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, 10.5, true)));

        // BOOLEAN column given String, Integer, Float
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, 10L, "true")));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, 10L, 1)));
        assertThrows(SchemaMismatchException.class, () -> schema.validateRow(new Row(1, "Sam", null, 10L, 0.0f)));
    }
}