package com.fd.zdb.dbskeleton;

import com.fd.zdb.exception.DuplicateKeyException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class Table {
    private final Map<Object, Row> rows;
    private final Schema schema;

    public Table(Schema schema) {
        if(schema == null)
            throw new IllegalArgumentException("schema is null");
        this.schema = schema;
        this.rows = new HashMap<>();
    }

    public void insert(Row row) {
        schema.validateRow(row);
        Object primaryKey = row.get(schema.getPrimaryKeyIndex());

        //if a row exists with given pk, putIfAbsent returns that row, thus != null is equal to checking if a row exists with given key (pk)
        //putIfAbsent doesnt overwrite an existing row
        if(rows.putIfAbsent(primaryKey, row) != null)
            throw new DuplicateKeyException("Row with primary key " + primaryKey + " already exists");
    }

    public Optional<Row> getByPrimaryKey(Object primaryKey) {
        if (primaryKey == null)
            throw new IllegalArgumentException("Primary key cannot be null");

        return Optional.ofNullable(rows.get(primaryKey));
    }

    public boolean update(Row row) {
        schema.validateRow(row);
        Object primaryKey = row.get(schema.getPrimaryKeyIndex());

        //if success returns old row, else returns null
        return rows.replace(primaryKey, row) != null;
    }

    //delete is boolean and doesnt throw exception cause deleting a non existent record isnt considered a hard crash like trying to insert a invalid row
    public boolean delete(Object primaryKey) {
        if (primaryKey == null)
            throw new IllegalArgumentException("Primary key cannot be null");

        //if success returns old row, else returns null
        //works only because its a hashmap, so it checks hashcode and equals() while a treemap uses comparable so an argument that doesnt match the datatype of key will throw classcastexception
        return rows.remove(primaryKey) != null;
    }

    public List<Row> getAll() {
        return List.copyOf(rows.values());
    }

    public Schema getSchema() {
        return schema;
    }
}
