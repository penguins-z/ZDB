package com.fd.zdb.dbskeleton;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RowTest {

    @Test
    void constructorStoresValuesIncludingNullsAndReportsSize() {
        Row row = new Row(1, "Ferdin", null, 100L, true);

        assertEquals(5, row.size());
        assertEquals(1, row.get(0));
        assertEquals("Ferdin", row.get(1));
        assertNull(row.get(2));
        assertEquals(100L, row.get(3));
        assertEquals(true, row.get(4));
    }

    @Test
    void constructorHandlesEmptyRowAndSingleNullElement() {
        Row empty = new Row();
        assertEquals(0, empty.size());

        // Single null element != null array
        Row singleNull = new Row((Object) null);
        assertEquals(1, singleNull.size());
        assertNull(singleNull.get(0));
    }

    @Test
    void constructorRejectsNullValuesArray() {
        assertThrows(IllegalArgumentException.class, () -> new Row((Object[]) null));
    }

    @Test
    void constructorDefensivelyCopiesInputArray() {
        Object[] input = new Object[]{1, "Original", true};
        Row row = new Row(input);

        input[0] = 999;
        input[1] = "Mutated";

        assertEquals(1, row.get(0));
        assertEquals("Original", row.get(1));
    }

    @Test
    void getRejectsOutOfBoundsIndicesIncludingOffByOne() {
        Row row = new Row(10, "Sam", true);

        assertThrows(ArrayIndexOutOfBoundsException.class, () -> row.get(-1));
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> row.get(3));  // off-by-one high
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> row.get(100));

        Row empty = new Row();
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> empty.get(0));
    }

    @Test
    void equalsAndHashCodeFollowValueEqualityContract() {
        Row r1 = new Row(1, "Sam", null, 50L, true);
        Row r2 = new Row(1, "Sam", null, 50L, true);

        // Reflexive & symmetric
        assertTrue(r1.equals(r1));
        assertTrue(r1.equals(r2));
        assertTrue(r2.equals(r1));
        assertEquals(r1.hashCode(), r2.hashCode());

        // Empty rows are equal
        assertEquals(new Row(), new Row());
        assertEquals(new Row().hashCode(), new Row().hashCode());

        // Not equal to null or unrelated types
        assertFalse(r1.equals(null));
        assertFalse(r1.equals("not a row"));
        assertFalse(r1.equals(new Object[]{1, "Sam", null, 50L, true}));

        // Different values, order, types, or lengths
        assertNotEquals(new Row(2, "Sam", null, 50L, true), r1);
        assertNotEquals(new Row(1, 2), new Row(2, 1));
        assertNotEquals(new Row(1), new Row(1L));       // Integer vs Long
        assertNotEquals(new Row(1), new Row("1"));      // Integer vs String
        assertNotEquals(new Row(1), new Row(1, null));  // Different lengths
    }

    @Test
    void toStringFormatsValuesClearly() {
        assertEquals("[]", new Row().toString());
        assertEquals("[1, Sam, null, true]", new Row(1, "Sam", null, true).toString());
    }
}