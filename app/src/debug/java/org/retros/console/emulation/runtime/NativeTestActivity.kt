package org.retros.console.emulation.runtime

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import org.retros.console.data.LibraryRepository
import org.retros.console.data.SettingsRepository
import org.retros.console.execution.GameLaunchRequest

/** Direct QA entry into the real provider, restricted to existing library IDs or the original fixture. */
class NativeTestActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            try {
                val repository=GlobalContext.get().get<SettingsRepository>()
                val settings=repository.settings.first()
                if(intent.getBooleanExtra("diagnostic",false))NativeRuntime.diagnostic(this@NativeTestActivity,settings.theme,settings.values)
                else {
                    val gameId=requireNotNull(intent.getStringExtra("game_id"));require(gameId.length<=512)
                    val coreId=requireNotNull(intent.getStringExtra("core_id"));require(Regex("[a-z0-9_-]{1,64}").matches(coreId))
                    val library=GlobalContext.get().get<LibraryRepository>();library.refresh()
                    val game=library.games.value.single {it.id==gameId && !it.demo && !it.missing}
                    NativeRuntime.pinForLaunch(this@NativeTestActivity,repository,coreId)
                    val current=repository.settings.first()
                    val result=NativeExecutionProvider(this@NativeTestActivity,coreId).launch(this@NativeTestActivity,GameLaunchRequest(game,current.values+("native.theme" to current.theme.json())))
                    check(result is org.retros.console.emulator.LaunchResult.Dispatched) {"Provider did not dispatch"}
                }
            }catch(_: Exception){android.widget.Toast.makeText(this@NativeTestActivity,"Native test could not launch. Check the core and existing library entry.",android.widget.Toast.LENGTH_LONG).show()}
            finally{finish()}
        }
    }
}
