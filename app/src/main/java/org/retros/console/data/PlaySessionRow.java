package org.retros.console.data;
import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
@Entity(tableName="play_sessions")
public class PlaySessionRow {
    @PrimaryKey @NonNull public String id="";
    public long milliseconds=0;
}
