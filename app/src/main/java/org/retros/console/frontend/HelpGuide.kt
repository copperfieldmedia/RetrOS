@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package org.retros.console.frontend

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import org.retros.console.theme.*

internal data class GuideLink(val label: String, val url: String)
internal data class GuideTopic(val id: String, val section: String, val title: String, val route: String,
    val steps: List<String>, val related: List<String>, val links: List<GuideLink>)

internal object HelpCatalog {
    private fun JSONArray.strings() = List(length()) { getString(it) }
    private val data by lazy {
        val text = requireNotNull(javaClass.getResourceAsStream("/help-guide.json")).bufferedReader().use { it.readText() }
        JSONObject(text)
    }
    val topics: List<GuideTopic> by lazy {
        val list = data.getJSONArray("topics")
        List(list.length()) { index ->
            val entry = list.getJSONObject(index)
            val links = entry.getJSONArray("links")
            GuideTopic(entry.getString("id"), entry.getString("section"), entry.getString("title"), entry.getString("route"),
                entry.getJSONArray("steps").strings(), entry.getJSONArray("related").strings(), List(links.length()) {
                    links.getJSONObject(it).let { link -> GuideLink(link.getString("label"), link.getString("url")) }
                })
        }
    }
    val byId by lazy { topics.associateBy { it.id } }
    val setup by lazy { data.getJSONArray("setup").strings().map(byId::getValue) }
    fun search(query: String): List<GuideTopic> {
        val terms = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
        return topics.filter { topic ->
            val text = (listOf(topic.title, topic.section, topic.route) + topic.steps).joinToString(" ")
            terms.all { text.contains(it, ignoreCase = true) }
        }
    }
}

@Composable private fun GuideBody(topic: GuideTopic) {
    val context = LocalContext.current
    topic.steps.forEachIndexed { index, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            Text((index + 1).toString(), color = LocalTokens.current.accentText, fontWeight = FontWeight.Bold)
            Text(step, modifier = Modifier.weight(1f), lineHeight = 22.sp)
        }
    }
    if (topic.links.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        topic.links.forEach { link -> ConsoleButton(link.label, {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }.onFailure {
                Toast.makeText(context, link.url, Toast.LENGTH_LONG).show()
            }
        }, compact = true) }
    }
}

@Composable internal fun GuideScreen(setupMode: Boolean, initialStep: Int, onStep: (Int) -> Unit, onFinish: () -> Unit,
    replay: () -> Unit, open: (String) -> Unit, createFolder: () -> Unit, pickFolder: () -> Unit, demo: (() -> Unit)? = null) {
    var step by rememberSaveable { mutableIntStateOf(initialStep.coerceIn(0, HelpCatalog.setup.lastIndex)) }
    var trail by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    val selected = trail.lastOrNull()?.let(HelpCatalog.byId::get)
    val topic = selected ?: if (setupMode) HelpCatalog.setup[step] else null
    fun move(to: Int) { step = to; onStep(to) }
    BackHandler(enabled = trail.isNotEmpty() || setupMode && step > 0) {
        if (trail.isNotEmpty()) trail = ArrayList(trail.dropLast(1)) else move(step - 1)
    }
    key(topic?.id ?: "index") {
        if (topic != null) PageScrollColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Text(if (setupMode && selected == null) "Setup   ${step + 1} of ${HelpCatalog.setup.size}" else topic.section,
                    color = LocalTokens.current.accentText, fontWeight = FontWeight.SemiBold)
                Text(topic.title, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                GuideBody(topic)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (topic.id == "library" && setupMode) {
                        ConsoleButton("Create ROM library", createFolder)
                        ConsoleButton("Choose game folder", pickFolder)
                    } else if (topic.route.isNotEmpty()) ConsoleButton("Open ${topic.route}", { open(topic.route) })
                }
            }
            if (setupMode && selected == null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConsoleButton(if (step == HelpCatalog.setup.lastIndex) "Finish setup" else "Next",
                        { if (step == HelpCatalog.setup.lastIndex) onFinish() else move(step + 1) }, primary = true)
                    if (step > 0) ConsoleButton("Previous", { move(step - 1) })
                    ConsoleButton("Skip setup", onFinish)
                    if (step == 0 && demo != null) ConsoleButton("Explore sample library", demo)
                }
            } else ConsoleButton(if (trail.size > 1 || setupMode) "Back to previous guide" else "Back to index",
                { trail = ArrayList(trail.dropLast(1)) })
            if (topic.related.isNotEmpty()) {
                Text("Related guides", fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    topic.related.forEach { id -> ConsoleButton(HelpCatalog.byId.getValue(id).title,
                        { trail = ArrayList(trail.takeLast(15) + id) }, compact = true) }
                }
            }
        } else {
            val results = remember(query) { HelpCatalog.search(query).groupBy { it.section } }
            PageLazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { ConsoleTextField(query, { query = it.take(120) }, label = { Text("Search help") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().consoleTextNavigation()) }
                item { ConsoleButton(if (initialStep > 0) "Resume setup" else "First-time setup guide", replay, primary = query.isEmpty()) }
                if (results.isEmpty()) item { Text("No matching guides. Try a feature or a menu name."); ConsoleButton("Clear search", { query = "" }) }
                results.forEach { (section, entries) -> item(section) {
                    Panel(Modifier.fillMaxWidth()) {
                        Text(section, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            entries.forEach { entry -> ConsoleButton(entry.title, { trail = arrayListOf(entry.id) }, compact = true) }
                        }
                    }
                } }
            }
        }
    }
}
