package com.fd.zdb.dbskeleton;

import java.util.HashMap;
import java.util.List;

public class Schema {
    private final String tableName;
    private HashMap<Column, Integer> columnMap;
    String primaryKeyColumn = "";

    public Schema(String tableName, Column... columns) {
        this.tableName = tableName;
        if(columns == null) throw new IllegalArgumentException("Columns is null");
        if(columns.length == 0) throw new IllegalArgumentException("No columns found");
        this.columnMap = new HashMap<>(columns.length);
        int idx = 0;
        for (Column column : columns) {
            this.columnMap.put(column, idx);
            idx++;
        }
    }
}
