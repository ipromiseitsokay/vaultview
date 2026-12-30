package com.vaultview.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.vaultview.app.Controls
import com.vaultview.app.Sfx
import com.vaultview.app.data.Catalog
import com.vaultview.app.data.DownloadGuard
import com.vaultview.app.data.DownloadRequest
import com.vaultview.app.data.DownloadState
import com.vaultview.app.data.Downloads
import com.vaultview.app.data.Favorites
import com.vaultview.app.data.Frontends
import com.vaultview.app.data.Game
import com.vaultview.app.data.Settings
import com.vaultview.app.data.Systems
import com.vaultview.app.data.Vimm
import org.json.JSONObject

/** What the app reads off a vimm.net game page. */
data class PageInfo(
    val action: String,
    val method: String,
    val fields: List<Pair<String, String>>,
    val versions: List<Pair<String, String>>, // mediaId to label
    val size: String?,
    val facts: List<Pair<String, String>>,
)

/** Reads the download form and the facts table. Returns {state: "ready"|"check"|"none", ...}. */
private const val READ_JS = """
(function () {
  if (document.querySelector('.cf-turnstile') && !document.getElementById('dl-form')) return JSON.stringify({state: 'check'});
  var f = document.getElementById('dl-form') ||
          [].slice.call(document.forms).filter(function (x) { return /(^|\/\/)dl\d*\./.test(x.getAttribute('action') || ''); })[0];
  if (!f) return JSON.stringify({state: 'none'});
  // The site's own submit handler adjusts the form (it switches it to GET); run it first.
  try { if (typeof window.submitDL === 'function') window.submitDL(f, null); } catch (e) {}
  var fields = [];
  for (var i = 0; i < f.elements.length; i++) {
    var el = f.elements[i];
    if (el.name && !el.disabled && el.type !== 'submit') fields.push([el.name, el.value]);
  }
  var versions = [];
  var sel = document.getElementById('dl-version');
  if (sel) for (var j = 0; j < sel.options.length; j++) versions.push([sel.options[j].value, sel.options[j].text]);
  var size = null, cell = f.closest('tr');
  if (cell) { var m = cell.innerText.match(/\d+(?:\.\d+)?\s*(?:KB|MB|GB)/i); if (m) size = m[0]; }
  var want = ['Players','Year','Publisher','Developer','Serial #','Cart size','Disc size','CRC','Verified','Region'];
  var facts = [];
  document.querySelectorAll('tr').forEach(function (r) {
    if (r.cells.length < 2) return;
    var k = r.cells[0].innerText.trim(), v = '';
    for (var c = r.cells.length - 1; c >= 1 && !v; c--) v = r.cells[c].innerText.trim().split('\n')[0].trim();
    if (want.indexOf(k) >= 0 && v && !facts.some(function (p) { return p[0] === k; })) facts.push([k, v]);
  });
  return JSON.stringify({state: 'ready', action: new URL(f.getAttribute('action'), location.href).href,
    method: (f.method || 'GET').toUpperCase(), fields: fields, versions: versions, size: size, facts: facts});
})()
"""

/** If the person uses the site's own button while the page is showing, catch that too. */
private const val HOOK_JS = """
(function () {
  if (window.__vaultview) return; window.__vaultview = true;
  function isDl(f) { try { return /(^|\.)dl\d*\./.test(new URL(f.getAttribute('action') || location.href, location.href).hostname); } catch (e) { return false; } }
  function send(f) {
    try { if (typeof window.submitDL === 'function') window.submitDL(f, null); } catch (e) {}
    var fields = [];
    for (var i = 0; i < f.elements.length; i++) { var el = f.elements[i];
      if (el.name && !el.disabled && el.type !== 'submit') fields.push([el.name, el.value]); }
    VaultView.download(new URL(f.getAttribute('action'), location.href).href, (f.method || 'GET').toUpperCase(), JSON.stringify(fields));
  }
  document.addEventListener('submit', function (e) { if (isDl(e.target)) { e.preventDefault(); e.stopImmediatePropagation(); send(e.target); } }, true);
  var orig = HTMLFormElement.prototype.submit;
  HTMLFormElement.prototype.submit = function () { if (isDl(this)) { send(this); return; } return orig.call(this); };
})();
"""

