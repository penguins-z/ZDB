package com.fd.zdb.storage;

import com.fd.zdb.dbskeleton.Column;
import com.fd.zdb.dbskeleton.DataType;
import com.fd.zdb.dbskeleton.Row;
import com.fd.zdb.dbskeleton.Schema;
import com.fd.zdb.dbskeleton.Table;
import com.fd.zdb.exception.SchemaMismatchException;
import com.fd.zdb.exception.SerializationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class RowSerializerTest {

    private final RowSerializer serializer = new RowSerializer();

    private static Column col(String name, DataType type, boolean nullable) {
        return new Column(name, type, nullable);
    }

    private static Schema allTypesSchema(boolean nonPkNullable) {
        return new Schema("users", "id",
                col("id", DataType.INT, false),
                col("balance", DataType.BIGINT, nonPkNullable),
                col("name", DataType.VARCHAR, nonPkNullable),
                col("active", DataType.BOOLEAN, nonPkNullable),
                col("verified", DataType.BOOLEAN, nonPkNullable)
        );
    }

    // =========================================================================
    // 1. Round-Trip, Wire Format & Data Edge Cases
    // =========================================================================
    @Nested
    @DisplayName("Round-Trip & Wire Format")
    class RoundTripAndWireFormatTests {

        @Test
        void roundTrip_allTypesPopulated_exactByteLengthAndValues() {
            Schema s = allTypesSchema(false);
            Row input = new Row(42, 9_876_543_210L, "alice", true, false);

            byte[] bytes = serializer.serialize(s, input);

            // 1 (bitmap) + 4 (INT) + 8 (BIGINT) + (4 + 5 VARCHAR) + 1 (BOOL) + 1 (BOOL) = 24
            assertEquals(24, bytes.length);

            Row output = serializer.deserialize(s, bytes);
            assertEquals(input, output);
            assertEquals(input.hashCode(), output.hashCode());
        }

        @Test
        void wireFormat_bigEndianAndExactByteLayout() {
            Schema s = new Schema("wire", "i",
                    col("i", DataType.INT, false),
                    col("l", DataType.BIGINT, false),
                    col("v", DataType.VARCHAR, false),
                    col("b", DataType.BOOLEAN, false),
                    col("n", DataType.INT, true)
            );
            Row input = new Row(0x01020304, 0x0102030405060708L, "AB", true, null);

            byte[] actual = serializer.serialize(s, input);
            byte[] expected = new byte[]{
                    0x10,                                           // bitmap: bit 4 set (col 4 is null)
                    0x01, 0x02, 0x03, 0x04,                         // INT (Big-Endian)
                    0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, // BIGINT (Big-Endian)
                    0x00, 0x00, 0x00, 0x02,                         // VARCHAR length = 2 (Big-Endian)
                    0x41, 0x42,                                     // "AB" in UTF-8
                    0x01                                            // BOOLEAN true
            };

            assertArrayEquals(expected, actual);
            assertEquals(input, serializer.deserialize(s, actual));
        }

        @Test
        void roundTrip_numericExtremes_intAndBigInt() {
            Schema s = new Schema("extremes", "iMin",
                    col("iMin", DataType.INT, false),
                    col("iMax", DataType.INT, false),
                    col("iZero", DataType.INT, false),
                    col("iNegOne", DataType.INT, false),
                    col("lMin", DataType.BIGINT, false),
                    col("lMax", DataType.BIGINT, false),
                    col("lZero", DataType.BIGINT, false),
                    col("lNegOne", DataType.BIGINT, false)
            );
            Row input = new Row(
                    Integer.MIN_VALUE, Integer.MAX_VALUE, 0, -1,
                    Long.MIN_VALUE, Long.MAX_VALUE, 0L, -1L
            );

            byte[] bytes = serializer.serialize(s, input);
            assertEquals(1 + 4 * Integer.BYTES + 4 * Long.BYTES, bytes.length);
            assertEquals(input, serializer.deserialize(s, bytes));
        }

        @Test
        void roundTrip_varcharEmptyVsNull_distinctRepresentation() {
            Schema s = new Schema("strings", "emptyPk",
                    col("emptyPk", DataType.VARCHAR, false),
                    col("nullStr", DataType.VARCHAR, true),
                    col("emptyNullable", DataType.VARCHAR, true)
            );
            Row input = new Row("", null, "");

            byte[] bytes = serializer.serialize(s, input);
            // 1 (bitmap: bit 1 set = 0x02) + 4 (len 0) + 0 (null) + 4 (len 0) = 9 bytes
            assertEquals(9, bytes.length);
            assertEquals((byte) 0x02, bytes[0]);

            Row output = serializer.deserialize(s, bytes);
            assertEquals("", output.get(0));
            assertNull(output.get(1));
            assertEquals("", output.get(2));
            assertEquals(input, output);
        }

        @Test
        void roundTrip_varcharMultiByteUtf8_1to4ByteCodePoints() {
            Schema s = new Schema("utf8", "ascii",
                    col("ascii", DataType.VARCHAR, false),   // 1-byte UTF-8
                    col("latin", DataType.VARCHAR, false),   // 2-byte UTF-8
                    col("tamil", DataType.VARCHAR, false),   // 3-byte UTF-8
                    col("emoji", DataType.VARCHAR, false),   // 4-byte UTF-8 (surrogate pairs)
                    col("mixed", DataType.VARCHAR, false)
            );
            String ascii = "Hello, zdb!";
            String latin = "café résumé naïve";
            String tamil = "வணக்கம் உலகம்";
            String emoji = "🚀🔥💾⚡";
            String mixed = "id=1: café / தமிழ் / 🧪";
            Row input = new Row(ascii, latin, tamil, emoji, mixed);

            byte[] bytes = serializer.serialize(s, input);
            int expectedLen = 1
                    + (4 + ascii.getBytes(StandardCharsets.UTF_8).length)
                    + (4 + latin.getBytes(StandardCharsets.UTF_8).length)
                    + (4 + tamil.getBytes(StandardCharsets.UTF_8).length)
                    + (4 + emoji.getBytes(StandardCharsets.UTF_8).length)
                    + (4 + mixed.getBytes(StandardCharsets.UTF_8).length);
            assertEquals(expectedLen, bytes.length);
            assertEquals(input, serializer.deserialize(s, bytes));
        }

        @Test
        void roundTrip_varcharWithEmbeddedNullBytesAndControlChars() {
            Schema s = new Schema("ctrl", "onlyNul",
                    col("onlyNul", DataType.VARCHAR, false),
                    col("embeddedNul", DataType.VARCHAR, false),
                    col("whitespace", DataType.VARCHAR, false)
            );
            Row input = new Row("\u0000", "before\u0000after\u0000end", " \t\r\n ");

            byte[] bytes = serializer.serialize(s, input);
            assertEquals(input, serializer.deserialize(s, bytes));
        }

        @Test
        void roundTrip_largeVarchar_over100KB() {
            Schema s = new Schema("large", "id",
                    col("id", DataType.INT, false),
                    col("payload", DataType.VARCHAR, false),
                    col("tail", DataType.BOOLEAN, false)
            );
            String largePayload = "a1éவ🚀".repeat(12_000);
            Row input = new Row(7, largePayload, true);

            byte[] bytes = serializer.serialize(s, input);
            assertEquals(input, serializer.deserialize(s, bytes));
        }

        @Test
        void roundTrip_backToBackVarcharsWithNullsBetweenThem() {
            Schema s = new Schema("multi_v", "id",
                    col("id", DataType.INT, false),
                    col("v0", DataType.VARCHAR, true),
                    col("v1", DataType.VARCHAR, true),
                    col("v2", DataType.VARCHAR, true),
                    col("v3", DataType.VARCHAR, true),
                    col("v4", DataType.VARCHAR, true)
            );
            Row input = new Row(1, "", null, "middle", "", null);

            byte[] bytes = serializer.serialize(s, input);
            assertEquals(input, serializer.deserialize(s, bytes));
        }

        @Test
        void roundTrip_allNonPkColumnsNull_pkFirstAndPkLast() {
            // PK at index 0 (INT), columns 1..4 all null
            Schema pkFirst = allTypesSchema(true);
            Row inputFirst = new Row(101, null, null, null, null);
            byte[] bytesFirst = serializer.serialize(pkFirst, inputFirst);
            assertEquals(1 + Integer.BYTES, bytesFirst.length);
            assertEquals((byte) 0b0001_1110, bytesFirst[0]);
            assertEquals(inputFirst, serializer.deserialize(pkFirst, bytesFirst));

            // PK at index 7 (BOOLEAN), columns 0..6 all null -> bitmap = 0x7F
            Schema pkLast = new Schema("pk_last", "c7",
                    col("c0", DataType.INT, true),
                    col("c1", DataType.INT, true),
                    col("c2", DataType.INT, true),
                    col("c3", DataType.INT, true),
                    col("c4", DataType.INT, true),
                    col("c5", DataType.INT, true),
                    col("c6", DataType.INT, true),
                    col("c7", DataType.BOOLEAN, false)
            );
            Row inputLast = new Row(null, null, null, null, null, null, null, true);
            byte[] bytesLast = serializer.serialize(pkLast, inputLast);
            assertEquals(1 + Byte.BYTES, bytesLast.length);
            assertEquals((byte) 0x7F, bytesLast[0]);
            assertEquals(inputLast, serializer.deserialize(pkLast, bytesLast));
        }

        @Test
        void roundTrip_singleColumnSchema_allTypes() {
            Schema sInt = new Schema("s_int", "c", col("c", DataType.INT, false));
            Schema sBig = new Schema("s_big", "c", col("c", DataType.BIGINT, false));
            Schema sVar = new Schema("s_var", "c", col("c", DataType.VARCHAR, false));
            Schema sBool = new Schema("s_bool", "c", col("c", DataType.BOOLEAN, false));

            assertEquals(new Row(123), serializer.deserialize(sInt, serializer.serialize(sInt, new Row(123))));
            assertEquals(new Row(123L), serializer.deserialize(sBig, serializer.serialize(sBig, new Row(123L))));
            assertEquals(new Row("x"), serializer.deserialize(sVar, serializer.serialize(sVar, new Row("x"))));
            assertEquals(new Row(""), serializer.deserialize(sVar, serializer.serialize(sVar, new Row(""))));
            assertEquals(new Row(true), serializer.deserialize(sBool, serializer.serialize(sBool, new Row(true))));
            assertEquals(new Row(false), serializer.deserialize(sBool, serializer.serialize(sBool, new Row(false))));
        }

        @Test
        void roundTrip_isDeterministicAndIdempotent() {
            Schema s = allTypesSchema(true);
            Row input = new Row(99, null, "café", true, null);

            byte[] first = serializer.serialize(s, input);
            byte[] second = serializer.serialize(s, input);
            assertArrayEquals(first, second);

            Row decoded = serializer.deserialize(s, first);
            byte[] reserialized = serializer.serialize(s, decoded);
            assertArrayEquals(first, reserialized);
        }
    }

    // =========================================================================
    // 2. Bitmap Boundaries, Signed Byte Sign-Extension & Bit-Leakage Isolation
    // =========================================================================
    @Nested
    @DisplayName("Bitmap Boundaries & Bit Isolation")
    class BitmapBoundaryTests {

        private Schema nIntColumnsWithPkAt(int count, int pkIndex) {
            Column[] cols = new Column[count];
            for (int i = 0; i < count; i++) {
                cols[i] = col("c" + i, DataType.INT, i != pkIndex);
            }
            return new Schema("cols_" + count + "_pk_" + pkIndex, "c" + pkIndex, cols);
        }

        @Test
        void bitmap_exactByteBoundaries_1_7_8_9_15_16_17_24_25Columns() {
            int[] columnCounts = {1, 7, 8, 9, 15, 16, 17, 24, 25};
            for (int count : columnCounts) {
                Column[] cols = new Column[count];
                cols[0] = col("c0", DataType.BOOLEAN, false);
                for (int i = 1; i < count; i++) {
                    cols[i] = col("c" + i, DataType.INT, true);
                }
                Schema s = new Schema("b_" + count, "c0", cols);

                Object[] values = new Object[count];
                values[0] = true; // only PK populated, all other columns null
                Row input = new Row(values);

                byte[] bytes = serializer.serialize(s, input);
                int expectedBitmapBytes = (count + 7) / 8;
                assertEquals(expectedBitmapBytes + Byte.BYTES, bytes.length,
                        "Wrong serialized length for " + count + " columns");
                assertEquals(input, serializer.deserialize(s, bytes));
            }
        }

        @Test
        void bitmap_bit7AndBit15SignedByteNegative128_noSignExtensionLeak() {
            // Bit 7 in byte 0 -> -128 (0x80)
            Schema s8 = nIntColumnsWithPkAt(8, 0);
            Row input8 = new Row(10, 20, 30, 40, 50, 60, 70, null);
            byte[] bytes8 = serializer.serialize(s8, input8);
            assertEquals(1 + 7 * Integer.BYTES, bytes8.length);
            assertEquals((byte) 0x80, bytes8[0]);
            assertEquals(-128, bytes8[0]);
            assertEquals(input8, serializer.deserialize(s8, bytes8));

            // Bit 15 (bit 7 of byte 1) -> -128 (0x80)
            Schema s16 = nIntColumnsWithPkAt(16, 0);
            Object[] vals16 = new Object[16];
            for (int i = 0; i < 15; i++) vals16[i] = i;
            vals16[15] = null;
            Row input16 = new Row(vals16);
            byte[] bytes16 = serializer.serialize(s16, input16);
            assertEquals(2 + 15 * Integer.BYTES, bytes16.length);
            assertEquals((byte) 0x00, bytes16[0]);
            assertEquals((byte) 0x80, bytes16[1]);
            assertEquals(-128, bytes16[1]);
            assertEquals(input16, serializer.deserialize(s16, bytes16));
        }

        @Test
        void bitmap_singleNullIsolation_everyPosition0Through16_catchesEqualsOneAndBitLeaks() {
            int colCount = 17; // 3 bitmap bytes: [0..7], [8..15], [16]

            for (int nullIdx = 0; nullIdx < colCount; nullIdx++) {
                // Keep PK on a different column so nullIdx itself can be nullable
                int pkIdx = (nullIdx == 0) ? 1 : 0;
                Schema s = nIntColumnsWithPkAt(colCount, pkIdx);

                Object[] values = new Object[colCount];
                for (int i = 0; i < colCount; i++) {
                    values[i] = (i == nullIdx) ? null : (1000 + i);
                }
                Row input = new Row(values);

                byte[] bytes = serializer.serialize(s, input);
                assertEquals(3 + (colCount - 1) * Integer.BYTES, bytes.length);

                // Verify ONLY the exact target bit in the exact target byte is set
                for (int b = 0; b < 3; b++) {
                    byte expectedByte = (b == nullIdx / 8) ? (byte) (1 << (nullIdx % 8)) : 0;
                    assertEquals(expectedByte, bytes[b],
                            "Bitmap byte " + b + " wrong when only column " + nullIdx + " is null");
                }

                assertEquals(input, serializer.deserialize(s, bytes),
                        "Round-trip failed when only column " + nullIdx + " is null");
            }
        }

        @Test
        void bitmap_singleNonNullIsolation_everyPosition0Through16() {
            int colCount = 17;

            for (int nonNullIdx = 0; nonNullIdx < colCount; nonNullIdx++) {
                // Make nonNullIdx the PK; all other 16 columns are nullable and set to null
                Schema s = nIntColumnsWithPkAt(colCount, nonNullIdx);
                Object[] values = new Object[colCount];
                values[nonNullIdx] = 500 + nonNullIdx;
                Row input = new Row(values);

                byte[] bytes = serializer.serialize(s, input);
                assertEquals(3 + Integer.BYTES, bytes.length);
                assertEquals(input, serializer.deserialize(s, bytes));
            }
        }

        @Test
        void bitmap_alternatingNullsAcrossByteBoundaries_bothPatterns() {
            int colCount = 20;

            // Pattern A: odd indices null (0xAA = 1010_1010 -> negative byte)
            Schema sOddNull = nIntColumnsWithPkAt(colCount, 0);
            Object[] valsA = new Object[colCount];
            for (int i = 0; i < colCount; i++) {
                valsA[i] = (i % 2 == 1) ? null : (i * 10);
            }
            Row rowA = new Row(valsA);
            byte[] bytesA = serializer.serialize(sOddNull, rowA);
            assertEquals((byte) 0xAA, bytesA[0]);
            assertEquals((byte) 0xAA, bytesA[1]);
            assertEquals(rowA, serializer.deserialize(sOddNull, bytesA));

            // Pattern B: even indices null (0x55 = 0101_0101)
            Schema sEvenNull = nIntColumnsWithPkAt(colCount, 1);
            Object[] valsB = new Object[colCount];
            for (int i = 0; i < colCount; i++) {
                valsB[i] = (i % 2 == 0) ? null : (i * 10);
            }
            Row rowB = new Row(valsB);
            byte[] bytesB = serializer.serialize(sEvenNull, rowB);
            assertEquals((byte) 0x55, bytesB[0]);
            assertEquals((byte) 0x55, bytesB[1]);
            assertEquals(rowB, serializer.deserialize(sEvenNull, bytesB));
        }
    }

    // =========================================================================
    // 3. Argument & Schema Validation
    // =========================================================================
    @Nested
    @DisplayName("Argument & Schema Validation")
    class ValidationTests {

        @Test
        void serialize_nullSchema_throwsIllegalArgumentException() {
            Row r = new Row(1);
            assertThrows(IllegalArgumentException.class, () -> serializer.serialize(null, r));
        }

        @Test
        void serialize_nullRowAndEmptyRow_throwsSchemaMismatchException() {
            Schema s = allTypesSchema(true);
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(s, null));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(s, new Row()));
        }

        @Test
        void serialize_nullInNotNullColumn_pkAndNonPkEachDataType_throwsSchemaMismatchException() {
            Schema sInt = new Schema("t1", "c", col("c", DataType.INT, false));
            Schema sBig = new Schema("t2", "c", col("c", DataType.BIGINT, false));
            Schema sVar = new Schema("t3", "c", col("c", DataType.VARCHAR, false));
            Schema sBool = new Schema("t4", "c", col("c", DataType.BOOLEAN, false));

            Row singleNull = new Row((Object) null);
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sInt, singleNull));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sBig, singleNull));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sVar, singleNull));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sBool, singleNull));

            // Non-PK non-nullable column set to null
            Schema allNotNull = allTypesSchema(false);
            assertThrows(SchemaMismatchException.class,
                    () -> serializer.serialize(allNotNull, new Row(1, null, "a", true, false)));
            assertThrows(SchemaMismatchException.class,
                    () -> serializer.serialize(allNotNull, new Row(1, 2L, null, true, false)));
            assertThrows(SchemaMismatchException.class,
                    () -> serializer.serialize(allNotNull, new Row(1, 2L, "a", null, false)));
        }

        @Test
        void serialize_columnCountMismatch_tooFewAndTooMany_throwsSchemaMismatchException() {
            Schema s = new Schema("t", "a",
                    col("a", DataType.INT, false),
                    col("b", DataType.INT, false));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(s, new Row(1)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(s, new Row(1, 2, 3)));
        }

        @Test
        void serialize_typeMismatches_throwsSchemaMismatchExceptionWithoutClassCastLeak() {
            Schema sInt = new Schema("t1", "c", col("c", DataType.INT, false));
            Schema sBig = new Schema("t2", "c", col("c", DataType.BIGINT, false));
            Schema sVar = new Schema("t3", "c", col("c", DataType.VARCHAR, false));
            Schema sBool = new Schema("t4", "c", col("c", DataType.BOOLEAN, false));

            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sInt, new Row("not-an-int")));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sInt, new Row(1L)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sInt, new Row(1.5f)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sInt, new Row((short) 1)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sBig, new Row(1)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sBig, new Row(1.0d)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sVar, new Row(123)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sBool, new Row(1)));
            assertThrows(SchemaMismatchException.class, () -> serializer.serialize(sBool, new Row("true")));
        }

        @Test
        void deserialize_nullArguments_throwsIllegalArgumentException() {
            Schema s = allTypesSchema(true);
            assertThrows(IllegalArgumentException.class, () -> serializer.deserialize(null, new byte[]{0}));
            assertThrows(IllegalArgumentException.class, () -> serializer.deserialize(s, null));
            assertThrows(IllegalArgumentException.class, () -> serializer.deserialize(null, null));
        }
    }

    // =========================================================================
    // 4. Corruption, Truncation & Malformed Payload Guards
    // =========================================================================
    @Nested
    @DisplayName("Corruption & Truncation Guards")
    class CorruptionGuardTests {

        @Test
        void deserialize_emptyByteArray_throwsSerializationException() {
            Schema s = new Schema("t", "c", col("c", DataType.INT, false));
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, new byte[0]));
        }

        @Test
        void deserialize_truncatedMultiByteBitmap_throwsSerializationException() {
            Column[] cols9 = new Column[9];
            cols9[0] = col("c0", DataType.INT, false);
            for (int i = 1; i < 9; i++) {
                cols9[i] = col("c" + i, DataType.INT, true);
            }
            Schema s9 = new Schema("t9", "c0", cols9);

            // 9 columns require a 2-byte bitmap
            assertThrows(SerializationException.class, () -> serializer.deserialize(s9, new byte[0]));
            assertThrows(SerializationException.class, () -> serializer.deserialize(s9, new byte[1]));

            Column[] cols17 = new Column[17];
            cols17[0] = col("c0", DataType.INT, false);
            for (int i = 1; i < 17; i++) {
                cols17[i] = col("c" + i, DataType.INT, true);
            }
            Schema s17 = new Schema("t17", "c0", cols17);

            // 17 columns require a 3-byte bitmap
            assertThrows(SerializationException.class, () -> serializer.deserialize(s17, new byte[0]));
            assertThrows(SerializationException.class, () -> serializer.deserialize(s17, new byte[1]));
            assertThrows(SerializationException.class, () -> serializer.deserialize(s17, new byte[2]));
        }

        @Test
        void deserialize_everySingleTruncationPrefix_throwsSerializationException() {
            Schema s = new Schema("trunc", "i",
                    col("i", DataType.INT, false),
                    col("l", DataType.BIGINT, false),
                    col("v", DataType.VARCHAR, false),
                    col("b", DataType.BOOLEAN, false)
            );
            byte[] valid = serializer.serialize(s, new Row(42, 1234567890123L, "hello", true));

            for (int cutLen = 0; cutLen < valid.length; cutLen++) {
                byte[] truncated = Arrays.copyOf(valid, cutLen);
                int lenCopy = cutLen;
                assertThrows(SerializationException.class,
                        () -> serializer.deserialize(s, truncated),
                        "Expected SerializationException when truncated to " + lenCopy + " of " + valid.length + " bytes");
            }
        }

        @Test
        void deserialize_corruptedNotNullBit_atBit0Bit7Bit8AndBit15_throwsSerializationException() {
            Column[] cols = new Column[16];
            Object[] vals = new Object[16];
            for (int i = 0; i < 16; i++) {
                cols[i] = col("c" + i, DataType.INT, false);
                vals[i] = i;
            }
            Schema s = new Schema("not_null_16", "c0", cols);
            byte[] valid = serializer.serialize(s, new Row(vals));

            // Flip bit 0 (PK column, byte 0 LSB)
            byte[] flipBit0 = valid.clone();
            flipBit0[0] |= (1 << 0);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, flipBit0));

            // Flip bit 7 (byte 0 sign bit -> -128)
            byte[] flipBit7 = valid.clone();
            flipBit7[0] |= (1 << 7);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, flipBit7));

            // Flip bit 8 (byte 1 LSB)
            byte[] flipBit8 = valid.clone();
            flipBit8[1] |= (1 << 0);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, flipBit8));

            // Flip bit 15 (byte 1 sign bit -> -128)
            byte[] flipBit15 = valid.clone();
            flipBit15[1] |= (1 << 7);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, flipBit15));
        }

        @Test
        void deserialize_nullableBitFlippedZeroToOne_caughtByTrailingBytesGuard() {
            Schema s = new Schema("flip", "a",
                    col("a", DataType.INT, false),
                    col("b", DataType.INT, true));
            byte[] data = serializer.serialize(s, new Row(10, 20));
            // Mark column 1 as null without removing its 4 payload bytes
            data[0] |= (1 << 1);

            assertThrows(SerializationException.class, () -> serializer.deserialize(s, data));
        }

        @Test
        void deserialize_nullableBitFlippedOneToZero_caughtByUnderflowGuard() {
            Schema s = new Schema("flip", "a",
                    col("a", DataType.INT, false),
                    col("b", DataType.INT, true));
            byte[] data = serializer.serialize(s, new Row(10, null));
            // Mark column 1 as non-null even though its 4 bytes were never written
            data[0] &= ~(1 << 1);

            assertThrows(SerializationException.class, () -> serializer.deserialize(s, data));
        }

        @Test
        void deserialize_everyInvalidBooleanByte_all256ValuesChecked() {
            Schema s = new Schema("bool_test", "flag", col("flag", DataType.BOOLEAN, false));

            for (int v = Byte.MIN_VALUE; v <= Byte.MAX_VALUE; v++) {
                byte[] data = new byte[]{0x00, (byte) v};
                if (v == 0) {
                    assertEquals(false, serializer.deserialize(s, data).get(0));
                } else if (v == 1) {
                    assertEquals(true, serializer.deserialize(s, data).get(0));
                } else {
                    int byteVal = v;
                    assertThrows(SerializationException.class,
                            () -> serializer.deserialize(s, data),
                            "Invalid boolean byte " + byteVal + " should be rejected");
                }
            }
        }

        @Test
        void deserialize_varcharLengthCorruption_truncatedPrefixNegativeMinMaxAndOffByOne() {
            Schema s = new Schema("v_corrupt", "name", col("name", DataType.VARCHAR, false));
            byte[] valid = serializer.serialize(s, new Row("hello")); // [0x00, 0,0,0,5, 'h','e','l','l','o']

            // 0. Truncated inside the 4-byte length prefix (0, 1, 2, 3 bytes after bitmap)
            for (int lenBytes = 0; lenBytes < Integer.BYTES; lenBytes++) {
                byte[] partial = Arrays.copyOf(valid, 1 + lenBytes);
                assertThrows(SerializationException.class, () -> serializer.deserialize(s, partial));
            }

            // 1. Negative length: -1 (0xFFFFFFFF)
            byte[] negOne = valid.clone();
            ByteBuffer.wrap(negOne, 1, 4).putInt(-1);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, negOne));

            // 2. Integer.MIN_VALUE (0x80000000)
            byte[] minInt = valid.clone();
            ByteBuffer.wrap(minInt, 1, 4).putInt(Integer.MIN_VALUE);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, minInt));

            // 3. Integer.MAX_VALUE (must NOT attempt 2GB allocation / OOM)
            byte[] maxInt = valid.clone();
            ByteBuffer.wrap(maxInt, 1, 4).putInt(Integer.MAX_VALUE);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, maxInt));

            // 4. Inflated length off by +1 (claims 6 bytes, only 5 present)
            byte[] plusOne = valid.clone();
            ByteBuffer.wrap(plusOne, 1, 4).putInt(6);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, plusOne));

            // 5. Deflated length off by -1 (claims 4 bytes, leaves 1 trailing byte)
            byte[] minusOne = valid.clone();
            ByteBuffer.wrap(minusOne, 1, 4).putInt(4);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, minusOne));

            // 6. Zero length with leftover string bytes -> caught by trailing guard
            byte[] zeroLen = valid.clone();
            ByteBuffer.wrap(zeroLen, 1, 4).putInt(0);
            assertThrows(SerializationException.class, () -> serializer.deserialize(s, zeroLen));
        }

        @Test
        void deserialize_trailingGarbageBytes_nonNullAndMinimalRows() {
            Schema s = new Schema("trail", "a",
                    col("a", DataType.BOOLEAN, false),
                    col("b", DataType.INT, true));

            byte[] fullRow = serializer.serialize(s, new Row(true, 5));
            assertThrows(SerializationException.class,
                    () -> serializer.deserialize(s, Arrays.copyOf(fullRow, fullRow.length + 1)));
            assertThrows(SerializationException.class,
                    () -> serializer.deserialize(s, Arrays.copyOf(fullRow, fullRow.length + 16)));

            // Minimal row (PK + null col) with 1 extra garbage byte
            byte[] minimalRow = serializer.serialize(s, new Row(false, null));
            assertThrows(SerializationException.class,
                    () -> serializer.deserialize(s, Arrays.copyOf(minimalRow, minimalRow.length + 1)));
        }

        @Test
        void deserialize_wrongSchema_crossTableMismatchIncludingBitmapSizeUnderflow() {
            Schema twoCols = new Schema("table_a", "a",
                    col("a", DataType.INT, false), col("b", DataType.INT, false));
            Schema fourCols = new Schema("table_b", "a",
                    col("a", DataType.INT, false), col("b", DataType.INT, false),
                    col("c", DataType.INT, false), col("d", DataType.INT, false));

            byte[] twoColBytes = serializer.serialize(twoCols, new Row(1, 2));
            byte[] fourColBytes = serializer.serialize(fourCols, new Row(1, 2, 3, 4));

            // Smaller row read with larger schema -> underflow
            assertThrows(SerializationException.class, () -> serializer.deserialize(fourCols, twoColBytes));
            // Larger row read with smaller schema -> trailing bytes
            assertThrows(SerializationException.class, () -> serializer.deserialize(twoCols, fourColBytes));

            // Tiny 2-byte row (1-byte bitmap + 1-byte boolean PK) read with a 17-column schema (3-byte bitmap)
            Schema tinyTable = new Schema("tiny", "flag", col("flag", DataType.BOOLEAN, false));
            Column[] cols17 = new Column[17];
            cols17[0] = col("c0", DataType.INT, false);
            for (int i = 1; i < 17; i++) cols17[i] = col("c" + i, DataType.INT, true);
            Schema wideTable = new Schema("wide", "c0", cols17);

            byte[] tinyBytes = serializer.serialize(tinyTable, new Row(true)); // 2 bytes
            assertEquals(2, tinyBytes.length);
            assertThrows(SerializationException.class, () -> serializer.deserialize(wideTable, tinyBytes));
        }
    }

    // =========================================================================
    // 5. Leaky State, Aliasing, Table Integration & Concurrency Isolation
    // =========================================================================
    @Nested
    @DisplayName("Aliasing, Table Compatibility & Concurrency Isolation")
    class IsolationAndLeakTests {

        @Test
        void mutatingInputByteArrayAfterDeserialize_doesNotCorruptReturnedRow() {
            Schema s = allTypesSchema(false);
            Row input = new Row(77, 888L, "immutable-check", true, false);
            byte[] data = serializer.serialize(s, input);

            Row output = serializer.deserialize(s, data);
            Arrays.fill(data, (byte) 0xFF);

            assertEquals(input, output);
        }

        @Test
        void mutatingReturnedByteArrayFromSerialize_doesNotAffectFutureCalls() {
            Schema s = allTypesSchema(false);
            Row input = new Row(77, 888L, "fresh-buffer", true, false);

            byte[] first = serializer.serialize(s, input);
            byte[] snapshot = first.clone();
            Arrays.fill(first, (byte) 0x00);

            byte[] second = serializer.serialize(s, input);
            assertArrayEquals(snapshot, second);
        }

        @Test
        void deserializedRow_worksWithTableInsertAndPrimaryKeyLookup() {
            Schema s = allTypesSchema(true);
            Table table = new Table(s);
            Row original = new Row(42, null, "ferdin-café", true, null);

            byte[] diskBytes = serializer.serialize(s, original);
            Row restored = serializer.deserialize(s, diskBytes);

            table.insert(restored);
            assertTrue(table.getByPrimaryKey(42).isPresent());
            assertEquals(original, table.getByPrimaryKey(42).get());
        }

        @Test
        void serializerInstance_isStatelessAndThreadSafe() throws Exception {
            Schema s = allTypesSchema(true);
            int threads = 8;
            int iterationsPerThread = 500;
            ExecutorService pool = Executors.newFixedThreadPool(threads);

            try {
                List<Callable<Void>> tasks = new ArrayList<>();
                for (int t = 0; t < threads; t++) {
                    int threadId = t;
                    tasks.add(() -> {
                        for (int i = 0; i < iterationsPerThread; i++) {
                            Row input = new Row(
                                    threadId * 1000 + i,
                                    (i % 3 == 0) ? null : (long) (threadId * 100_000 + i),
                                    (i % 5 == 0) ? null : ("t" + threadId + "-café-" + i),
                                    i % 2 == 0,
                                    (i % 7 == 0) ? null : (threadId % 2 == 0)
                            );
                            byte[] bytes = serializer.serialize(s, input);
                            Row output = serializer.deserialize(s, bytes);
                            assertEquals(input, output);
                        }
                        return null;
                    });
                }

                for (Future<Void> f : pool.invokeAll(tasks)) {
                    f.get();
                }
            } finally {
                pool.shutdownNow();
            }
        }
    }
}