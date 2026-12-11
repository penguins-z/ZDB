package com.fd.zdb.dbskeleton;

import com.fd.zdb.exception.SchemaMismatchException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

public class Schema {
    private final String tableName;
    private final List<Column> columnsList;
    private final HashMap<String, Integer> columnMap;
    private final String primaryKeyColumn;
    private final int primaryKeyIndex;

    public Schema(String tableName, String primaryKeyColumn, Column... columns) {
        validateSchemaArgs(tableName, primaryKeyColumn, columns);

        this.tableName = tableName;
        this.primaryKeyColumn = primaryKeyColumn;
        this.columnsList = new ArrayList<>(Arrays.asList(columns));
        this.columnMap = new HashMap<>(columns.length);
        int idx = 0;
        for (Column column : columns) {
            validateColumn(column);
            this.columnMap.put(column.getName(), idx);
            idx++;
        }
        primaryKeyIndex = columnMap.get(primaryKeyColumn);
    }

    private void validateColumn(Column column) {
        if(column == null) throw new IllegalArgumentException("column is null");
        if(column.getName().isBlank()) throw new IllegalArgumentException("column name is blank");
        if(columnMap.containsKey(column.getName())) throw new IllegalArgumentException("column " + column.getName() + "already exists");
        // ISSUE - equalsIgnoreCase is a secondary verification, primary validity - schema creation code will store column names in lowercase
        // FIX - pass null as it is, so row.length and columns.length is always equal, when writing to file, if value is null skip it
        if(column.getName().equalsIgnoreCase(primaryKeyColumn) && column.isNullable()) throw new IllegalArgumentException("Primary key column " + primaryKeyColumn + " is null");
    }

    private void validateSchemaArgs(String tableName, String primaryKeyColumn, Column...columns) {
        if(tableName == null) throw new IllegalArgumentException("tableName is null");
        if(tableName.isEmpty()) throw new IllegalArgumentException("tableName is empty");

        if(primaryKeyColumn == null) throw new IllegalArgumentException("Primary key is null");
        if(primaryKeyColumn.isBlank()) throw new IllegalArgumentException("Primary key is blank");

        if(columns == null) throw new IllegalArgumentException("Columns is null");
        if(columns.length == 0) throw new IllegalArgumentException("No columns found");
    }

    private void validateRow(Object... row) {
        if(row == null) throw new SchemaMismatchException("row is null");
        if(row.length == 0) throw new SchemaMismatchException("row is empty");
        //wanted to check if row length and columns list length match but if input is null it wont be stored.. then should it be row.length() <= no of non-nullable fields and >= columnsList.length
        int idx = 0;
        for (Object value : row) {
            if(value == null) throw new IllegalArgumentException("value is null");

        }
    }

    public String getTableName() {
        return tableName;
    }

    public List<Column> getColumnsList() {
        return columnsList;
    }

    public int getPrimaryKeyIndex() {
        return primaryKeyIndex;
    }

    public int getColumnIndex(String columnName) {
        if(columnName == null) throw new IllegalArgumentException("columnName is null");
        if(columnName.isBlank()) throw new IllegalArgumentException("columnName is blank");

        Integer idx = columnMap.get(columnName.toLowerCase());
        // I know, i didn't use containsKey cause it uses two map lookups : one to check if key exists and one to get it, the block below reduces it to 1 lookup
        if(idx == null) throw  new IllegalArgumentException("column name not found");
        return idx;
    }
}
