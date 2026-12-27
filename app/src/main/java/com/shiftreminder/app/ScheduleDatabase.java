package com.shiftreminder.app;

import androidx.room.*;
import androidx.annotation.NonNull;
import java.util.List;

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
        @Query("SELECT * FROM boards ORDER BY rowid") public abstract List<Record> read();
        @Query("DELETE FROM boards") abstract void clear();
        @Insert abstract void insert(List<Record> records);
        @Transaction public void save(List<Record> records) {
            clear();
            insert(records);
        }
    }
    public abstract Boards boards();
}
