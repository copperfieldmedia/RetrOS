package org.retros.console.data;
import androidx.room.Database;
import androidx.room.RoomDatabase;
@Database(entities={GameRow.class,PlaySessionRow.class}, version=4, exportSchema=true)
public abstract class RetrosDatabase extends RoomDatabase {
    public abstract GameDao games();
    public static final androidx.room.migration.Migration MIGRATION_3_4 = new androidx.room.migration.Migration(3,4) {
        @Override public void migrate(androidx.sqlite.db.SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE games ADD COLUMN contentFormat TEXT NOT NULL DEFAULT ''");
        }
    };
    public static final androidx.room.migration.Migration MIGRATION_2_3 = new androidx.room.migration.Migration(2,3) {
        @Override public void migrate(androidx.sqlite.db.SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE games ADD COLUMN media TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE games ADD COLUMN raHash TEXT NOT NULL DEFAULT ''");
        }
    };
    public static final androidx.room.migration.Migration MIGRATION_1_2 = new androidx.room.migration.Migration(1,2) {
        @Override public void migrate(androidx.sqlite.db.SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE games ADD COLUMN playedMillis INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE games ADD COLUMN estimatedPlaytime INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE TABLE IF NOT EXISTS play_sessions (id TEXT NOT NULL PRIMARY KEY, milliseconds INTEGER NOT NULL)");
        }
    };
}
