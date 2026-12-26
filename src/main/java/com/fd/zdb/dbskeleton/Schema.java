package com.fd.zdb.dbskeleton;

import com.fd.zdb.exception.SchemaMismatchException;

import java.util.*;

public class Schema {
    private final String tableName;
    private final List<Column> columnList;
    private final Map<String, Integer> columnMap;
    private final String primaryKeyColumn;
    private final int primaryKeyIndex;

    public Schema(String tableName, String primaryKeyColumn, Column... columns) {
        validateSchemaArgs(tableName, primaryKeyColumn, columns);

        this.tableName = tableName;
        this.primaryKeyColumn = primaryKeyColumn;
        // changing to List.copyof so immutable object, will change if need for [alter table] arises
        // ---this.columnList = new ArrayList<>(Arrays.asList(columns));--- old code..
        this.columnMap = new HashMap<>(columns.length);
        int idx = 0;
        for (Column column : columns) {
            validateColumn(column);
            this.columnMap.put(column.getName().toLowerCase(), idx);
            idx++;
        }
        //immutable copy...
        this.columnList = List.copyOf(Arrays.asList(columns));

        // I know, i didn't use containsKey cause it uses two map lookups : one to check if key exists and one to get it, the block below reduces it to 1 lookup, yayyy optimization!!
        Integer pkIdx = this.columnMap.get(primaryKeyColumn.toLowerCase());

        //IllegalArg instead of nosuchelement exception to maintain exception's uniformity for all invalid constructor args
        if (pkIdx == null)
            throw new IllegalArgumentException("Primary key column " + primaryKeyColumn + " is missing");
        this.primaryKeyIndex = pkIdx;
    }

    private void validateColumn(Column column) {
        if(column == null)
            throw new IllegalArgumentException("column is null");
        if(column.getName().isBlank())
            throw new IllegalArgumentException("column name is blank");
        if(columnMap.containsKey(column.getName().toLowerCase()))
            throw new IllegalArgumentException("column " + column.getName() + " already exists");
        // equalsIgnoreCase is a secondary verification, primary validity - schema creation code in constructor for loop will store column names in lowercase to map and list
        if(column.getName().equalsIgnoreCase(primaryKeyColumn) && column.isNullable())
            throw new IllegalArgumentException("Primary key column " + primaryKeyColumn + " cannot be nullable");
    }

    private void validateSchemaArgs(String tableName, String primaryKeyColumn, Column...columns) {
        if(tableName == null)
            throw new IllegalArgumentException("tableName is null");
        if(tableName.isBlank())
            throw new IllegalArgumentException("tableName is empty");

        if(primaryKeyColumn == null)
            throw new IllegalArgumentException("Primary key cannot be null");
        if(primaryKeyColumn.isBlank())
            throw new IllegalArgumentException("Primary key is blank");

        if(columns == null)
            throw new IllegalArgumentException("Columns is null");
        if(columns.length == 0)
            throw new IllegalArgumentException("No columns found");
    }

    public void validateRow(Row row) {
        if(row == null)
            throw new SchemaMismatchException("row is null");
        if(row.size() == 0)
            throw new SchemaMismatchException("row is empty");
        // wanted to check if row length and columns list length match but if input is null it wont be stored.. then should it be row.size() <= no of non-nullable fields and >= columnsList.size
        // FIX - yes store null too so row.size and columnList.size MUST be equal, later when writing to disk skip over null values at that point
        if(row.size() != columnList.size())
            throw new  SchemaMismatchException("Expected number of values : " + columnList.size() + " but received: " + row.size());

        for (int i = 0; i < row.size(); i++) {
            Object value = row.get(i);
            if(value == null && !columnList.get(i).isNullable())
                throw new SchemaMismatchException("value at index " + i + " is null in a non-nullable column");
            if(value != null) {
                switch(columnList.get(i).getDataType()) {
                    // instanceof works on objects only, which is not an issue here cause row is just an Object array which autoboxes all primitives into respective objects immediately on creation
                    case INT -> {
                        if(!(value instanceof Integer))
                            throw new SchemaMismatchException("value at index " + i + " must be of type integer");
                    }

                    case BIGINT -> {
                        if (!(value instanceof Long))
                            throw new SchemaMismatchException("value at index " + i + " must be of type long");
                    }

                    case VARCHAR -> {
                        if (!(value instanceof String))
                            throw new SchemaMismatchException("value at index " + i + " must be of type string");
                    }

                    case BOOLEAN -> {
                        if (!(value instanceof Boolean))
                            throw new SchemaMismatchException("value at index " + i + " must be of type boolean");
                    }
                    /*default not needed as column constructor guarantees dataType will be a non-null ENUM of dataType, detailed comment with example below:

                        > Now trace what happens if a user puts a Float (like 3.14f) into a Row for an INT column:
                        > columnList.get(idx).getDataType() returns DataType.INT.
                        > The switch enters case INT ->.
                        > Inside case INT ->, it checks if (!(value instanceof Integer)).
                        > 3.14f instanceof Integer is false → it immediately throws SchemaMismatchException.
                    */
                }
            }
        }
    }

    public String getTableName() {
        return tableName;
    }

    public List<Column> getColumnList() {
        //can return list as-is cause its a locked immutable copy made via List.copyOf, prevents O(N) scaling with queries, yay optimization!!
        return columnList;
    }

    public int getPrimaryKeyIndex() {
        return primaryKeyIndex;
    }

    public int getColumnIndex(String columnName) {
        if(columnName == null)
            throw new IllegalArgumentException("columnName is null");
        if(columnName.isBlank())
            throw new IllegalArgumentException("columnName is blank");

        Integer idx = columnMap.get(columnName.toLowerCase());
        // same reasoning as constructor map.get call, wondering if i should just make a function since the same code is used in two places even though its just a 2 line check...
        if(idx == null)
            throw  new IllegalArgumentException("column name not found");
        return idx;
    }
}
