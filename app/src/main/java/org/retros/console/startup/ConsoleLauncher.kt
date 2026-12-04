package org.retros.console.startup

import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/** Public launcher APIs only. Requesting the role never records it as granted. */
object ConsoleLauncher {
    fun homeIntent()=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    fun defaultStatus(context: Context): Boolean? = runCatching { defaultState(context) }.getOrNull()
    fun isDefault(context: Context)=defaultStatus(context)==true
    fun prepareExternalHome(activity: Activity, reveal: Boolean = false): Boolean {
        val component=ComponentName(activity,HomeEntryActivity::class.java)
        val tasks=activity.getSystemService(android.app.ActivityManager::class.java).appTasks
        if(!reveal && tasks.any {it.taskInfo.baseActivity==component})return false
        // The lightweight phone menu has its own task. An explicit start also
        // works for ordinary app installs without claiming the system HOME role.
        val entry=if(isDefault(activity)) homeIntent() else Intent()
        activity.startActivity(entry.setComponent(component).putExtra("retros.prepare_home",true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            org.retros.console.display.ConsoleDock.options(android.view.Display.DEFAULT_DISPLAY))
        return true
    }
    private fun defaultState(context: Context): Boolean {
        if(Build.VERSION.SDK_INT>=29) {
            val roles=context.getSystemService(RoleManager::class.java)
            if(roles?.isRoleAvailable(RoleManager.ROLE_HOME)==true)return roles.isRoleHeld(RoleManager.ROLE_HOME)
        }
        return context.packageManager.resolveActivity(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName==context.packageName
    }
    fun requestIntent(context: Context): Intent {
        if(Build.VERSION.SDK_INT>=29) {
            val roles=context.getSystemService(RoleManager::class.java)
            if(roles?.isRoleAvailable(RoleManager.ROLE_HOME)==true && !roles.isRoleHeld(RoleManager.ROLE_HOME))
                return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
        }
        return Intent(Settings.ACTION_HOME_SETTINGS)
    }
    fun alternatives(context: Context): List<Pair<ComponentName,String>> = runCatching {
        context.packageManager.queryIntentActivities(homeIntent(),PackageManager.MATCH_DEFAULT_ONLY)
            // Negative-priority placeholders (Android FallbackHome) are not usable launchers.
            .filter {it.priority>=0 && it.activityInfo.enabled && it.activityInfo.exported && it.activityInfo.packageName!=context.packageName}
            .map {ComponentName(it.activityInfo.packageName,it.activityInfo.name) to it.loadLabel(context.packageManager).toString().ifBlank {it.activityInfo.packageName}}
            .distinctBy {it.first}.sortedBy {it.second}
    }.getOrDefault(emptyList())

    fun alternateIntent(component: ComponentName,ownPackage: String): Intent {
        require(component.packageName!=ownPackage)
        return homeIntent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }
    fun leave(activity: Activity,intent: Intent): Boolean {
        (activity as? org.retros.console.MainActivity)?.controllerFocus?.userLeave()
        // Recovery runs in a separate process; it must never instantiate Koin or the display manager.
        if(activity is org.retros.console.MainActivity) {
            org.retros.console.input.ReturnSession.clear()
            runCatching {org.retros.console.display.ExternalDisplayManager.from(activity)?.restorePhone()}
        }
        return runCatching {
            if (intent.component?.className == org.retros.console.MainActivity::class.java.name) {
                org.retros.console.display.ConsoleDock.open(activity, org.retros.console.display.ConsoleDock.target(activity), intent)
                return@runCatching true
            }
            // OEM Home settings/launchers may leave an empty window on secondary displays.
            val options=when {
                intent.action?.startsWith("android.settings.")==true || intent.hasCategory(Intent.CATEGORY_HOME) ->
                    org.retros.console.display.ConsoleDock.options(android.view.Display.DEFAULT_DISPLAY)
                else -> null
            }
            activity.startActivity(intent,options);true
        }.getOrDefault(false)
    }
    fun recoveryIntent(context: Context)=Intent(context,RecoveryActivity::class.java)
        // This dedicated recovery task never contains a game. Clear its old system-settings
        // pages so a recovery request cannot reopen a stale Home chooser instead.
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    fun recovery(activity: Activity)=leave(activity,recoveryIntent(activity))
}
