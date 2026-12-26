package com.fd.zdb.dbskeleton;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ColumnTest {

    @Test
    void constructorStoresNameDataTypeAndNullabilityForAllTypes() {
        Column intCol = new Column("id", DataType.INT, false);
        assertEquals("id", intCol.getName());
        assertEquals(DataType.INT, intCol.getDataType());
        assertFalse(intCol.isNullable());

        Column bigIntCol = new Column("points", DataType.BIGINT, true);
        assertEquals("points", bigIntCol.getName());
        assertEquals(DataType.BIGINT, bigIntCol.getDataType());
        assertTrue(bigIntCol.isNullable());

        Column varcharCol = new Column("UserName", DataType.VARCHAR, true);
        assertEquals("UserName", varcharCol.getName()); // preserves original casing
        assertEquals(DataType.VARCHAR, varcharCol.getDataType());
        assertTrue(varcharCol.isNullable());

        Column boolCol = new Column("active", DataType.BOOLEAN, false);
        assertEquals("active", boolCol.getName());
        assertEquals(DataType.BOOLEAN, boolCol.getDataType());
        assertFalse(boolCol.isNullable());
    }

    @Test
    void constructorRejectsNullOrBlankName() {
        assertThrows(IllegalArgumentException.class, () -> new Column(null, DataType.INT, false));
        assertThrows(IllegalArgumentException.class, () -> new Column("", DataType.INT, false));
        assertThrows(IllegalArgumentException.class, () -> new Column("   ", DataType.VARCHAR, true));
        assertThrows(IllegalArgumentException.class, () -> new Column("\t\n", DataType.BOOLEAN, false));
    }

    @Test
    void constructorRejectsNullDataType() {
        assertThrows(IllegalArgumentException.class, () -> new Column("id", null, false));
        assertThrows(IllegalArgumentException.class, () -> new Column("bio", null, true));
    }
}