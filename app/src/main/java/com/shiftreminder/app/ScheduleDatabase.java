package com.shiftreminder.app;

import androidx.room.*;
import androidx.annotation.NonNull;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;

@Database(entities = ScheduleDatabase.Record.class, version = 1, exportSchema = false)
public abstract class ScheduleDatabase extends RoomDatabase {
    // A board is an aggregate: its cycle, exceptions, trades and alarms are saved together.
    @Entity(tableName = "boards")
    public static class Record {
        @PrimaryKey @NonNull public String id = "";
        @NonNull public String data = "";
        public boolean active;
        public boolean showSetup;
    }

    @Dao
    public static abstract class Boards {
        // A multi-megabyte board may exceed Android's CursorWindow. Read normal
        // boards together, then reassemble larger ones before decoding UTF-8.
        @Query("SELECT id, active, showSetup, CASE WHEN length(CAST(data AS BLOB)) > 262144 " +
               "THEN '' ELSE data END AS data FROM boards ORDER BY rowid")
        abstract List<Record> readSmall();

        @Query("SELECT substr(CAST(data AS BLOB), :offset, 262144) FROM boards WHERE id = :id")
        abstract byte[] chunk(String id, int offset);

        @Transaction public List<Record> read() {
            List<Record> rows = readSmall();
            for (Record row : rows) {
                if (!row.data.isEmpty()) continue;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] part;
                do {
                    part = chunk(row.id, bytes.size() + 1);
                    if (part == null || part.length == 0) break;
                    bytes.write(part, 0, part.length);
                } while (part.length == 262144);
                row.data = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
            return rows;
        }
        @Query("DELETE FROM boards") abstract void clear();
        @Insert abstract void insert(List<Record> records);
        @Transaction public void save(List<Record> records) {
            clear();
            insert(records);
        }
    }
    public abstract Boards boards();
}
