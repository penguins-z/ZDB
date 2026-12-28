package com.fd.zdb.storage;

import com.fd.zdb.dbskeleton.Schema;
import com.fd.zdb.dbskeleton.Row;
import com.fd.zdb.dbskeleton.Column;
import com.fd.zdb.exception.SerializationException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class RowSerializer {
    public byte[] serialize(Schema schema, Row row) {
        if (schema == null) {
            throw new IllegalArgumentException("Schema cannot be null");
        }
        schema.validateRow(row);

        List<Column> columnList = schema.getColumnList();

        //Calculate number of bytes needed to hold the bits for every column
        int bitMapSize = (int) Math.ceil((double) columnList.size() / 8.0D);

        //Each bit = one column, so 1 byte can be used as a null bitmap for 8 columns
        byte[] bitMap = new byte[bitMapSize];

        //An array of byte arrays to store the strings in [utf 8 byte array format]
        byte[][] utf8VarcharArray = new byte[columnList.size()][];

        //total size in bytes for this row, will get incremented on reading row values, null values wont be added thus value cannot be predicted beforehand and varies at runtime
        int totalSize = bitMapSize;

        //fill null bitmap for nullcheck, utfvarchars and totalsize for buffer to use
        for(int i = 0; i < columnList.size(); i++) {
            if(row.get(i) == null) {
                bitMap[i / 8] |= 1 << (i % 8);
                continue;
            }
            switch(columnList.get(i).getDataType()) {
                case INT -> {
                    totalSize += Integer.BYTES;
                }

                case BIGINT -> {
                    totalSize +=  Long.BYTES;
                }

                case VARCHAR -> {
                    byte[] currentVarcharUtf = ((String) row.get(i)).getBytes(StandardCharsets.UTF_8);
                    utf8VarcharArray[i] = currentVarcharUtf;
                    //Integer size added cause each varchar has a prefix denoting its length so it can be deserialized since varchar lengths are not fixed
                    totalSize += Integer.BYTES + currentVarcharUtf.length;
                }

                case BOOLEAN -> {
                    totalSize += Byte.BYTES;
                }
            }
        }

        ByteBuffer buffer = ByteBuffer.allocate(totalSize);
        buffer.put(bitMap);
        for(int i = 0; i < columnList.size(); i++) {
            if(row.get(i) == null) {
                continue;
            }
            switch(columnList.get(i).getDataType()) {
                //typecast is needed to convert from object to primitives so we can use buffer's put"Primitive" method
                case INT -> {
                    buffer.putInt((int) row.get(i));
                }
                case BIGINT -> {
                    buffer.putLong((long) row.get(i));
                }
                case VARCHAR -> {
                    //put varchar length first to denote number of bytes to be read when deserializing
                    buffer.putInt(utf8VarcharArray[i].length);
                    //put the varchar itself
                    buffer.put(utf8VarcharArray[i]);
                }

                //cast to boolean then check, if true put 1 else put 0
                case BOOLEAN -> {
                    boolean b = (boolean) row.get(i);
                    buffer.put((byte) (b ? 1 : 0));
                }
            }
        }
        return buffer.array();
    }
    public Row deserialize(Schema schema, byte[] data) {
        if(schema == null) {
            throw new IllegalArgumentException("Schema cannot be null");
        }
        if(data == null) {
            throw new IllegalArgumentException("Data cannot be null");
        }
        List<Column> columnList = schema.getColumnList();
        int bitMapSize = (int) Math.ceil((double) columnList.size() / 8.0D);
        /* verify if data is larger than bitmap size to ensure bufferunderflow doesnt occur in scenarios like trying to deserialize table a's data
        with a larger table b's schema (wrong schema passed yes but has a chance of happening)
        */
        if(data.length < bitMapSize) {
            throw new SerializationException("Data size too small, check if correct schema is used");
        }
        ByteBuffer buffer = ByteBuffer.wrap(data);
        byte[] bitMap = new byte[bitMapSize];

        //read and store bitmap and move position cursor to start of actual data
        buffer.get(bitMap);

        Object[] row = new Object[columnList.size()];
        for(int i = 0; i < columnList.size(); i++) {

            //read bitmap's bit to check if column is nullable
            //critical issue: compare with zero as the returned value of the & operator is the number with the surviving 1's in bits, which can be any number
            //---boolean isNull = (bitMap[i / 8] & 1 << (i % 8)) == 1;---

            /* 1 << N creates that number as a 32 bit int so its prefix padded with leading 0's whereas in bitmap[i / 8] if byte starts with a 1 bit from the left, java's signed byte logic that
            starting with 1 as first bit must be prefix padded with leading 1's happens here
            now the bitwise & operator ensures only the target 1 bit from the bitmap byte survives (if there is a 1 in the bitmap's byte at given position), thus giving us the actual value
            */
            boolean isNull = (bitMap[i / 8] & 1 << (i % 8)) != 0;
            if(isNull) {
                if(!columnList.get(i).isNullable()) {
                    throw new SerializationException("Bitmap corrupted, bit flipped non-nullable column to null in table " + schema.getTableName());
                }
                row[i] = null;
                continue;
            }

            switch(columnList.get(i).getDataType()) {
                case INT -> {
                    if(buffer.remaining() < Integer.BYTES) {
                        throw new SerializationException("Data corrupt when trying to deserialize table " + schema.getTableName());
                    }
                    row[i] = buffer.getInt();
                }
                case BIGINT -> {
                    if(buffer.remaining() < Long.BYTES) {
                        throw new SerializationException("Data corrupt when trying to deserialize table " + schema.getTableName());
                    }
                    row[i] = buffer.getLong();
                }
                case VARCHAR -> {
                    if(buffer.remaining() < Integer.BYTES) {
                        throw new SerializationException("Data corrupt when trying to deserialize table " + schema.getTableName());
                    }

                    int varcharLength =  buffer.getInt();
                    if(varcharLength < 0 || buffer.remaining() < varcharLength) {
                        throw new SerializationException("Data corrupt when trying to deserialize table " + schema.getTableName());
                    }
                    //critical issue: buffer.get(byte[]) returns the entire bytearray buffer itself, so row will have a bytebuffer instead of a string
                    //---row[i] = new String(buffer.get(new byte[varcharLength]), StandardCharsets.UTF_8);---
                    byte[] varchar = new byte[varcharLength];
                    buffer.get(varchar);
                    row[i] = new String(varchar, StandardCharsets.UTF_8);

                }
                case BOOLEAN -> {
                    if(buffer.remaining() < Byte.BYTES) {
                        throw new SerializationException("Data corrupt when trying to deserialize table " + schema.getTableName());
                    }
                    byte b = buffer.get();
                    if(b != 0 && b != 1) {
                        throw new SerializationException("invalid boolean byte found, neither 0 nor 1 in table " + schema.getTableName());
                    }
                    row[i] = (b == 1);
                    }
                }
            }
        if (buffer.hasRemaining()) {
            throw new SerializationException("Unexpected trailing bytes : " + buffer.remaining() + " in table " + schema.getTableName());
        }

        return new Row(row);
        }
    }
