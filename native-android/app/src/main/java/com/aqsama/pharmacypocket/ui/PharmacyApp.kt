package com.aqsama.pharmacypocket.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.aqsama.pharmacypocket.data.*
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.OutlinedTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import org.json.JSONObject

private sealed interface Destination {
    data object Home : Destination
    data object Backups : Destination
    data object Settings : Destination
    data object Categories : Destination
    data object Trash : Destination
    data object SpreadsheetImport : Destination
    data object SpreadsheetSettings : Destination
    data class Purchase(val id: String) : Destination
    data class Paste(val into: String?) : Destination
    data class ApplyPurchase(val id: String) : Destination
    /** Everything selected on Home. */
    data object Move : Destination
    data object Purchases : Destination
    /** Every medicine that still needs a selling price, one after another. */
    data object Prices : Destination
    data class Editor(val medicineId: String?, val category: String?, val initialCapture: String? = null, val name: String? = null) : Destination
    data class Detail(val medicineId: String) : Destination
}

/** [returnTo] is the list to go back to when this screen had to open another one. */
private data class NavEntry(val id: String, val destination: Destination, val returnTo: String? = null)

private val navSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<NavEntry>, String>(
    save = { entries -> entries.map { entry ->
        JSONObject().put("id", entry.id).put("returnTo", entry.returnTo).apply {
            when (val destination = entry.destination) {
                Destination.Home -> put("screen", "home")
                Destination.Backups -> put("screen", "backups")
                Destination.Settings -> put("screen", "settings")
                Destination.Categories -> put("screen", "categories")
                Destination.Trash -> put("screen", "trash")
                Destination.Move -> put("screen", "move")
                Destination.Purchases -> put("screen", "purchases")
                Destination.Prices -> put("screen", "prices")
                Destination.SpreadsheetSettings -> put("screen", "spreadsheetSettings")
                Destination.SpreadsheetImport -> put("screen", "spreadsheetImport")
                is Destination.Editor -> {
                    put("screen", "editor")
                    put("medicineId", destination.medicineId)
                    put("category", destination.category)
                    put("capture", destination.initialCapture)
                    put("name", destination.name)
                }
                is Destination.Purchase -> { put("screen", "purchase"); put("purchase", destination.id) }
                is Destination.Paste -> { put("screen", "paste"); put("purchase", destination.into) }
                is Destination.ApplyPurchase -> { put("screen", "apply"); put("purchase", destination.id) }
                is Destination.Detail -> { put("screen", "detail"); put("medicineId", destination.medicineId) }
            }
        }.toString()
    } },
    restore = { encoded ->
        val entries = encoded.mapNotNull { raw ->
            runCatching {
                val obj = JSONObject(raw)
                fun text(key: String) = obj.optString(key).takeUnless { it.isEmpty() || it == "null" }
                val destination = when (obj.getString("screen")) {
                    "home" -> Destination.Home
                    "backups" -> Destination.Backups
                    "settings" -> Destination.Settings
                    "categories" -> Destination.Categories
                    "trash" -> Destination.Trash
                    "move" -> Destination.Move
                    "purchases" -> Destination.Purchases
                    "prices" -> Destination.Prices
                    "spreadsheetSettings" -> Destination.SpreadsheetSettings
                    "spreadsheetImport" -> Destination.SpreadsheetImport
                    "editor" -> Destination.Editor(text("medicineId"), text("category"), text("capture"), text("name"))
                    "purchase" -> Destination.Purchase(obj.getString("purchase"))
                    "paste" -> Destination.Paste(text("purchase"))
                    "apply" -> Destination.ApplyPurchase(obj.getString("purchase"))
                    "detail" -> Destination.Detail(obj.getString("medicineId"))
                    else -> throw IllegalArgumentException("Unknown screen")
                }
                NavEntry(obj.getString("id"), destination, text("returnTo"))
            }.getOrNull()
        }
        androidx.compose.runtime.mutableStateListOf<NavEntry>().apply {
            addAll(if (entries.firstOrNull()?.destination == Destination.Home) entries else listOf(NavEntry("home", Destination.Home)))
        }
    },
)

internal fun bumpPhotoVersion(versions: MutableMap<String, Int>, medicineId: String) {
    versions[medicineId] = (versions[medicineId] ?: 0) + 1
}

private val mediaSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, MedicineMedia>, String>(
    save = { entries -> entries.flatMap { listOf(it.key, it.value.encode()) } },
    restore = { parts -> mutableStateMapOf<String, MedicineMedia>().apply {
        parts.chunked(2).forEach { put(it[0], MedicineMedia.restore(it[1])) }
    } },
)

