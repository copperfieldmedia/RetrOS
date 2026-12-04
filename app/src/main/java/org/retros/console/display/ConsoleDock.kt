package org.retros.console.display

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.AtomicFile
import android.view.Display
import java.io.File
import org.retros.console.HdmiConsoleActivity
import org.retros.console.MainActivity
import org.retros.console.startup.ConsoleLauncher

/** HOME and the native player run in separate processes. Persist only the output
 * preference, then resolve it against the displays Android reports for this launch. */
internal object ConsoleDock {
    private fun file(context: Context) = File(context.filesDir, "console-output.txt")

    fun preference(context: Context): String = runCatching {
        val base=file(context)
        val published=if(base.isFile) base else File(base.path+".bak")
        published.bufferedReader().use { it.readLine() }?.takeIf { it.length in 1..512 }
    }.getOrNull() ?: "auto"

    @Synchronized fun remember(context: Context, output: String) {
        if (output.length !in 1..512 || output == preference(context)) return
        val target = AtomicFile(file(context))
        val stream = target.startWrite()
        try {
            stream.write(output.toByteArray(Charsets.UTF_8))
            target.finishWrite(stream)
        } catch (e: Exception) { target.failWrite(stream); throw e }
    }

    @Suppress("DEPRECATION")
    fun current(activity: Activity): Int = activity.window.decorView.display?.displayId ?: runCatching {
        if (Build.VERSION.SDK_INT >= 30) activity.display?.displayId ?: Display.DEFAULT_DISPLAY
        else activity.windowManager.defaultDisplay.displayId
    }.getOrDefault(Display.DEFAULT_DISPLAY)

    fun target(activity: Activity): Int = preferredDisplay(preference(activity), current(activity), DisplayRouting.outputs(activity))
    fun options(target: Int) = ActivityOptions.makeBasic().setLaunchDisplayId(target).toBundle()

    fun frontendIntent(context: Context, target: Int): Intent = Intent(context,
        if (target > 0) HdmiConsoleActivity::class.java else MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** AppTask.moveToFront goes through Recents, which can uncover the OEM
     * launcher on display zero. Move just our verified task on its own display. */
    @Suppress("DEPRECATION")
    fun focusTask(context: Context, task: ActivityManager.AppTask, component: ComponentName): Boolean {
        if (component.packageName != context.packageName) return false
        return runCatching {
            val info = task.taskInfo
            val id = if (Build.VERSION.SDK_INT >= 29) info.taskId else info.id
            if (info.topActivity != component || id < 0) return false
            context.getSystemService(ActivityManager::class.java).moveTaskToFront(id, 0)
            true
        }.getOrElse {
            android.util.Log.w("RetrOSDisplay", "Could not focus the console task", it)
            false
        }
    }

    fun open(activity: Activity, target: Int, entry: Intent? = null) {
        val intent = frontendIntent(activity, target)
        for (key in listOf("retros.home", "retros.retry_startup"))
            if (entry?.getBooleanExtra(key, false) == true) intent.putExtra(key, true)
        // On a reconnect Android may already have moved our previous TV task to
        // the handset. Retire that window only after starting its replacement.
        if (activity is HdmiConsoleActivity && target > 0 && current(activity) != target)
            intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        if (target > 0 && activity !is org.retros.console.startup.HomeEntryActivity)
            runCatching { ConsoleLauncher.prepareExternalHome(activity, reveal = activity is MainActivity && current(activity) == 0) }
                .onFailure { android.util.Log.w("RetrOSDisplay", "Could not show the phone settings menu", it) }
        val tvTask = if (target > 0 && activity is org.retros.console.startup.HomeEntryActivity)
            activity.getSystemService(ActivityManager::class.java).appTasks.firstOrNull { it.taskInfo.topActivity == intent.component }
        else null
        activity.startActivity(intent, options(target))
        // The TV activity may already be resumed on its display while the
        // handset still owns input. Complete this explicit Return to TV action.
        if (tvTask != null) intent.component?.let { focusTask(activity, tvTask, it) }
    }
}
