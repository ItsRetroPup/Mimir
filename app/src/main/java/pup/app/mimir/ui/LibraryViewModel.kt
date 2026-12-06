package pup.app.mimir.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pup.app.mimir.data.*
import pup.app.mimir.domain.*
import java.util.concurrent.atomic.AtomicBoolean

internal data class LibraryState(
    val folder: Uri? = null, val dats: List<StoredDat> = emptyList(), val scan: LibraryScan? = null,
    val matches: List<LibraryMatch> = emptyList(), val renames: Map<String, LibraryRename> = emptyMap(),
    val selected: Set<String> = emptySet(), val busy: Boolean = false, val status: String = "",
    val sort: Boolean = false, val esDe: Boolean = true, val deep: Boolean = false,
    val sources: List<Pair<String, String>> = emptyList(),
    val progressDone: Int = 0, val progressTotal: Int = 0,
)
internal class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    val state = MutableStateFlow(LibraryState())
    val repository = LibraryRepository(application)
    private val stopped = AtomicBoolean(false)
    private val prefs = application.getSharedPreferences("dat-library", 0)
    init { runJob {
        val folder = prefs.getString("folder", null)?.let(Uri::parse)?.takeIf { uri -> application.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission } }
        state.update { it.copy(folder = folder, dats = repository.catalogues()) }
    } }
    fun setFolder(uri: Uri) = runJob {
        repository.persistFolder(uri)
        prefs.edit().putString("folder", uri.toString()).apply()
        state.update { it.copy(folder = uri, scan = null, matches = emptyList(), renames = emptyMap(), selected = emptySet()) }
    }
    fun importDat(uri: Uri) = runJob {
        repository.importDat(uri)
        state.update { it.copy(dats = repository.catalogues(), scan = null, matches = emptyList(), renames = emptyMap(), selected = emptySet(), status = "DAT imported") }
    }
    fun importDatFolder(uri: Uri) = runJob {
        val result = repository.importDatFolder(uri, ::checkActive)
        state.update { it.copy(dats = repository.catalogues(), scan = null, matches = emptyList(), renames = emptyMap(), selected = emptySet(), status = result.summary()) }
    }
    fun removeDat(file: String) = runJob { repository.removeDat(file); state.update { it.copy(dats = repository.catalogues(), scan = null, matches = emptyList(), renames = emptyMap(), selected = emptySet()) } }
    fun loadSources() = runJob { val sources = repository.downloadSources(); state.update { it.copy(sources = sources) } }
    fun download(url: String) = runJob {
        repository.downloadDat(url)
        state.update { it.copy(dats = repository.catalogues(), scan = null, matches = emptyList(), renames = emptyMap(), selected = emptySet(), status = "DAT downloaded and saved for offline use") }
    }
    fun configure(sort: Boolean = state.value.sort, esDe: Boolean = state.value.esDe, deep: Boolean = state.value.deep) {
        if (state.value.busy) return
        state.update { it.copy(sort = sort, esDe = esDe, deep = deep,
            scan = if (deep != it.deep) null else it.scan, matches = if (deep != it.deep) emptyList() else it.matches,
            renames = emptyMap(), selected = emptySet()) }
        preview()
    }
    fun scan() = scanInternal(false)
    fun fullScan() = scanInternal(true)
    private fun scanInternal(force: Boolean) = runJob {
        val current = state.value
        val root = requireNotNull(current.folder) { "Choose a ROM folder first." }
        val scan = repository.scan(root, current.deep, force, ::checkActive, { path -> state.update { it.copy(status = "Scanning: $path") } },
            { done, total -> state.update { it.copy(progressDone = done, progressTotal = total) } })
        val matcher = DatMatcher(current.dats.map { it.catalogue })
        val matches = scan.games.map { checkActive(); matcher.match(it) }
        state.update { it.copy(scan = scan, matches = matches, selected = emptySet(), status = "${matches.count { it.matched != null }} verified · ${matches.count { it.matched == null }} unmatched or unsupported") }
        preview()
    }
    private fun preview() {
        val current = state.value
        val plans = current.matches.mapNotNull { match ->
            runCatching { ArchiveNaming.rename(match, current.sort, current.esDe) }.getOrNull()?.let { match.game.path to it }
        }.toMap()
        val occupied = current.scan?.files?.keys.orEmpty().map(String::lowercase).toSet()
        val claimed = plans.values.flatMap { it.moves.values }.groupingBy { it.lowercase() }.eachCount()
        val valid = plans.filterValues { plan -> plan.moves.all { (source, target) -> target.lowercase() !in occupied && source.lowercase() != target.lowercase() && claimed[target.lowercase()] == 1 } }
        state.update { it.copy(renames = valid, selected = it.selected.intersect(valid.keys)) }
    }
    fun select(path: String, selected: Boolean) { state.update { it.copy(selected = if (selected) it.selected + path else it.selected - path) } }
    fun selectAll() { state.update { it.copy(selected = it.renames.keys) } }
    fun clearSelection() { state.update { it.copy(selected = emptySet()) } }
    fun apply() = runJob {
        val current = state.value
        val count = repository.applyRenames(requireNotNull(current.folder), requireNotNull(current.scan), current.selected.map { requireNotNull(current.renames[it]) }, ::checkActive)
        state.update { it.copy(scan = null, matches = emptyList(), renames = emptyMap(), selected = emptySet(), status = "Organised $count games. Scan again to refresh the library.") }
    }
    fun stop() { stopped.set(true) }
    fun checkActive() { if (stopped.get() || Thread.currentThread().isInterrupted) throw OperationStoppedException("Stopped. Scan again to refresh results.") }
    fun runJob(block: () -> Unit) {
        if (state.value.busy) return
        stopped.set(false)
        state.update { it.copy(busy = true, status = "", progressDone = 0, progressTotal = 0) }
        viewModelScope.launch(Dispatchers.IO) {
            try { block() }
            catch (error: Exception) { state.update { it.copy(status = error.message ?: "Library operation failed") } }
            finally { state.update { it.copy(busy = false) } }
        }
    }
    override fun onCleared() { stopped.set(true); super.onCleared() }
}