@Composable
fun PharmacyApp(baseRepository: PharmacyRepository, incoming: Incoming? = null, onIncomingTaken: () -> Unit = {}) {
    val context = LocalContext.current
    var selectedListId by rememberSaveable { mutableStateOf<String?>(null) }
    val repositories = remember { mutableMapOf<String?, PharmacyRepository>(null to baseRepository) }
    val homeIndexModel: HomeIndexViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "home-index")
    val listStore = remember { ImportedListStore(context.applicationContext) }
    var importedLists by remember { mutableStateOf<List<ImportedList>>(emptyList()) }
    var catalogLoaded by remember { mutableStateOf(false) }
    val namingPrefs = remember { context.getSharedPreferences("pharmacy-pocket-list-names", android.content.Context.MODE_PRIVATE) }
    var mainName by remember { mutableStateOf(namingPrefs.getString("main", "My medications") ?: "My medications") }
    val allLists = medicationLists(importedLists, mainName)
    val allManual = selectedListId == ALL_MANUAL_LISTS
    fun repositoryFor(id: String?): PharmacyRepository = repositories.getOrPut(id) {
        baseRepository.forList(id, importedLists.firstOrNull { it.id == id }?.imported ?: (id != null))
    }
    val repository = remember(selectedListId, catalogLoaded) {
        if (allManual || !catalogLoaded) baseRepository else repositoryFor(selectedListId)
    }
    val selectedList = importedLists.firstOrNull { it.id == selectedListId }
    var namingList by remember { mutableStateOf<MedicationList?>(null) }
    var creatingList by remember { mutableStateOf(false) }
    var listNameDraft by remember { mutableStateOf("") }
    var addToList by remember { mutableStateOf<Destination.Editor?>(null) }
    var settingsListPicker by remember { mutableStateOf(false) }
    var deletedLists by remember { mutableStateOf<List<ImportedList>>(emptyList()) }
    val purchases: PurchasesModel = viewModel { PurchasesModel(context.applicationContext) }
    // A whole list on its way to another one: it waits here while that list opens, and leaves nothing selected if the person turns back.
    var movingAll by rememberSaveable { mutableStateOf<String?>(null) }
    // Selling prices typed for purchase rows that are not in a list yet, by row.
    val typedPrices = rememberSaveable(saver = decisionsSaver) { mutableStateMapOf() }
    val home = rememberSaveable(saver = HomeState.Saver) { HomeState() }
    var purchaseQuery by rememberSaveable { mutableStateOf("") }
    var purchaseSearching by rememberSaveable { mutableStateOf(false) }
    fun idOf(key: String): String? = key.takeUnless { it == MAIN_LIST_KEY }
    suspend fun selectedSnapshot(): AppSnapshot {
        if (!allManual) return repository.loadSnapshot()
        val manualSnapshots = medicationLists(importedLists, mainName).filter { !it.imported }.map { it to repositoryFor(it.id).loadSnapshot() }
        return aggregateManualSnapshots(manualSnapshots, baseRepository.loadSnapshot())
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val stateHolder = rememberSaveableStateHolder()
    val backStack = rememberSaveable(saver = navSaver) { mutableStateListOf(NavEntry("home", Destination.Home)) }
    val mediaDrafts = rememberSaveable(saver = mediaSaver) { mutableStateMapOf<String, MedicineMedia>() }

    fun discardDraft(entryId: String) {
        mediaDrafts.remove(entryId)?.discard()
    }

    LaunchedEffect(Unit) {
        val retainedPaths = mediaDrafts.values.flatMap { listOfNotNull(it.photoPath, it.cropSource) }.toSet()
        withContext(Dispatchers.IO) {
            cleanupMedicinePhotoDrafts(context, retainedPaths)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            val scoped = repositories.values.filter { it !== baseRepository }
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { scoped.forEach { it.closeWhenIdle() } }
        }
    }
    var snapshot by remember { mutableStateOf<AppSnapshot?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loadAttempt by remember { mutableStateOf(0) }
    var trashItems by remember { mutableStateOf<List<TrashedMedicine>?>(null) }
    var movingMedicine by remember { mutableStateOf<Medicine?>(null) }
    var mainSnapshot by remember { mutableStateOf<AppSnapshot?>(null) }
    var quickCaptureId by remember { mutableStateOf<String?>(null) }
    var actionsFor by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var arrivedPhotos by remember { mutableStateOf<List<android.net.Uri>?>(null) }
    // Text on its way to the paste screen. It can be far larger than Android lets a screen save.
    val pasteTexts = remember { mutableMapOf<String, String>() }
    var pendingCode by remember { mutableStateOf<MedicineCode?>(null) }
    var stockWrites by remember { mutableStateOf(0) }
    val stockMutex = remember { Mutex() }
    val photoVersions = remember { mutableStateMapOf<String, Int>() }
    val cameraSaveMutex = remember { Mutex() }
    val snackbarHostState = remember { SnackbarHostState() }

    fun push(destination: Destination, returnTo: String? = null): NavEntry {
        Haptics.action(view)
        // What Undo would bring back may be changed on the next screen.
        snackbarHostState.currentSnackbarData?.dismiss()
        return NavEntry(UUID.randomUUID().toString(), destination, returnTo).also { backStack += it }
    }

    fun openList(id: String?) {
        movingMedicine = null; trashItems = null; snapshot = null; home.selected = null
        homeIndexModel.clear(); selectedListId = id; loadAttempt++
    }

    /** Opens a screen that lives in another list, and remembers the way back. */
    fun openIn(listKey: String, destination: Destination) {
        if (busy) return
        val selected = selectedListId ?: MAIN_LIST_KEY
        if (listKey == selected) { push(destination); return }
        if (allLists.none { it.key == listKey }) { errorMessage = "The list this medicine is in was deleted."; return }
        openList(idOf(listKey)); push(destination, returnTo = selected)
    }

    fun pop() {
        if (backStack.size <= 1 || mediaDrafts[backStack.last().id]?.locked == true) return
        Haptics.action(view)
        val removed = backStack.removeAt(backStack.lastIndex)
        discardDraft(removed.id); pasteTexts.remove(removed.id)
        stateHolder.removeState(removed.id)
        removed.returnTo?.let { openList(idOf(it)) }
    }

    fun removeMedicineDestinations(medicineId: String) {
        val retained = backStack.filterNot { entry ->
            when (val destination = entry.destination) {
                is Destination.Detail -> destination.medicineId == medicineId
                is Destination.Editor -> destination.medicineId == medicineId
                else -> false
            }
        }
        val gone = backStack.filterNot { it in retained }
        gone.forEach { stateHolder.removeState(it.id); discardDraft(it.id) }
        backStack.clear()
        if (retained.isEmpty()) {
            backStack += NavEntry("home", Destination.Home)
        } else {
            backStack.addAll(retained)
        }
        gone.firstNotNullOfOrNull { it.returnTo }?.let { openList(idOf(it)) }
    }

    fun undoable(message: String, undo: suspend () -> Unit) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            if (snackbarHostState.showSnackbar(message, "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                try { undo(); Haptics.confirm(view) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "Undo failed." }
            }
        }
    }

    fun moveToTrash(item: Medicine) {
        if (busy) return
        busy = true
        val target = repository
        fun show(result: AppSnapshot) { if (selectedListId == target.listId) snapshot = result else loadAttempt++ }
        scope.launch {
            try {
                show(target.moveMedicineToTrash(item.id))
                removeMedicineDestinations(item.id)
                Haptics.confirm(view)
                undoable("“${item.name}” moved to Trash") { show(target.restoreMedicine(item.id)) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "Could not move the medicine to Trash." }
            finally { busy = false }
        }
    }

    fun runTrashOnlyOperation(
        onSuccess: () -> Unit = {},
        operation: suspend () -> Int,
    ) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val nextTrashCount = operation()
                snapshot = snapshot?.copy(trashCount = nextTrashCount)
                Haptics.confirm(view)
                onSuccess()
            } catch (error: Throwable) {
                Haptics.reject(view)
                errorMessage = error.message ?: "The Trash operation could not be completed."
            } finally {
                busy = false
            }
        }
    }

    fun runOperation(
        successMessage: String? = null,
        onSuccess: () -> Unit = {},
        operation: suspend () -> AppSnapshot,
    ) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val selected = selectedListId
                val result = operation()
                // Never one list's medicines under another's name.
                if (selectedListId == selected) snapshot = if (allManual) selectedSnapshot() else result
                Haptics.confirm(view)
                if (successMessage != null) {
                    Toast.makeText(context, successMessage, Toast.LENGTH_SHORT).show()
                }
                onSuccess()
            } catch (error: Throwable) {
                Haptics.reject(view)
                errorMessage = error.message ?: "The operation could not be completed."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        try { importedLists = listStore.lists(); deletedLists = listStore.deletedLists(); catalogLoaded = true } catch (error: Exception) { errorMessage = error.message }
    }

    fun selectList(id: String?, destination: Destination = Destination.Home) {
        if (busy) return
        backStack.forEach { stateHolder.removeState(it.id); discardDraft(it.id); pasteTexts.remove(it.id) }
        backStack.clear()
        backStack += NavEntry("home", Destination.Home)
        if (destination != Destination.Home) backStack += NavEntry(UUID.randomUUID().toString(), destination)
        quickCaptureId = null
        movingAll = null
        home.clear()
        openList(id)
        scope.launch { snackbarHostState.currentSnackbarData?.dismiss(); drawerState.close() }
    }

    /** One change to one medicine, wherever it is shown from. */
    suspend fun changeMedicine(id: String, work: suspend (PharmacyRepository, String) -> AppSnapshot) {
        snackbarHostState.currentSnackbarData?.dismiss()
        val selected = selectedListId
        val ref = if (allManual) ListMedicineRef.decode(id) else ListMedicineRef(selected ?: MAIN_LIST_KEY, id)
        val saved = work(repositoryFor(idOf(ref.listKey)), ref.medicineId)
        if (selectedListId == selected) snapshot = if (selected == ALL_MANUAL_LISTS) selectedSnapshot() else saved
    }

    /** Finished even if the screen that asked is left meanwhile; otherwise the list would go on showing, and later save, the old price. */
    suspend fun savePrice(id: String, price: Long) {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        scope.launch {
            try { changeMedicine(id) { target, medicineId -> target.setSellingPrice(medicineId, price) }; done.complete(Unit) }
            catch (failure: Throwable) { done.completeExceptionally(failure) }
        }
        done.await()
    }

    /** Shows the new count at once and writes after it, so quick taps all count. */
    fun setStock(id: String, count: Long) {
        snackbarHostState.currentSnackbarData?.dismiss()
        val value = count.coerceAtLeast(0).toString()
        snapshot = snapshot?.let { shown -> shown.copy(items = shown.items.map { if (it.id == id) it.withFact(ImportField.QUANTITY, value) else it }) }
        val turn = ++stockWrites
        val selected = selectedListId
        val ref = if (allManual) ListMedicineRef.decode(id) else ListMedicineRef(selected ?: MAIN_LIST_KEY, id)
        scope.launch {
            try {
                val saved = stockMutex.withLock { repositoryFor(idOf(ref.listKey)).setFact(ref.medicineId, ImportField.QUANTITY, value) }
                if (turn == stockWrites && selectedListId == selected && !allManual) snapshot = saved
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "The stock could not be saved."; loadAttempt++ }
        }
    }

    fun toggleFavorite(id: String) {
        scope.launch {
            try {
                val selected = selectedListId
                val ref = if (allManual) ListMedicineRef.decode(id) else ListMedicineRef(selected ?: MAIN_LIST_KEY, id)
                val next = repositoryFor(idOf(ref.listKey)).toggleFavorite(ref.medicineId)
                if (next != null && selectedListId == selected) snapshot = snapshot?.let { shown -> shown.copy(items = shown.items.map { if (it.id == id) it.copy(favorite = next) else it }) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "Could not update favorite." }
        }
    }

    fun newMedicine(category: String? = null, capture: String? = null, name: String? = null, code: MedicineCode? = null) {
        val editor = Destination.Editor(null, category, capture, name)
        if (allManual) { pendingCode = code; addToList = editor }
        else push(editor).also { if (code != null) mediaDrafts[it.id] = MedicineMedia(listOf(code)) }
    }

    fun startTransfer(item: Medicine) {
        scope.launch {
            try { mainSnapshot = baseRepository.loadSnapshot(); movingMedicine = item }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (error: Exception) { errorMessage = error.message ?: "Could not open your lists." }
        }
    }

    fun openMedicine(id: String) {
        if (allManual) ListMedicineRef.decode(id).let { openIn(it.listKey, Destination.Detail(it.medicineId)) } else push(Destination.Detail(id))
    }

    fun openPurchase(id: String) { push(Destination.Purchase(id)) }

    fun openPaste(into: String? = null, text: String? = null) {
        // What was copied last is often the instructions themselves.
        val ready = text ?: PocketShare.clipboardText(context)?.takeUnless { it.trim().startsWith(PocketText.agentPrompt.trim().take(60)) }
        val entry = push(Destination.Paste(into))
        if (ready != null) pasteTexts[entry.id] = ready
    }

    fun trashSelected(ids: List<String>) {
        if (busy || ids.isEmpty()) return
        busy = true
        val target = repository
        fun show(result: AppSnapshot) { if (selectedListId == target.listId) snapshot = result }
        scope.launch {
            try {
                show(withContext(NonCancellable) { target.setTrashed(ids, true) })
                home.selected = null; Haptics.confirm(view)
                undoable("${ids.size} moved to Trash") { show(withContext(NonCancellable) { target.setTrashed(ids, false) }) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "These medicines could not be moved to Trash." }
            finally { busy = false }
        }
    }

    fun moveSelected(key: String, moves: List<MedicineMove>, remove: Boolean, takePrices: Boolean) {
        if (busy) return
        busy = true
        val source = repository
        val sourceKey = selectedListId ?: MAIN_LIST_KEY
        val destination = repositoryFor(idOf(key))
        val name = allLists.firstOrNull { it.key == key }?.name.orEmpty()
        fun show(result: AppSnapshot) { if (selectedListId == source.listId) snapshot = result }
        scope.launch {
            try {
                // The purchases a medicine came from follow it, so its history doesn't break.
                val (result, rows) = withContext(NonCancellable) {
                    val result = source.moveMedicines(moves, destination, remove, takePrices)
                    var rows = emptyMap<String, String>()
                    if (remove) purchases.attempt { rows = purchases.store.followMedicines(result.arrived.map { (from, to) -> ListMedicineRef(sourceKey, from).encode() to ListMedicineRef(key, to).encode() }.toMap()) }
                    result to rows
                }
                home.selected = null; movingAll = null; show(result.source); Haptics.confirm(view)
                result.photosAdded.forEach { bumpPhotoVersion(photoVersions, it) }
                busy = false; pop()
                undoable("${moves.size} ${if (remove) "moved" else "copied"} to $name") {
                    show(withContext(NonCancellable) {
                        // First what could be missing: if Trash was emptied, the medicines stay where they went.
                        val back = if (remove) source.setTrashed(moves.map { it.sourceId }, false) else source.loadSnapshot()
                        destination.revertMedicines(result.previous, result.created, result.photosAdded)
                        if (rows.isNotEmpty()) purchases.attempt { purchases.store.pointRowsAt(rows) }
                        back
                    })
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "These medicines could not be moved." }
            finally { busy = false }
        }
    }

    /** Everything in the open list goes to the move screen, where what is already in the other list is joined. */
    fun moveAll() {
        val shown = snapshot ?: return
        if (busy || allManual || shown.items.isEmpty()) return
        home.selected = shown.items.mapTo(hashSetOf()) { it.id }; movingAll = selectedListId ?: MAIN_LIST_KEY
        push(Destination.Move)
    }

    fun deletePurchase(list: PurchaseList) {
        purchases.run({
            val gone = backStack.filter { (it.destination as? Destination.Purchase)?.id == list.id || (it.destination as? Destination.Paste)?.into == list.id }
            backStack.removeAll(gone); gone.forEach { stateHolder.removeState(it.id) }
            Haptics.confirm(view)
            undoable("Purchase deleted") { purchases.attempt { purchases.store.setDeleted(list.id, false) } }
        }) { purchases.store.setDeleted(list.id, true) }
    }

    suspend fun reloadLists() { importedLists = listStore.lists(); deletedLists = listStore.deletedLists() }

    /** A list that starts over gets new files. An open handle would keep writing to the old ones, which no longer exist. */
    suspend fun forget(id: String) { repositories.remove(id)?.closeWhenIdle() }

    fun deleteList(list: MedicationList) {
        val id = list.id ?: return
        if (busy) return
        scope.launch {
            try {
                listStore.setDeleted(id, true); drawerState.close()
                if (selectedListId == id) selectList(null)
                forget(id)
                reloadLists(); Haptics.confirm(view)
                undoable("“${list.name}” deleted") { listStore.setDeleted(id, false); reloadLists() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { errorMessage = error.message ?: "This list could not be deleted." }
        }
    }

    fun shareMedicines(name: String, shown: AppSnapshot, items: List<Medicine>) {
        // Costs hidden on the screen are not sent either.
        val safe = if (shown.showCosts) items else items.map { item -> item.copy(importedFields = item.importedFields.filter { it.field != ImportField.WHOLESALE_PRICE }) }
        scope.launch {
            try { PocketShare.text(context, name, withContext(Dispatchers.Default) { PocketText.encode(name, shown.currency, safe, shown.categories) }) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (error: Exception) { errorMessage = error.message ?: "This list could not be shared." }
        }
    }

    fun createPurchase(uris: List<android.net.Uri>) = purchases.createFromPhotos(uris) { id -> Haptics.confirm(view); openPurchase(id) }

    fun typePurchase() {
        val today = java.time.LocalDate.now()
        val list = PurchaseList(name = "Purchase ${formatDay(today)}", date = today)
        purchases.run({ openPurchase(list.id) }) { purchases.store.save(list) }
    }

    fun applyPurchase(list: PurchaseList, key: String, plan: ApplyPlan) {
        if (busy) return
        busy = true
        val target = repositoryFor(idOf(key))
        val name = allLists.firstOrNull { it.key == key }?.name.orEmpty()
        fun show(result: AppSnapshot) { if (selectedListId == idOf(key)) snapshot = result else if (allManual) loadAttempt++ }
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val marked = list.copy(lines = list.lines.map { line -> plan.medicineOfLine[line.id]?.let { line.copy(medicineRef = ListMedicineRef(key, it).encode(), appliedAt = now) } ?: line })
                // The medicines and the purchase live in two files. If the second write fails, the first is taken back,
                // and turning the phone in between must not leave the stock added and the purchase still waiting.
                val (saved, done) = withContext(NonCancellable) {
                    val saved = target.saveMedicines(plan.saved)
                    if (purchases.attempt { purchases.store.save(marked) }) saved to true else target.revertMedicines(plan.previous, plan.created) to false
                }
                show(saved)
                if (!done) return@launch
                val typed = list.lines.mapNotNull { line -> typedPrices.remove(line.id)?.let { line.id to it } }
                Haptics.confirm(view)
                busy = false; pop()
                undoable("${plan.medicineOfLine.size} ${if (plan.medicineOfLine.size == 1) "item" else "items"} added to $name") {
                    typedPrices.putAll(typed)
                    show(withContext(NonCancellable) {
                        target.revertMedicines(plan.previous, plan.created).also {
                            purchases.attempt {
                                val current = purchases.store.lists().firstOrNull { it.id == list.id } ?: return@attempt
                                purchases.store.save(current.copy(lines = current.lines.map { if (it.id in plan.medicineOfLine) it.copy(medicineRef = null, appliedAt = null) else it }))
                            }
                        }
                    })
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "These items could not be added." }
            finally { busy = false }
        }
    }

    /** A purchase that becomes a medicine list of its own, to be priced and then moved wherever it belongs. */
    fun makeListFromPurchase(list: PurchaseList, plan: ApplyPlan, name: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val created = withContext(NonCancellable) {
                    val created = listStore.createManual(name)
                    try {
                        val target = baseRepository.forList(created.id, false).also { repositories[created.id] = it }
                        target.setCurrency(list.currency); target.saveMedicines(plan.saved)
                        val now = System.currentTimeMillis()
                        val marked = list.copy(lines = list.lines.map { line -> plan.medicineOfLine[line.id]?.let { line.copy(medicineRef = ListMedicineRef(created.id, it).encode(), appliedAt = now) } ?: line })
                        if (purchases.attempt { purchases.store.save(marked) }) created else { listStore.setDeleted(created.id, true); null }
                    } catch (failure: Exception) { listStore.setDeleted(created.id, true); throw failure }
                } ?: return@launch
                val typed = list.lines.mapNotNull { line -> typedPrices.remove(line.id)?.let { line.id to it } }
                reloadLists(); Haptics.confirm(view)
                busy = false; selectList(created.id)
                undoable("“${created.name}” made with ${plan.saved.size} ${if (plan.saved.size == 1) "medicine" else "medicines"}") {
                    typedPrices.putAll(typed)
                    withContext(NonCancellable) {
                        listStore.setDeleted(created.id, true)
                        purchases.attempt {
                            val current = purchases.store.lists().firstOrNull { it.id == list.id } ?: return@attempt
                            purchases.store.save(current.copy(lines = current.lines.map { if (it.medicineRef?.startsWith("${created.id}::") == true) it.copy(medicineRef = null, appliedAt = null) else it }))
                        }
                    }
                    if (selectedListId == created.id) selectList(null)
                    forget(created.id); reloadLists()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "This list could not be made." }
            finally { busy = false }
        }
    }

    fun saveMedicineTable(table: MedicineTable, key: String?, name: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val created = withContext(NonCancellable) {
                val created = if (key == null) listStore.createManual(name) else null
                val target = if (created != null) baseRepository.forList(created.id, false).also { repositories[created.id] = it } else repositoryFor(idOf(requireNotNull(key)))
                try {
                    if (created != null) table.currency?.let { target.setCurrency(it) }
                    val before = target.loadSnapshot()
                    val (items, categories) = withContext(Dispatchers.Default) { tableToMedicines(table, before.items, before.categories) }
                    target.saveMedicines(items, categories)
                } catch (failure: Exception) { created?.let { listStore.setDeleted(it.id, true) }; throw failure }
                created
                }
                reloadLists(); Haptics.confirm(view)
                Toast.makeText(context, "${table.rows.size} medicines saved", Toast.LENGTH_SHORT).show()
                busy = false
                selectList(created?.id ?: idOf(key.orEmpty()))
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Haptics.reject(view); errorMessage = error.message ?: "This list could not be saved." }
            finally { busy = false }
        }
    }

    val photoSource = rememberPhotoSource(::createPurchase)

    LaunchedEffect(incoming, purchases.all != null, snapshot != null) {
        if (incoming == null || purchases.all == null || snapshot == null) return@LaunchedEffect
        when (incoming) {
            is Incoming.Photos -> if (photoHomes(purchases.active).isNotEmpty()) arrivedPhotos = incoming.uris else createPurchase(incoming.uris)
            is Incoming.Text -> openPaste(text = incoming.value)
            is Incoming.TextFile -> try { openPaste(text = withContext(Dispatchers.IO) { PocketShare.readable(requireNotNull(context.contentResolver.openInputStream(incoming.uri)) { "This file could not be opened." }) }) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (error: Exception) { errorMessage = error.message ?: "This file could not be read." }
        }
        onIncomingTaken()
    }

    LaunchedEffect(repository, loadAttempt, catalogLoaded, importedLists, mainName) {
        if (!catalogLoaded) return@LaunchedEffect
        if (selectedListId != null && !allManual && allLists.none { it.id == selectedListId }) { selectList(null); return@LaunchedEffect }
        try {
            snapshot = selectedSnapshot()
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            errorMessage = error.message ?: "Unable to open local storage."
        }
    }

    /** One way back for the arrow and for the phone's own Back. */
    fun leave() {
        if (busy) return
        val moving = backStack.last().destination == Destination.Move && movingAll != null
        pop()
        if (moving) { movingAll = null; home.selected = null }
    }
    BackHandler(enabled = backStack.size > 1) { leave() }

    LaunchedEffect(snapshot, movingAll, backStack.size) {
        if (movingAll != null && snapshot != null && backStack.size == 1 && home.selected == null) if (movingAll == (selectedListId ?: MAIN_LIST_KEY)) moveAll() else movingAll = null
    }

    val current = snapshot
    // While another list opens there is no snapshot, and the colours stay.
    val look = remember { arrayOf(baseRepository.appearance()) }
    if (current != null) look[0] = Appearance(current.themePreference, current.colorTheme, current.pureBlack)
    PharmacyPocketTheme(look[0].theme, look[0].color, look[0].pureBlack) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = backStack.last().destination == Destination.Home && !busy,
            drawerContent = {
                var summaries by remember { mutableStateOf<Map<String, ListSummary>>(emptyMap()) }
                val opening = drawerState.targetValue == DrawerValue.Open
                LaunchedEffect(opening, importedLists) {
                    if (opening) summaries = withContext(Dispatchers.IO) { allLists.mapNotNull { list -> runCatching { list.key to repositoryFor(list.id).summary() }.getOrNull() }.toMap() }
                }
                fun closeAnd(action: () -> Unit) { scope.launch { drawerState.close() }; action() }
                LibraryDrawer(allLists, selectedListId ?: MAIN_LIST_KEY, !busy,
                    drawerState = drawerState, onSelect = { selectList(idOf(it)) },
                    onCreate = { creatingList = true; listNameDraft = "" },
                    onRename = { namingList = it; listNameDraft = it.name },
                    onSpreadsheet = { closeAnd { push(Destination.SpreadsheetImport) } },
                    onImportSettings = { closeAnd { push(Destination.SpreadsheetSettings) } },
                    onBackups = { closeAnd { push(Destination.Backups) } },
                    onSettings = { closeAnd { if (allManual) settingsListPicker = true else push(Destination.Settings) } },
                    importSettingsAvailable = selectedList?.mappings?.isNotEmpty() == true,
                    attention = attentionRows(snapshot, repository.isImportedList) { attention -> closeAnd { home.show(attention = attention) } },
                    purchases = purchases.active.count { it.stage != PurchaseStage.DONE }.takeIf { it > 0 }?.let { "$it to finish" }, onPurchases = { closeAnd { push(Destination.Purchases) } },
                    onMoveAll = { list -> closeAnd { if ((selectedListId ?: MAIN_LIST_KEY) == list.key) moveAll() else { selectList(list.id); movingAll = list.key } } },
                    counts = summaries.mapValues { it.value.count },
                    // Lists made before the app wrote this down are dated by their first medicine.
                    added = allLists.mapNotNull { list -> (importedLists.firstOrNull { it.id == list.id }?.createdAt ?: summaries[list.key]?.firstAdded)?.let { list.key to it } }.toMap(), onPaste = { closeAnd { openPaste() } },
                    onShare = { list -> closeAnd { scope.launch { try { val shown = repositoryFor(list.id).loadSnapshot(); shareMedicines(list.name, shown, shown.items) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (error: Exception) { errorMessage = error.message } } } },
                    onDelete = ::deleteList, trashCount = snapshot?.trashCount ?: 0,
                    onTrash = if (allManual) null else { { closeAnd { trashItems = null; push(Destination.Trash) } } },
                    deleted = deletedLists.map { MedicationList(it.id, it.name, it.imported) },
                    onRestore = { list -> scope.launch { try { listStore.setDeleted(requireNotNull(list.id), false); reloadLists(); Haptics.confirm(view) } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (error: Exception) { errorMessage = error.message } } })
            },
        ) {
        Box(Modifier.fillMaxSize().imePadding()) {
        if (current == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            val entry = backStack.last()
            val onHome = entry.destination == Destination.Home
            stateHolder.SaveableStateProvider(entry.id) {
                when (val destination = entry.destination) {
                    Destination.Home -> {
                        val dock = DockModel(listOf(PeekChoice(AppSymbol.EDIT, "New medicine") { newMedicine(home.category) }, PeekChoice(AppSymbol.CAMERA, "Scan or photograph it") { scanning = true },
                            PeekChoice(AppSymbol.RECEIPT, "Photograph an invoice", onChoose = photoSource.camera), PeekChoice(AppSymbol.PASTE, "Paste a list") { openPaste() }, PeekChoice(AppSymbol.FIELDS, "Import a spreadsheet") { push(Destination.SpreadsheetImport) }),
                            "Add medicine", onAdd = { newMedicine(home.category) }, onScan = { scanning = true }, searchHint = "Search medicines")
                        val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
                        run {
                            val listName = if (allManual) "All my lists" else selectedList?.name ?: mainName
                            // The other lists are read once per search, not once per letter.
                            val otherLists = remember(selectedListId, importedLists, home.searching) {
                                scope.async(start = CoroutineStart.LAZY) {
                                    allLists.filter { if (allManual) it.imported else it.id != selectedListId }.mapNotNull { list -> runCatching { repositoryFor(list.id).loadSnapshot() }.getOrNull()?.let { shown -> Triple(list, shown.currency, withContext(Dispatchers.Default) { buildSearchIndex(shown.items) }) } }
                                }
                            }
                            // Once other medicines are the larger part, it is no longer the list of one invoice.
                            val invoice = remember(purchases.all, selectedListId, current.items) {
                                val prefix = "$selectedListId::"; val here = current.items.mapTo(hashSetOf()) { it.id }
                                fun refs(list: PurchaseList) = list.lines.mapNotNull { it.medicineRef?.takeIf { ref -> ref.startsWith(prefix) }?.removePrefix(prefix) }.filter { it in here }.distinct().size
                                if (selectedListId == null || allManual) null else purchases.active.filter { refs(it) > 0 }.singleOrNull()?.takeIf { refs(it) * 2 >= here.size }
                            }
                            HomeScreen(
                                snapshot = current, state = home, dock = dock, indexModel = homeIndexModel, onLists = openDrawer, listName = listName, imported = repository.isImportedList,
                                onOpenMedicine = ::openMedicine, onMore = { actionsFor = it.id }, onSavePrice = ::savePrice, onToggleFavorite = { toggleFavorite(it.id) },
                                onSetLargeText = { value -> runOperation { baseRepository.setLargeText(value).let { if (allManual) it else repository.loadSnapshot() } } },
                                onSetShowCosts = { value -> runOperation { baseRepository.setShowCosts(value).let { if (allManual) it else repository.loadSnapshot() } } },
                                onShare = { items -> shareMedicines(listName, current, items) }, onAddFromSearch = { newMedicine(home.category, name = it) }, onPasteList = { openPaste() },
                                loadPhoto = { id -> if (allManual) ListMedicineRef.decode(id).let { repositoryFor(idOf(it.listKey)).loadPhoto(it.medicineId) } else repository.loadPhoto(id) },
                                photoVersions = photoVersions,
                                onMoveSelected = if (allManual) null else { { snackbarHostState.currentSnackbarData?.dismiss(); push(Destination.Move) } }, onTrashSelected = ::trashSelected,
                                purchasesWaiting = purchases.active.count { it.stage != PurchaseStage.DONE }, onPurchases = { push(Destination.Purchases) }, onSetPrices = { push(Destination.Prices) },
                                onMoveAll = if (allManual || allLists.count { !it.imported } < 2) null else ::moveAll,
                                searchElsewhere = { query -> searchLists(query, otherLists.await()) }, onOpenElsewhere = { found -> openIn(found.list.key, Destination.Detail(found.item.id)) },
                                invoice = invoice, onOpenInvoice = { invoice?.let { push(Destination.Purchase(it.id)) } },
                                onDeleteList = allLists.firstOrNull { it.id == selectedListId && it.id != null }?.let { list -> { deleteList(list) } },
                            )
                        }
                    }

                    Destination.Purchases -> PurchasesScreen(purchases, DockModel(listOf(PeekChoice(AppSymbol.CAMERA, "Photograph an invoice", onChoose = photoSource.camera), PeekChoice(AppSymbol.PHOTO, "Choose from gallery", onChoose = photoSource.gallery),
                        PeekChoice(AppSymbol.PASTE, "Paste a list") { openPaste() }, PeekChoice(AppSymbol.EDIT, "Type it in", onChoose = ::typePurchase)), "Add purchase", onAdd = null, onScan = null, searchHint = "Search purchases"),
                        purchaseQuery, { purchaseQuery = it }, purchaseSearching, { purchaseSearching = it }, onBack = ::pop, onOpen = ::openPurchase, onPaste = { openPaste() }, photos = photoSource)

                    Destination.Prices -> PriceScreen(current, loadReferences = { items ->
                        // The combined view already holds every list.
                        if (allManual) emptyMap() else {
                            val others = allLists.filter { !it.imported && it.id != selectedListId }.mapNotNull { list -> runCatching { repositoryFor(list.id).loadSnapshot() }.getOrNull()?.takeIf { it.currency.trim().equals(current.currency.trim(), ignoreCase = true) }?.let { list.name to it.items } }
                            withContext(Dispatchers.Default) { priceReferences(items, others) { ensureActive() } }
                        }
                    }, onSave = ::savePrice, onMoveAll = if (allManual || allLists.count { !it.imported } < 2) null else { { pop(); moveAll() } }, onBack = ::pop)

                    is Destination.Purchase -> PurchaseDetailScreen(purchases, destination.id, onBack = ::pop,
                        onPaste = { openPaste(destination.id) }, onApply = { push(Destination.ApplyPurchase(destination.id)) },
                        onOpenMedicine = { ref -> ListMedicineRef.decode(ref).let { openIn(it.listKey, Destination.Detail(it.medicineId)) } }, onDelete = ::deletePurchase, listExists = { key -> !catalogLoaded || allLists.any { it.key == key } })

                    is Destination.Paste -> {
                        val into = destination.into?.let(purchases::find)
                        PasteScreen(viewModel(key = "paste-${entry.id}") { PasteModel() }, purchases, into, allLists, selectedListId ?: MAIN_LIST_KEY, pasteTexts[entry.id], busy || purchases.busy, currencyOf = { repositoryFor(idOf(it)).loadSnapshot().currency }, onBack = ::pop,
                            onSavePurchases = { drafts, into ->
                                purchases.accept(acceptPlan(drafts, into, purchases.active), into) { ids ->
                                    Haptics.confirm(view); pop()
                                    val open = (backStack.last().destination as? Destination.Purchase)?.id
                                    if (open != null && open !in ids) pop()
                                    if (ids.size > 1) { if (backStack.last().destination != Destination.Purchases) push(Destination.Purchases) }
                                    else if (open != ids.singleOrNull()) ids.singleOrNull()?.let { push(Destination.Purchase(it)) }
                                }
                            }, onSaveMedicines = ::saveMedicineTable)
                    }

                    is Destination.ApplyPurchase -> {
                        val list = purchases.find(destination.id)
                        if (list == null) LaunchedEffect(purchases.all) { if (purchases.all != null) pop() }
                        else ApplyPurchaseScreen(list, purchases.active, allLists,
                            // The rest of an invoice goes where its first rows went.
                            list.lines.firstNotNullOfOrNull { it.medicineRef }?.let { ListMedicineRef.decode(it).listKey } ?: NEW_LIST_KEY, busy,
                            loadSnapshot = { if (it == NEW_LIST_KEY) AppSnapshot(emptyList(), PharmacyDefaults.categories, false, list.currency, current.themePreference, showCosts = current.showCosts) else repositoryFor(idOf(it)).loadSnapshot() },
                            prices = typedPrices, onBack = { if (!busy) pop() }, onApply = { key, plan, name -> if (key == NEW_LIST_KEY) makeListFromPurchase(list, plan, name) else applyPurchase(list, key, plan) })
                    }

                    Destination.Move -> {
                        val chosen = current.items.filter { it.id in home.selected.orEmpty() }
                        if (chosen.isEmpty() || allManual) LaunchedEffect(Unit) { if (!busy) pop() }
                        else MoveScreen(chosen, selectedList?.name ?: mainName, current.currency, current.showCosts, repository.isImportedList, allLists.filter { !it.imported && it.id != selectedListId }, busy,
                            loadSnapshot = { repositoryFor(idOf(it)).loadSnapshot() }, onBack = ::leave, onMove = ::moveSelected)
                    }

                    Destination.SpreadsheetImport, Destination.SpreadsheetSettings -> SpreadsheetImportScreen(
                        busy = busy,
                        onBack = ::pop,
                        modelKey = "import-${entry.id}",
                        editList = if (destination == Destination.SpreadsheetSettings) selectedList else null,
                        loadSource = selectedList?.let { list -> { listStore.loadSource(list) } },
                        onImport = { name, source, mappings, prepared, sourceData, onCreated ->
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    try {
                                        if (destination == Destination.SpreadsheetSettings) {
                                            val list = listStore.update(requireNotNull(selectedList), name, mappings, prepared, sourceData)
                                            importedLists = importedLists.map { if (it.id == list.id) list else it }
                                            snapshot = repository.loadSnapshot()
                                            onCreated(); pop()
                                        } else {
                                            val list = listStore.create(name, source, mappings, prepared, sourceData)
                                            importedLists = importedLists + list
                                            onCreated()
                                            busy = false
                                            selectList(list.id)
                                        }
                                    } catch (error: Exception) {
                                        errorMessage = error.message ?: "Could not create the imported list."
                                    } finally { busy = false }
                                }
                            }
                        },
                    )

                    Destination.Backups -> ListBackupScreen(
                        modelKey = "backup-${entry.id}", lists = allLists, initialKey = selectedListId?.takeUnless { it == ALL_MANUAL_LISTS } ?: MAIN_LIST_KEY,
                        onBack = ::pop, loadSnapshot = { key -> repositoryFor(key.takeUnless { it == MAIN_LIST_KEY }).loadSnapshot() },
                        exportList = { key, selection -> repositoryFor(key.takeUnless { it == MAIN_LIST_KEY }).exportBackup(selection) },
                        onImport = { entries, destinationKey, mode ->
                            entries.mapNotNull { it.list.id }.filter { id -> allLists.none { it.id == id } }.forEach { forget(it) }
                            LibraryRestorer(context.applicationContext).restore(entries, destinationKey, mode)
                        },
                        onDataChanged = {
                            reloadLists(); purchases.reload()
                            mainName = namingPrefs.getString("main", "My medications") ?: "My medications"
                            snapshot = selectedSnapshot()
                        }, purchaseLists = purchases.active, purchaseStore = purchases.store,
                    )
                    Destination.Settings -> SettingsScreen(
                        snapshot = current,
                        onBack = { if (!busy) pop() },
                        onManageCategories = { if (!busy) push(Destination.Categories) },
                        onTrash = {
                            trashItems = null
                            push(Destination.Trash)
                        },
                        onSetLargeText = { value ->
                            runOperation { repository.setLargeText(value) }
                        },
                        onSetCurrency = { value ->
                            runOperation("Currency saved") { repository.setCurrency(value) }
                        },
                        onSetColorTheme = { value -> runOperation { repository.setColorTheme(value) } },
                        onSetPureBlack = { value -> runOperation { repository.setPureBlack(value) } },
                        onSetTheme = { value ->
                            runOperation { repository.setThemePreference(value) }
                        },
                        onImport = { data, mode ->
                            runOperation("Import complete") { repository.importBackup(data, mode) }
                        },
                        exportBackup = { repository.exportBackup() },
                        onBackups = { push(Destination.Backups) },
                        listName = selectedList?.name ?: mainName,
                    )

                    Destination.Categories -> CategoryManagerScreen(
                        snapshot = current,
                        onBack = ::pop,
                        onSaveCategory = { category ->
                            runOperation("Category saved") { repository.saveCategory(category) }
                        },
                    )

                    Destination.Trash -> {
                        LaunchedEffect(entry.id, current.trashCount) {
                            try {
                                trashItems = repository.loadTrash()
                            } catch (error: Throwable) {
                                trashItems = emptyList()
                                Haptics.reject(view)
                                errorMessage = error.message ?: "Could not load Trash."
                            }
                        }
                        TrashScreen(
                            snapshot = current,
                            trashItems = trashItems,
                            busy = busy,
                            onBack = ::pop,
                            onRestore = { trashed ->
                                runOperation { repository.restoreMedicine(trashed.medicine.id) }
                            },
                            onDeleteForever = { trashed ->
                                runTrashOnlyOperation(
                                    onSuccess = {
                                        trashItems = trashItems?.filterNot {
                                            it.medicine.id == trashed.medicine.id
                                        }
                                    },
                                ) { repository.permanentlyDeleteMedicine(trashed.medicine.id) }
                            },
                            onRestoreAll = {
                                runOperation { repository.restoreAllTrash() }
                            },
                            onEmptyTrash = {
                                runTrashOnlyOperation(
                                    onSuccess = { trashItems = emptyList() },
                                ) { repository.emptyTrash() }
                            },
                        )
                    }

                    is Destination.Editor -> {
                        val media = mediaDrafts.getOrPut(entry.id) {
                            MedicineMedia(current.items.firstOrNull { it.id == destination.medicineId }?.codes.orEmpty())
                        }
                        MedicineEditorScreen(
                            snapshot = current,
                            medicineId = destination.medicineId,
                            initialCategory = destination.category,
                            initialCapture = destination.initialCapture,
                            initialName = destination.name,
                            busy = busy,
                            onBack = { if (!busy) pop() },
                            onManageCategories = { if (!busy && !media.locked) push(Destination.Categories) },
                            loadPhoto = repository::loadPhoto,
                            importedTemplate = selectedList?.takeIf { it.imported }?.mappings?.filter { it.field !in listOf(ImportField.NAME, ImportField.NOTE, ImportField.DESCRIPTION, ImportField.IGNORE) }?.map {
                                ImportedField("column-${it.column}", it.label, if (it.field.categoryLevel == 1) destination.category.orEmpty() else "", it.field, it.onCard, it.priceFormat)
                            },
                            media = media,
                            onSave = { medicine ->
                                runOperation(
                                    successMessage = "Medicine saved",
                                    onSuccess = ::pop,
                                ) {
                                    media.save(repository, medicine).also { bumpPhotoVersion(photoVersions, medicine.id) }
                                }
                            },
                            onMoveToTrash = ::moveToTrash,
                        )
                    }

                    is Destination.Detail -> MedicineDetailScreen(
                        snapshot = current,
                        medicineId = destination.medicineId,
                        busy = busy,
                        onBack = { if (!busy) pop() },
                        onEdit = { push(Destination.Editor(destination.medicineId, null)) },
                        onSavePrice = { price -> savePrice(destination.medicineId, price) },
                        onSetStock = if (repository.isImportedList) null else { { setStock(destination.medicineId, it) } },
                        history = remember(purchases.all, selectedListId, destination.medicineId) { purchaseHistory(purchases.active, selectedListId ?: MAIN_LIST_KEY, destination.medicineId) },
                        onOpenPurchase = { push(Destination.Purchase(it)) },
                        onToggleFavorite = { toggleFavorite(it.id) },
                        onMoveToTrash = ::moveToTrash,
                        loadPhoto = repository::loadPhoto,
                        photoVersion = photoVersions[destination.medicineId] ?: 0,
                        onMoveToMain = ::startTransfer,
                    )
                }
            }
            quickCaptureId?.let { id ->
                val medicine = current.items.firstOrNull { it.id == id }
                if (medicine != null) MedicineCameraScreen(
                    title = medicine.name,
                    existingCodes = medicine.codes.mapTo(mutableSetOf()) { it.value },
                    onCode = { code, acknowledge ->
                        scope.launch {
                            try { cameraSaveMutex.withLock {
                                val latest = snapshot ?: throw IllegalStateException("Medicine unavailable")
                                val item = latest.items.firstOrNull { it.id == id }
                                    ?: throw IllegalStateException("Medicine unavailable")
                                val validated = validateCodes(listOf(code)).single()
                                val owner = latest.items.firstOrNull { candidate ->
                                    candidate.codes.any { it.value == validated.value }
                                }
                                when {
                                    owner?.id == id -> acknowledge(MediaSaveResult(true, "Code already added"))
                                    owner != null -> acknowledge(MediaSaveResult(false, "Code belongs to ${owner.name}"))
                                    item.codes.size >= 20 -> acknowledge(MediaSaveResult(false, "A medicine can have up to 20 codes"))
                                    else -> {
                                        snapshot = repository.saveMedicine(item.copy(codes = item.codes + validated))
                                        acknowledge(MediaSaveResult(true, "Saved ${if (validated.kind == com.aqsama.pharmacypocket.data.CodeKind.BARCODE) "barcode" else "QR"}"))
                                    }
                                }
                            } } catch (error: Exception) {
                                acknowledge(MediaSaveResult(false, error.message ?: "Could not save code"))
                            }
                        }
                    },
                    onPhoto = { bytes, acknowledge ->
                        scope.launch {
                            try { cameraSaveMutex.withLock {
                                val item = snapshot?.items?.firstOrNull { it.id == id }
                                    ?: throw IllegalStateException("Medicine unavailable")
                                snapshot = repository.saveMedicine(item, bytes)
                                bumpPhotoVersion(photoVersions, id)
                                acknowledge(MediaSaveResult(true, "Saved photo"))
                            } } catch (error: Exception) {
                                acknowledge(MediaSaveResult(false, error.message ?: "Could not save photo"))
                            }
                        }
                    },
                    onDismiss = { quickCaptureId = null },
                    onOpenMedicine = {
                        quickCaptureId = null
                        push(Destination.Detail(id))
                    },
                )
            }
        }

        if (current != null) actionsFor?.let { id ->
            val item = current.items.firstOrNull { it.id == id }
            if (item == null) actionsFor = null
            else QuickActionsSheet(item, item.displayCurrency ?: current.currency, current.showCosts, onDismiss = { actionsFor = null },
                onEdit = { if (allManual) ListMedicineRef.decode(id).let { openIn(it.listKey, Destination.Editor(it.medicineId, null)) } else push(Destination.Editor(id, null)) },
                onCapture = { if (allManual) ListMedicineRef.decode(id).let { openIn(it.listKey, Destination.Detail(it.medicineId)); quickCaptureId = it.medicineId } else quickCaptureId = id },
                onSavePrice = if (item.imported) null else { price -> savePrice(id, price) },
                onStock = if (item.imported) null else { count -> setStock(id, count) },
                onTransfer = if (allManual) null else { { startTransfer(item) } }, onSelect = if (allManual) null else { { home.selected = setOf(id) } }, onTrash = if (allManual) null else { { moveToTrash(item) } })
        }
        if (scanning && current != null) MedicineCameraScreen(
            title = "Find or add a medicine", existingCodes = emptySet(),
            onCode = { code, acknowledge ->
                val owner = current.items.firstOrNull { item -> item.codes.any { it.value == code.value } }
                acknowledge(MediaSaveResult(true, owner?.name ?: "New package"))
                scanning = false; home.searching = false
                if (owner != null) openMedicine(owner.id) else newMedicine(home.category, code = code)
            },
            onPhoto = { bytes, acknowledge ->
                scope.launch {
                    if (allManual) { acknowledge(MediaSaveResult(false, "Choose one list first, then photograph the package.")); return@launch }
                    val media = MedicineMedia()
                    try {
                        media.acceptPhoto(context, bytes); acknowledge(MediaSaveResult(true, "Photo ready"))
                        scanning = false; home.searching = false
                        mediaDrafts[push(Destination.Editor(null, home.category)).id] = media
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { media.discard(); throw cancelled }
                    catch (error: Exception) { media.discard(); acknowledge(MediaSaveResult(false, error.message ?: "This photo could not be used.")) }
                }
            },
            onDismiss = { scanning = false },
        )
        arrivedPhotos?.let { uris ->
            val open = photoHomes(purchases.active)
            ChoiceSheet(if (uris.size == 1) "Where does this photo go?" else "Where do these ${uris.size} photos go?",
                listOf(PeekChoice(AppSymbol.ADD, "A new purchase list") { createPurchase(uris) }) + open.map { list ->
                    PeekChoice(AppSymbol.RECEIPT, list.name, if (list.lines.isEmpty()) "${counted(list.photos.size, "photo", "photos")}, no items yet" else "${counted(list.lines.size, "item", "items")}, no photo yet") { purchases.run({ openPurchase(list.id) }) { purchases.store.addPhotos(list.id, uris) } }
                }) { arrivedPhotos = null }
        }

        movingMedicine?.let { item ->
            mainSnapshot?.let { main ->
                MoveToMainSheet(item, main, importedLists.filter { it.id != selectedListId }, busy, onDismiss = { movingMedicine = null },
                    onTransfer = { destinationId, removeSource, name, price, category, mergeId ->
                        val destinationRepository = repositoryFor(destinationId)
                        val newId = "manual-${UUID.randomUUID()}"
                        val from = ListMedicineRef(selectedListId ?: MAIN_LIST_KEY, item.id).encode(); val to = ListMedicineRef(destinationId ?: MAIN_LIST_KEY, mergeId ?: newId).encode()
                        runOperation(successMessage = if (mergeId != null) "Medication merged" else if (removeSource) "Medication moved" else "Medication copied", onSuccess = {
                            movingMedicine = null
                            if (removeSource) removeMedicineDestinations(item.id)
                            if (mergeId != null) bumpPhotoVersion(photoVersions, mergeId)
                        }) { repository.transferMedication(item.id, destinationRepository, removeSource, name, price, category, mergeId, priceSpecified = true, newId = newId)
                            .also { if (removeSource) purchases.attempt { purchases.store.followMedicines(mapOf(from to to)) } } }
                    }, mainAvailable = selectedListId != null, mainName = mainName,
                    loadDestination = { repositoryFor(it).loadSnapshot() })
            }
        }

        if (creatingList || namingList != null) {
            PocketDialog(onDismissRequest = { if (!busy) { creatingList = false; namingList = null } },
                title = { Text(if (creatingList) "New manual list" else "Rename list") },
                text = { OutlinedTextField(listNameDraft, { listNameDraft = it.take(100) }, label = { Text("List name") }, singleLine = true) },
                dismissButton = { TextButton(enabled = !busy, onClick = { creatingList = false; namingList = null }) { Text("Cancel") } },
                confirmButton = { TextButton(enabled = !busy && listNameDraft.isNotBlank(), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            if (creatingList) {
                                val list = listStore.createManual(listNameDraft)
                                reloadLists(); creatingList = false; busy = false; selectList(list.id)
                            } else {
                                val list = requireNotNull(namingList)
                                if (list.id == null) { mainName = listNameDraft.trim(); namingPrefs.edit().putString("main", mainName).apply() }
                                else { listStore.rename(requireNotNull(list.id), listNameDraft); reloadLists() }
                                namingList = null
                            }
                        } catch (error: Exception) { errorMessage = error.message }
                        finally { busy = false }
                    }
                }) { Text(if (creatingList) "Create" else "Save") } })
        }
        if (addToList != null || settingsListPicker) {
            PocketDialog(onDismissRequest = { addToList = null; pendingCode = null; settingsListPicker = false },
                title = { Text(if (settingsListPicker) "List settings" else "Add medication to") },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    allLists.filter { settingsListPicker || !it.imported }.forEach { list ->
                        ActionRow(AppSymbol.NOTES, list.name) {
                            val request = addToList
                            if (settingsListPicker || request == null) { settingsListPicker = false; openIn(list.key, Destination.Settings) }
                            else {
                                // A category belongs to its list; the combined view prefixes it with that list.
                                val prefix = "${list.key}::"
                                addToList = null
                                openIn(list.key, request.copy(category = request.category?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)))
                                pendingCode?.let { code -> mediaDrafts[backStack.last().id] = MedicineMedia(listOf(code)) }
                                pendingCode = null
                            }
                        }
                    }
                } }, confirmButton = { TextButton(onClick = { addToList = null; pendingCode = null; settingsListPicker = false }) { Text("Cancel") } })
        }

        if (busy) {
            LinearProgressIndicator(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            // Clear of the dock with its categories, and of a screen's own main button.
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (backStack.last().destination == Destination.Home && home.selected == null) 136.dp else 80.dp),
        )
    }

    }

    purchases.error?.let { message ->
        PocketDialog(onDismissRequest = { purchases.error = null }, title = { Text("Purchases") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { purchases.error = null }) { Text("OK") } })
    }
    errorMessage?.let { message ->
        val initialLoadFailed = snapshot == null
        PocketDialog(
            onDismissRequest = {
                if (!initialLoadFailed) errorMessage = null
            },
            title = { Text("Pharmacy Pocket") },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        errorMessage = null
                        if (initialLoadFailed) loadAttempt += 1
                    },
                ) {
                    Text(if (initialLoadFailed) "Retry" else "OK")
                }
            },
        )
    }
    }
}

