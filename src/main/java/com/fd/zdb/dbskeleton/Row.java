package com.fd.zdb.dbskeleton;

import java.util.Arrays;

public class Row {
    private final Object[] values;

    public Row(Object... values) {
        if (values == null) {
            throw new IllegalArgumentException("Row values cannot be null");
        }
        this.values = Arrays.copyOf(values, values.length);
    }

    public Object get(int index) {
        return values[index];
    }

    public int size() {
        return values.length;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Row other)) return false;
        return Arrays.equals(values, other.values);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(values);
    }

    @Override
    public String toString() {
        return Arrays.toString(values);
    }
}