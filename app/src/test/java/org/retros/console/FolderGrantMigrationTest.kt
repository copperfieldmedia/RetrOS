package org.retros.console
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.retros.console.library.FolderGrantMigration

class FolderGrantMigrationTest {
    @Test fun failureBetweenStoresRecoversIdempotentlyOnNextStartup()=runBlocking {
        var journal: Pair<String,String>?=null;var rowRoot="old";var settingRoot="old";var fail=true
        fun migration()=FolderGrantMigration(read={journal},write={journal=it},rows={old,new ->if(rowRoot==old)rowRoot=new},settings={old,new ->if(fail)throw IllegalStateException("Simulated settings storage failure");if(settingRoot==old)settingRoot=new})
        assertTrue(runCatching {migration().change("old","new")}.isFailure)
        assertEquals("new",rowRoot);assertEquals("old",settingRoot);assertEquals("old" to "new",journal)
        fail=false;migration().recover();assertEquals("new",rowRoot);assertEquals("new",settingRoot);assertNull(journal)
        migration().recover();assertEquals("new",rowRoot);assertEquals("new",settingRoot)
    }
    @Test fun failedJournalNeverMovesEitherStore()=runBlocking {
        var moved=false
        val m=FolderGrantMigration(read={null},write={throw IllegalStateException("disk full")},rows={_,_->moved=true},settings={_,_->moved=true})
        assertTrue(runCatching {m.change("old","new")}.isFailure);assertFalse(moved)
    }
}