private fun counted(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"

/** Purchases a photo may belong to: those waiting for their items, and those that were pasted first. */
private fun photoHomes(purchases: List<PurchaseList>): List<PurchaseList> {
    val lately = System.currentTimeMillis() - 14 * 24 * 60 * 60 * 1000L
    return purchases.filter { it.lines.isEmpty() || it.photos.isEmpty() && it.createdAt > lately }.sortedByDescending { it.createdAt }.take(5)
}

/** What needs doing in the open list, in the order it costs money. Nothing to do, no rows. */
private fun attentionRows(snapshot: AppSnapshot?, imported: Boolean, onMedicines: (Attention) -> Unit): List<PeekChoice> = buildList {
    if (snapshot == null || imported) return@buildList
    val expiring = snapshot.items.count(Attention.EXPIRING::matches)
    if (expiring > 0) add(PeekChoice(AppSymbol.CALENDAR, counted(expiring, "medicine expiring", "medicines expiring"), "Within $EXPIRY_SOON_MONTHS months, or already past") { onMedicines(Attention.EXPIRING) })
    val unpriced = snapshot.items.count(Attention.NO_PRICE::matches)
    val gone = snapshot.items.count(Attention.OUT_OF_STOCK::matches)
    if (gone > 0) add(PeekChoice(AppSymbol.BOX, "$gone out of stock") { onMedicines(Attention.OUT_OF_STOCK) })
    if (unpriced > 0) add(PeekChoice(AppSymbol.EDIT, "$unpriced without a selling price") { onMedicines(Attention.NO_PRICE) })
}

/** What the other lists have for the same words, a few from each. */
private suspend fun searchLists(query: String, lists: List<Triple<MedicationList, String, List<MedicineSearchEntry>>>): List<Elsewhere> = withContext(Dispatchers.Default) {
    lists.flatMap { (list, currency, index) -> filterSortedMedicines(index, MedicineFilters(), query).take(6).map { Elsewhere(list, it, currency) } }.take(24)
}