private sealed interface Phase {
    data object Loading : Phase
    data object NeedsCheck : Phase
    data class Ready(val info: PageInfo) : Phase
    data class Problem(val message: String) : Phase
}

private fun parseInfo(json: String): Phase = try {
    val o = JSONObject(json)
    when (o.getString("state")) {
        "check" -> Phase.NeedsCheck
        "ready" -> {
            fun pairs(name: String) = o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }
            Phase.Ready(PageInfo(o.getString("action"), o.getString("method"), pairs("fields"), pairs("versions"),
                o.optString("size").takeIf { it.isNotBlank() && it != "null" }, pairs("facts")))
        }
        else -> Phase.Problem("This game has no download on vimm.net.")
    }
} catch (e: Exception) { Phase.Problem("Couldn't read the game page.") }

@Composable
fun GameScreen(id: Int, title: String, system: String?, onBack: () -> Unit, onShowDownloads: () -> Unit) {
    val context = LocalContext.current
    val wide = LocalWide.current
    val pageUrl = Vimm.gamePage(id)
    val sys = Systems.find(system)
    var phase by remember { mutableStateOf<Phase>(Phase.Loading) }
    var showPage by remember { mutableStateOf(false) }
    var checkWaiting by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<DownloadRequest?>(null) }
    var askFolder by remember { mutableStateOf(false) }
    val ua = WebHost.userAgent
    val mine = Downloads.items.firstOrNull { it.gameId == id }
    val known = remember(id, Catalog.built) { sys?.let { s -> Catalog.systemNow(s.code)?.games?.firstOrNull { it.id == id } } }
    val downloadFocus = remember { FocusRequester() }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun start(req: DownloadRequest) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        Downloads.enqueue(context, id, title, sys?.code ?: system, req)
    }
    fun request(req: DownloadRequest) {
        if (Settings.folderUri == null) { pending = req; askFolder = true } else start(req)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { Settings.setFolder(context, uri); pending?.let { start(it) } }
        pending = null
    }
    fun readPage(view: WebView) = view.evaluateJavascript(READ_JS) { raw ->
        val json = runCatching { JSONObject("{\"v\":$raw}").getString("v") }.getOrNull() ?: return@evaluateJavascript
        val p = parseInfo(json).let { p ->
            // A download button that points away from vimm.net is refused before it can be pressed.
            if (p !is Phase.Ready) p else try { DownloadGuard.checkUrl(p.info.action); p } catch (e: Exception) { Phase.Problem(e.message ?: "Blocked") }
        }
        when {
            p is Phase.Ready -> {
                phase = p
                Frontends.rememberFacts(context, id, p.info.facts)
                showPage = false
                checkWaiting = false
                version = version ?: p.info.fields.firstOrNull { it.first == "mediaId" }?.second
            }
            // Once the button is showing, a background reload must not make the screen jump back.
            phase is Phase.Ready -> Unit
            else -> phase = p
        }
    }
    fun build(info: PageInfo): DownloadRequest {
        val first = info.fields.firstOrNull { it.first == "mediaId" }?.second
        val fields = info.fields.map { if (it.first == "mediaId" && version != null) it.first to version!! else it }
        // The page prints the size of the version it opened on; it says nothing about the others.
        return DownloadRequest(info.action, info.method, fields, pageUrl, ua, info.size.takeIf { version == null || version == first })
    }
    fun reload() { phase = Phase.Loading; WebHost.reload() }

    BackHandler { if (showPage && phase is Phase.Ready) showPage = false else onBack() }

    // The real page lives in WebHost, behind this screen. Hook this game page up to it.
    val onRequest by rememberUpdatedState<(DownloadRequest) -> Unit>({ request(it) })
    val onRead by rememberUpdatedState<(WebView) -> Unit>({ readPage(it) })
    val listener = remember(pageUrl) {
        object : WebHost.Listener {
            override fun onPageFinished(view: WebView) {
                view.evaluateJavascript(HOOK_JS, null)
                onRead(view)
                view.postDelayed({ if (WebHost.view === view && phase !is Phase.Ready) onRead(view) }, 2500)
                // Never pop the page up by itself (that was the flash); offer a button instead.
                view.postDelayed({ if (phase is Phase.NeedsCheck || phase is Phase.Loading) checkWaiting = true }, 7000)
            }
            override fun onFormDownload(url: String, method: String, fieldsJson: String) {
                val a = org.json.JSONArray(fieldsJson)
                val fields = (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
                onRequest(DownloadRequest(url, method, fields, pageUrl, WebHost.userAgent))
            }
            override fun onFileDownload(url: String, userAgent: String?) {
                onRequest(DownloadRequest(url, "GET", emptyList(), pageUrl, userAgent ?: WebHost.userAgent))
            }
            override fun onExternalLink(url: String) = openOnSite(context, url)
            override fun onBlocked(host: String) {
                showPage = false
                phase = Phase.Problem("This page tried to send you to $host, which isn't vimm.net. That isn't normal, so VaultView stopped it. Nothing was downloaded.")
            }
        }
    }
    DisposableEffect(listener) {
        WebHost.open(pageUrl, listener)
        onDispose { WebHost.release(listener) }
    }
    SideEffect { WebHost.showing = showPage }

    // Second screen: this game's main button.
    val deckGame = known ?: Game(id, title, sys?.name ?: system)
    SideEffect {
        val p = phase
        Deck.page = when {
            mine?.active == true -> DeckGame(deckGame, "Downloading ${(mine.progress * 100).toInt()}%", null, action = onShowDownloads)
            p is Phase.Ready -> DeckGame(deckGame, if (mine?.state == DownloadState.DONE) "Download again" else "Download", p.info.size) {
                request(build(p.info))
            }
            p is Phase.NeedsCheck || checkWaiting -> DeckGame(deckGame, "Do the check", "vimm.net wants a quick tap up top") { showPage = true }
            p is Phase.Problem -> DeckGame(deckGame, "Not available", p.message, action = null)
            else -> DeckGame(deckGame, "Getting download info…", null, action = null)
        }
    }
    DisposableEffect(id) { onDispose { Deck.page = null } }

    // Transparent while the real page is showing, so it can be seen behind this screen.
    Column(Modifier.fillMaxSize().background(if (showPage) Color.Transparent else Bg)) {
        Row(Modifier.fillMaxWidth().height(56.dp).background(Bg).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconPlate(BackIcon, "Back", { if (showPage && phase is Phase.Ready) showPage = false else onBack() })
            Text(if (showPage) (if (phase is Phase.Ready) "vimm.net" else "Tick the box to show you're human") else sys?.name ?: system ?: "",
                color = Muted, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = 8.dp), maxLines = 1)
            IconPlate(Icons.Filled.Refresh, "Reload", { reload() })
        }
        if (!showPage) {
            val p = phase
            val shape = sys?.boxShape ?: 0.72f
            var hasShot by remember(id) { mutableStateOf(true) }
            val body: @Composable ColumnScope.() -> Unit = {
                Text(title, style = MaterialTheme.typography.headlineLarge)
                val line = listOfNotNull(known?.regions?.joinToString(", ")?.ifBlank { null }, known?.rating?.let { "rated $it" }, known?.tags?.joinToString(", ")?.ifBlank { null })
                if (line.isNotEmpty()) Text(line.joinToString("   "), color = Muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(16.dp))
                if (p is Phase.Ready && p.info.versions.size > 1) { VersionPicker(p.info.versions, version) { version = it }; Spacer(Modifier.height(8.dp)) }
                val saved = Favorites.contains(id)
                Column(Modifier.widthIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val m = Modifier.fillMaxWidth().focusRequester(downloadFocus)
                    // One button that changes its words, so the highlight stays on it from press to done.
                    val busy = mine?.takeIf { it.active }
                    val ready = p as? Phase.Ready
                    MainButton(
                        when {
                            busy?.state == DownloadState.QUEUED -> "Waiting"
                            busy?.state == DownloadState.EXTRACTING -> "Unpacking"
                            busy != null -> "Downloading"
                            p is Phase.Problem -> "Try again"
                            ready == null && checkWaiting -> "Do the check"
                            ready != null && mine?.state == DownloadState.DONE -> "Download again"
                            else -> "Download"
                        },
                        {
                            when {
                                busy != null -> onShowDownloads()
                                ready != null -> { Sfx.tap(Sfx.Cue.SELECT); request(build(ready.info)) }
                                p is Phase.Problem -> reload()
                                checkWaiting -> showPage = true
                            }
                        }, m, if (busy == null && ready == null && (p is Phase.Problem || checkWaiting)) null else DownloadIcon,
                        when {
                            busy != null -> "${(busy.progress * 100).toInt()}%"
                            ready != null -> ready.info.size
                            p is Phase.Problem -> null
                            checkWaiting -> "vimm.net wants to know you're human"
                            else -> "asking vimm.net…"
                        },
                        enabled = busy != null || ready != null || p is Phase.Problem || checkWaiting, progress = busy?.progress,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolButton(if (saved) "Saved" else "Save", { Favorites.toggle(known ?: Game(id, title, sys?.name ?: system)) }, icon = if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder)
                    ToolButton("vimm.net page", { showPage = true }, icon = GlobeIcon)
                    }
                }
                val note = when {
                    p is Phase.Problem && mine?.active != true -> p.message
                    mine?.state == DownloadState.FAILED -> mine.message ?: "The last try failed."
                    mine?.state == DownloadState.DONE -> listOfNotNull("Saved to ${mine.savedTo}.", mine.check?.let { "$it." }).joinToString(" ")
                    else -> Settings.folderLabel()?.let { "Goes to $it." } ?: "You'll choose a folder first."
                }
                Text(note, color = if (p is Phase.Problem || mine?.state == DownloadState.FAILED) Bad else Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp).widthIn(max = 460.dp))
                if (p is Phase.Ready && p.info.facts.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    p.info.facts.forEach { (k, v) -> Fact(k, v) }
                }
            }
            if (wide) Row(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                Column(Modifier.weight(if (shape > 1.2f) 0.95f else 0.72f)) {
                    CoverArt(id, title, Modifier.fillMaxWidth().aspectRatio(shape, matchHeightConstraintsFirst = shape < 0.8f).clip(CoverCorner), sys?.code ?: system, known?.regions.orEmpty(), align = Alignment.TopStart)
                }
                Column(Modifier.weight(1.4f).fillMaxHeight().verticalScroll(rememberScrollState())) { body() }
                if (hasShot) AsyncImage(Vimm.screenshot(id), "Screenshot", Modifier.weight(0.9f).aspectRatio(4f / 3f), contentScale = ContentScale.Fit, alignment = Alignment.TopStart, onError = { hasShot = false })
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CoverArt(id, title, Modifier.weight(shape).aspectRatio(shape), sys?.code ?: system, known?.regions.orEmpty())
                    if (hasShot) AsyncImage(Vimm.screenshot(id), "Screenshot", Modifier.weight(1.33f).aspectRatio(4f / 3f), contentScale = ContentScale.Fit, onError = { hasShot = false })
                }
                Spacer(Modifier.height(16.dp)); body()
            }
        }
    }

    DisposableEffect(Unit) { Nav.starts += downloadFocus; onDispose { Nav.starts -= downloadFocus } }
    LaunchedEffect(phase::class, checkWaiting) {
        if ((phase !is Phase.Loading || checkWaiting) && Controls.usingController)
            runCatching { kotlinx.coroutines.delay(150); if (Nav.landing && Nav.panels.isEmpty()) Nav.exactly { downloadFocus.requestFocus() } }
    }

    if (askFolder) SidePanel({ askFolder = false; pending = null }, "Where should games go?") {
        Text("Pick a folder once, like a ROMs folder on your SD card. " +
            (if (Settings.systemFolders) "Games are sorted into system folders such as snes and psx" else "Games are saved there") +
            (if (Settings.autoExtract) ", already unzipped." else "."), style = MaterialTheme.typography.bodyLarge)
        MainButton("Choose folder", { askFolder = false; pickFolder.launchSafely(context) }, Modifier.padding(top = 18.dp).initialFocus())
    }
}

@Composable
private fun VersionPicker(versions: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton("Version " + (versions.firstOrNull { it.first == selected }?.second ?: versions.first().second), { open = true }, trailing = Icons.Filled.ArrowDropDown)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            versions.forEach { (mediaId, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { onPick(mediaId); open = false }) }
        }
    }
}
