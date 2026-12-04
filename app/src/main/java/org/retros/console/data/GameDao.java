package org.retros.console.data;
import androidx.room.*;
import java.util.List;
@Dao public interface GameDao {
    @Query("SELECT * FROM games ORDER BY title COLLATE NOCASE") List<GameRow> all();
    @Insert(onConflict=OnConflictStrategy.REPLACE) void save(GameRow game);
    @Insert(onConflict=OnConflictStrategy.REPLACE) void saveAll(List<GameRow> games);
    @Query("DELETE FROM games WHERE root = :root") void removeRoot(String root);
    @Query("DELETE FROM games WHERE demo = 1") void removeDemo();
    @Query("DELETE FROM games WHERE id = :id") void remove(String id);
    @Query("SELECT milliseconds FROM play_sessions WHERE id = :id") Long sessionTime(String id);
    @Insert(onConflict=OnConflictStrategy.REPLACE) void saveSession(PlaySessionRow session);
}
