package org.retros.console.data;
import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ColumnInfo;
import androidx.room.PrimaryKey;
@Entity(tableName="games")
public class GameRow {
    @PrimaryKey @NonNull public String id="";
    @NonNull public String title="", systemId="unknown", uri="", root="", relativePath="", sha256="", artwork="", artworkCredit="", description="", providerId="";
    public long size=0, modified=0, added=0, lastPlayed=0;
    public boolean favourite=false, missing=false, demo=false, systemOverride=false, titleOverride=false;
    public int raGameId=0;
    @NonNull @ColumnInfo(defaultValue="''") public String media="", raHash="", contentFormat="";
    @ColumnInfo(defaultValue="0") public long playedMillis=0;
    @ColumnInfo(defaultValue="0") public int playCount=0;
    @ColumnInfo(defaultValue="0") public boolean estimatedPlaytime=false;
}
