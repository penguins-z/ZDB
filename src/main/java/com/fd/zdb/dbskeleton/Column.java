package com.fd.zdb.dbskeleton;

public class Column {
    private final String name;
    private final DataType dataType;
    private final boolean nullable;

    public Column(String name, DataType dataType, boolean nullable) {
        validateInput(name, dataType);
        this.name = name;
        this.dataType = dataType;
        this.nullable = nullable;
    }
    private void validateInput(String name, DataType dataType) {
        if(name == null || name.isBlank() || dataType == null) {
            throw new IllegalArgumentException("Illegal column inputs");
        }
    }

    public String getName() {
        return name;
    }

    public DataType getDataType() {
        return dataType;
    }

    public boolean isNullable() {
        return nullable;
    }
}
