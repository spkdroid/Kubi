package kubi.ide

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kubi.codegen.KotlinGenerator
import kubi.codegen.KotlinSource
import kubi.framework.Analysis
import kubi.framework.Analyzer
import kubi.framework.Block
import kubi.framework.BlockContext
import kubi.framework.BlockId
import kubi.framework.BlockRegistry
import kubi.framework.CoreBlocks
import kubi.framework.EditCommand
import kubi.framework.EditResult
import kubi.framework.EditorSession
import kubi.framework.FunctionBlock
import kubi.framework.KubiDocument
import kubi.framework.ParameterBlock
import kubi.framework.Place
import kubi.framework.PlacementResult
import kubi.framework.PlacementRules
import kubi.framework.ProgramBlock
import kubi.framework.PropertyKind
import kubi.framework.RegionContent
import kubi.framework.StatementBlock
import kubi.framework.ValueBlock
import kubi.framework.ViewState
import kubi.framework.duplicate
import kubi.language.Diagnostic
import kubi.language.Severity
import kubi.project.AutosaveEntry
import kubi.project.AutosaveStore
import kubi.project.KubiProject
import kubi.project.ProjectException
import kubi.project.ProjectFiles
import kubi.tooling.ApplicationBuildException
import kubi.tooling.ApplicationBuilder
import kubi.tooling.ConsoleSnapshot
import kubi.tooling.ProjectExporter
import kubi.tooling.RunController
import kubi.tooling.RunState
import java.io.IOException
import java.nio.file.Path
import java.util.UUID
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** Asks the user where files should go. Null means the user cancelled. */
interface FileChooser {
    fun chooseProjectToOpen(): Path?
    fun chooseProjectToSave(suggestedName: String): Path?
    fun chooseExportFolder(): Path?
}

enum class BottomTab { OUTPUT, BUILD, PROBLEMS }

/** A short message about what just happened. */
data class Notice(val text: String, val detail: String? = null, val isProblem: Boolean = false)

/** A request to scroll a block into view. [sequence] makes repeated requests distinct. */
data class Reveal(val block: BlockId, val sequence: Int)

/** What is being dragged. */
sealed interface DragPayload {
    data class NewBlock(val kind: String) : DragPayload

    data class ExistingBlock(val id: BlockId) : DragPayload
}

/**
 * Everything the window shows and every action the user can take. It holds no
 * layout, so the workflows can be exercised without drawing anything.
 */
class IdeState(
    private val runner: RunController,
    private val chooser: FileChooser,
    val registry: BlockRegistry = BlockRegistry(CoreBlocks.library),
    private val files: ProjectFiles = ProjectFiles(),
    private val exporter: ProjectExporter = ProjectExporter(
        runtimeLibraries = runner.buildService.toolchain.runtimeLibraries,
    ),
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val autosaves: AutosaveStore? = null,
    private val applicationBuilder: ApplicationBuilder = ApplicationBuilder(runner.buildService.toolchain),
    private val nativePackager: kubi.tooling.NativePackager = kubi.tooling.NativePackager(runner.buildService.toolchain),
) {
    private val analyzer = Analyzer(registry)
    private val rules = PlacementRules(registry)
    private var session = EditorSession(emptyDocument(), registry)

    var clipboard by mutableStateOf<List<Block>>(emptyList())
        private set

    var buildingApplication by mutableStateOf(false)
        private set

    var buildingNativeApp by mutableStateOf(false)
        private set

    var recoverable by mutableStateOf<AutosaveEntry?>(null)
        private set

    var document by mutableStateOf(session.document)
        private set
    var view by mutableStateOf(ViewState())
        private set
    private var savedDocument by mutableStateOf(session.document)
    private var savedCollapsed by mutableStateOf(emptySet<BlockId>())
    var filePath by mutableStateOf<Path?>(null)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** The primary selected block, whose details the Inspector shows. */
    var selectedBlock by mutableStateOf<BlockId?>(null)
        private set

    /** All selected blocks. Equal to `setOf(selectedBlock)` unless multi-selecting. */
    var selectedBlocks by mutableStateOf<Set<BlockId>>(emptySet())
        private set

    private var selectionAnchor: BlockId? = null

    /** Tracked from the window's preview key handler so clicks can multi-select. */
    var ctrlPressed by mutableStateOf(false)

    var shiftPressed by mutableStateOf(false)

    /** The empty spot the next block from the palette will go into. */
    var selectedPlace by mutableStateOf<Place?>(null)
        private set
    private var placeChosenByUser = false

    var notice by mutableStateOf<Notice?>(null)
        private set
    var bottomTab by mutableStateOf(BottomTab.OUTPUT)
    var reveal by mutableStateOf<Reveal?>(null)
        private set

    private var typingField: Any? = null

    /** True while a text field has the keyboard, so that Delete edits text rather than blocks. */
    val isTyping: Boolean get() = typingField != null

    /** An action waiting for the user to decide what to do with unsaved changes. */
    var pendingAction by mutableStateOf<(() -> Unit)?>(null)
        private set

    var runState by mutableStateOf<RunState>(RunState.Idle)
        private set
    var programOutput by mutableStateOf(ConsoleSnapshot("", false))
        private set
    var buildOutput by mutableStateOf(ConsoleSnapshot("", false))
        private set
    private var runningCode by mutableStateOf<String?>(null)
    private var programVersion = -1L
    private var buildVersion = -1L

    val analysis: Analysis by derivedStateOf { analyzer.analyze(document) }
    val generated: KotlinSource by derivedStateOf { KotlinGenerator.generate(analysis.program) }
    val blockContext: BlockContext by derivedStateOf { BlockContext(document, registry, analysis.symbols) }

    val isModified: Boolean get() = document != savedDocument || view.collapsed != savedCollapsed
    val windowTitle: String get() = "${if (isModified) "• " else ""}${document.name} — Kubi"

    /** True when the program being run is older than the one on screen. */
    val editedSinceRun: Boolean get() = runState.isActive && runningCode != generated.code

    fun problemsFor(id: BlockId): List<Diagnostic> = analysis.diagnostics.filter { it.source == id }

    fun inputsFor(block: Block) = registry.find(block.kind)?.inputsIn(block, blockContext).orEmpty()

    fun choicesFor(block: Block, property: kubi.framework.PropertySpec) =
        registry.find(block.kind)?.choicesFor(block, property, blockContext)

    // ---- Selection -----------------------------------------------------------

    fun select(id: BlockId, toggle: Boolean = false, range: Boolean = false) {
        session.endMerge()
        selectedPlace = null
        placeChosenByUser = false
        val anchor = selectionAnchor
        val anchorPlace = anchor?.let { document.placeOf(it) } as? Place.Sequence
        val targetPlace = document.placeOf(id) as? Place.Sequence
        when {
            range && anchor != null && anchorPlace != null && targetPlace != null &&
                anchorPlace.parent == targetPlace.parent && anchorPlace.region == targetPlace.region -> {
                val siblings = document.find(targetPlace.parent)?.regions?.get(targetPlace.region).orEmpty()
                val from = minOf(anchorPlace.index, targetPlace.index)
                val to = maxOf(anchorPlace.index, targetPlace.index)
                selectedBlocks = siblings.subList(from, to + 1).map { it.id }.toSet()
                selectedBlock = id
            }
            toggle -> {
                val updated = if (id in selectedBlocks) selectedBlocks - id else selectedBlocks + id
                selectedBlocks = updated
                selectedBlock = if (id in updated) id else updated.lastOrNull()
                if (id in updated) selectionAnchor = id
            }
            else -> {
                selectedBlock = id
                selectedBlocks = setOf(id)
                selectionAnchor = id
            }
        }
    }

    fun selectPlace(place: Place) {
        session.endMerge()
        selectedBlock = null
        selectedBlocks = emptySet()
        selectionAnchor = null
        selectedPlace = place
        placeChosenByUser = true
        notice = null
    }

    fun clearSelection() {
        session.endMerge()
        selectedBlock = null
        selectedBlocks = emptySet()
        selectionAnchor = null
        selectedPlace = null
        placeChosenByUser = false
        notice = null
    }

    fun dismissNotice() {
        notice = null
    }

    /** Selects a block, opening anything that hides it and scrolling to it. */
    fun focusBlock(id: BlockId) {
        if (document.find(id) == null) return
        val hidden = document.ancestorsOf(id).toSet()
        view = view.copy(collapsed = view.collapsed - hidden)
        select(id)
        reveal = Reveal(id, (reveal?.sequence ?: 0) + 1)
    }

    // ---- Editing -------------------------------------------------------------

    /** Whether the block in [payload] may go to [place]. */
    fun placement(payload: DragPayload, place: Place): PlacementResult {
        val block = when (payload) {
            is DragPayload.NewBlock -> registry.newBlock(payload.kind, BlockId("preview"))
            is DragPayload.ExistingBlock ->
                document.find(payload.id) ?: return PlacementResult.Rejected("That block is gone.", "")
        }
        return rules.check(document, block, place)
    }

    /** Adds a block picked from the palette at the most sensible spot. */
    fun chooseFromPalette(kind: String) {
        val raw = registry.newBlock(kind, BlockId(newId()))
        val selected = selectedPlace
        val place = when {
            selected != null && (placeChosenByUser || rules.check(document, raw, selected) is PlacementResult.Allowed) ->
                selected
            // If nowhere else will do, try the highlighted spot so that the reason is explained.
            else -> suggestPlace(raw) ?: selected
        }
        if (place == null) {
            val label = registry.find(kind)?.label
            notice = Notice("First click an empty slot, then pick $label. You can also drag it there.", isProblem = true)
            return
        }
        insert(withDefaultReferences(raw, place), place)
    }

    fun drop(payload: DragPayload, place: Place) {
        when (payload) {
            is DragPayload.NewBlock -> {
                val raw = registry.newBlock(payload.kind, BlockId(newId()))
                insert(withDefaultReferences(raw, place), place)
            }
            is DragPayload.ExistingBlock -> if (perform(EditCommand.Move(payload.id, place))) select(payload.id)
        }
    }

    fun delete(id: BlockId? = null) {
        if (id != null) {
            perform(EditCommand.Delete(id))
            return
        }
        val targets = topLevelSelection()
        if (targets.isEmpty()) return
        val command = if (targets.size == 1) EditCommand.Delete(targets.single().id)
            else EditCommand.Batch(targets.map { EditCommand.Delete(it.id) })
        if (perform(command)) clearSelection()
    }

    // ---- Clipboard -----------------------------------------------------------

    val canCopy: Boolean get() = topLevelSelection().isNotEmpty()
    val canPaste: Boolean get() = clipboard.isNotEmpty()

    fun copy() {
        if (selectedBlocks.size == 1 && selectedBlock == document.program.id) {
            notice = Notice("Select a block inside the program to copy.", isProblem = true)
            return
        }
        val targets = topLevelSelection()
        if (targets.isEmpty()) return
        clipboard = targets
        notice = Notice(
            if (targets.size == 1) "Copied ${registry.find(targets.single().kind)?.label ?: "block"}."
            else "Copied ${targets.size} blocks.",
        )
    }

    fun cut() {
        if (selectedBlocks.size == 1 && selectedBlock == document.program.id) {
            notice = Notice("The Program block can't be cut.", isProblem = true)
            return
        }
        val targets = topLevelSelection()
        if (targets.isEmpty()) return
        val command = if (targets.size == 1) EditCommand.Delete(targets.single().id)
            else EditCommand.Batch(targets.map { EditCommand.Delete(it.id) })
        if (perform(command)) {
            clipboard = targets
            clearSelection()
        }
    }

    fun paste() {
        if (clipboard.isEmpty()) return
        if (clipboard.size == 1) {
            val copy = clipboard.single().duplicate(registry, newId)
            val place = selectedPlace?.takeIf { rules.check(document, copy, it) is PlacementResult.Allowed }
                ?: suggestPlace(copy)
            if (place == null) {
                notice = Notice("Click a spot where ${registry.find(copy.kind)?.label ?: "this block"} can go first.", isProblem = true)
                return
            }
            insert(copy, place)
            return
        }
        val copies = clipboard.map { it.duplicate(registry, newId) }
        val anchor = (selectedPlace as? Place.Sequence)
            ?: (selectedBlock?.let { document.placeOf(it) } as? Place.Sequence)?.let { it.copy(index = it.index + 1) }
        val target = anchor?.takeIf { isStatementRegion(it) }
            ?: Place.Sequence(document.program.id, ProgramBlock.BODY, document.program.regions[ProgramBlock.BODY].orEmpty().size)
        val commands = copies.mapIndexed { offset, block ->
            EditCommand.Insert(block, target.copy(index = target.index + offset))
        }
        if (perform(EditCommand.Batch(commands))) {
            selectedBlocks = copies.map { it.id }.toSet()
            selectedBlock = copies.last().id
            selectionAnchor = copies.first().id
            selectedPlace = null
        }
    }

    /** Moves the selected statement(s) one step up (-1) or down (+1). */
    fun moveSelected(step: Int) {
        val targets = topLevelSelection()
        if (targets.isEmpty()) return
        if (targets.size == 1) {
            val from = document.placeOf(targets.single().id) as? Place.Sequence ?: return
            val size = document.find(from.parent)?.regions?.get(from.region)?.size ?: return
            // Positions are counted before the block is taken out, hence +2 to go down.
            val index = if (step < 0) from.index - 1 else from.index + 2
            if (index in 0..size) perform(EditCommand.Move(targets.single().id, from.copy(index = index)))
            return
        }
        val places = targets.map { document.placeOf(it.id) as? Place.Sequence ?: return }
        val first = places.first()
        if (places.any { it.parent != first.parent || it.region != first.region } || !isStatementRegion(first)) {
            notice = Notice("Select actions in the same list to move them together.", isProblem = true)
            return
        }
        val siblings = document.find(first.parent)?.regions?.get(first.region).orEmpty()
        val selectedIds = targets.map { it.id }.toSet()
        val indices = siblings.indices.filter { siblings[it].id in selectedIds }
        if (step < 0 && indices.first() == 0) return
        if (step > 0 && indices.last() == siblings.lastIndex) return
        val reordered = siblings.toMutableList()
        if (step < 0) {
            for (i in indices) {
                val tmp = reordered[i - 1]
                reordered[i - 1] = reordered[i]
                reordered[i] = tmp
            }
        } else {
            for (i in indices.asReversed()) {
                val tmp = reordered[i + 1]
                reordered[i + 1] = reordered[i]
                reordered[i] = tmp
            }
        }
        perform(EditCommand.Reorder(first.parent, first.region, reordered.map { it.id }))
    }

    /** Selected blocks in document order, excluding any nested inside another selected block. */
    private fun topLevelSelection(): List<Block> =
        document.program.walk()
            .filter { it.id != document.program.id && it.id in selectedBlocks }
            .filter { block -> document.ancestorsOf(block.id).none { it in selectedBlocks } }
            .toList()

    fun setProperty(id: BlockId, name: String, value: String) {
        perform(EditCommand.SetProperty(id, name, value))
    }

    fun setComment(id: BlockId, comment: String) {
        perform(EditCommand.SetComment(id, comment))
    }

    fun rename(name: String) {
        perform(EditCommand.Rename(name))
    }

    fun typingStarted(field: Any) {
        typingField = field
    }

    /** Ends the current run of typing, so the next change is its own undo step. */
    fun typingStopped(field: Any) {
        if (typingField === field) typingField = null
        session.endMerge()
    }

    fun undo() {
        if (session.undo()) afterHistory()
    }

    fun redo() {
        if (session.redo()) afterHistory()
    }

    fun toggleCollapsed(id: BlockId) {
        val collapsed = if (id in view.collapsed) view.collapsed - id else view.collapsed + id
        view = view.copy(collapsed = collapsed)
    }

    fun updateView(change: (ViewState) -> ViewState) {
        view = change(view)
    }

    private fun insert(block: Block, place: Place) {
        if (!perform(EditCommand.Insert(block, place))) return
        // Move on to the next empty slot, so a program can be built by clicking.
        selectedBlock = block.id
        selectedBlocks = setOf(block.id)
        selectionAnchor = block.id
        selectedPlace = firstEmptySlot(document.find(block.id)!!)
            ?: document.find(place.parent)?.let(::firstEmptySlot)
        placeChosenByUser = false
    }

    private fun firstEmptySlot(block: Block): Place.Input? = registry.find(block.kind)
        ?.inputsIn(block, blockContext)
        ?.firstOrNull { it.name !in block.inputs }
        ?.let { Place.Input(block.id, it.name) }

    private fun suggestPlace(block: Block): Place? {
        val selected = selectedBlock?.let(document::find)
        val after = selected?.let { document.placeOf(it.id) } as? Place.Sequence
        val function = selected?.takeIf { registry.find(it.kind) is FunctionBlock }
            ?: selected?.let { blockContext.enclosingFunction(it.id) }
        return when (registry.find(block.kind)) {
            is FunctionBlock -> Place.Sequence(
                document.program.id,
                ProgramBlock.FUNCTIONS,
                document.program.regions[ProgramBlock.FUNCTIONS].orEmpty().size,
            )
            is ParameterBlock -> {
                val target = function ?: document.program.regions[ProgramBlock.FUNCTIONS].orEmpty().firstOrNull()
                target?.let {
                    val parameters = it.regions[CoreBlocks.Function.PARAMETERS].orEmpty()
                    Place.Sequence(it.id, CoreBlocks.Function.PARAMETERS, parameters.size)
                }
            }
            is StatementBlock -> when {
                after != null && isStatementRegion(after) -> after.copy(index = after.index + 1)
                function != null -> {
                    val body = function.regions[CoreBlocks.Function.BODY].orEmpty()
                    Place.Sequence(function.id, CoreBlocks.Function.BODY, body.size)
                }
                else -> Place.Sequence(
                    document.program.id,
                    ProgramBlock.BODY,
                    document.program.regions[ProgramBlock.BODY].orEmpty().size,
                )
            }
            is ValueBlock -> sequence {
                selected?.walk()?.forEach { parent -> yieldAll(emptyInputsOf(parent)) }
                var ancestor = after?.parent?.let(document::find)
                while (ancestor != null) {
                    yieldAll(emptyInputsOf(ancestor))
                    ancestor = document.placeOf(ancestor.id)?.parent?.let(document::find)
                }
                document.program.walk().forEach { parent -> yieldAll(emptyInputsOf(parent)) }
            }.firstOrNull { rules.check(document, block, it) is PlacementResult.Allowed }
            else -> null
        }
    }

    private fun isStatementRegion(place: Place.Sequence): Boolean {
        val parent = document.find(place.parent) ?: return false
        return registry.find(parent.kind)?.regions?.firstOrNull { it.name == place.region }?.accepts ==
            RegionContent.STATEMENTS
    }

    private fun emptyInputsOf(block: Block): Sequence<Place.Input> =
        registry.find(block.kind)?.inputsIn(block, blockContext).orEmpty().asSequence()
            .filter { it.name !in block.inputs }
            .map { Place.Input(block.id, it.name) }

    private fun withDefaultReferences(block: Block, place: Place): Block {
        val definition = registry.find(block.kind) ?: return block
        var updated = block
        for (property in definition.properties) {
            if (updated.properties[property.name].orEmpty().isNotEmpty()) continue
            val choices = when (property.kind) {
                PropertyKind.VARIABLE ->
                    visibleVariablesAt(place).map { kubi.framework.PropertyChoice(it.id.value, it.name) }
                PropertyKind.FUNCTION, PropertyKind.BLOCK_REFERENCE ->
                    definition.choicesFor(updated, property, blockContext)
                else -> null
            }
            val first = choices?.firstOrNull() ?: continue
            updated = updated.copy(properties = updated.properties + (property.name to first.value))
        }
        return updated
    }

    private fun visibleVariablesAt(place: Place): List<kubi.language.ValueSymbol> = when (place) {
        is Place.Input -> analysis.symbols.visibleSymbols(place.parent)
        is Place.Sequence -> {
            val parent = document.find(place.parent)
            val siblings = parent?.regions?.get(place.region).orEmpty().take(place.index)
            val last = siblings.lastOrNull()
            when {
                last == null -> analysis.symbols.visibleSymbols(place.parent)
                last.kind == CoreBlocks.Declare.kind -> {
                    val declared = analysis.symbols.variables[last.id]
                    analysis.symbols.visibleSymbols(last.id) +
                        listOfNotNull(declared?.let { kubi.language.ValueSymbol(it.variable, it.name, it.type) })
                }
                else -> analysis.symbols.visibleSymbols(last.id)
            }
        }
    }

    private fun perform(command: EditCommand): Boolean =
        when (val result = session.execute(command)) {
            is EditResult.Applied -> {
                refreshDocument()
                notice = result.notice?.let { Notice(it) }
                true
            }
            is EditResult.Rejected -> {
                notice = Notice(result.message, result.detail, isProblem = true)
                false
            }
        }

    private fun afterHistory() {
        refreshDocument()
        notice = null
    }

    private fun refreshDocument() {
        document = session.document
        canUndo = session.canUndo
        canRedo = session.canRedo
        selectedBlocks = selectedBlocks.filter { document.find(it) != null }.toSet()
        if (selectedBlock?.let(document::find) == null) selectedBlock = selectedBlocks.lastOrNull()
        if (selectionAnchor?.let(document::find) == null) selectionAnchor = selectedBlock
        val place = selectedPlace
        if (place != null && document.find(place.parent) == null) selectedPlace = null
    }

    // ---- Projects ------------------------------------------------------------

    /** Runs [action] now, or after the user has decided about unsaved changes. */
    fun whenSafe(action: () -> Unit) {
        if (isModified) pendingAction = action else action()
    }

    fun resolvePending(save: Boolean) {
        val action = pendingAction ?: return
        // A failed or cancelled save keeps the work and abandons the action.
        if (save && !save()) {
            pendingAction = null
            return
        }
        pendingAction = null
        action()
    }

    fun cancelPending() {
        pendingAction = null
    }

    fun newProject() = whenSafe { load(KubiProject(emptyDocument()), null) }

    fun openProject() = whenSafe {
        val path = chooser.chooseProjectToOpen() ?: return@whenSafe
        open(path)
    }

    fun open(path: Path) {
        try {
            load(files.load(path), path)
        } catch (e: ProjectException) {
            notice = Notice(e.message!!, e.detail, isProblem = true)
        }
    }

    /** Saves to the current file, asking for one if there is none. Returns true once written. */
    fun save(): Boolean = writeTo(filePath ?: chooser.chooseProjectToSave(document.name))

    fun saveAs(): Boolean = writeTo(chooser.chooseProjectToSave(document.name))

    private fun writeTo(path: Path?): Boolean {
        if (path == null) return false
        return try {
            val written = KubiProject(document, view)
            files.save(path, written)
            filePath = path
            savedDocument = written.document
            savedCollapsed = written.view.collapsed
            session.endMerge()
            autosaves?.clear(document.projectId)
            if (recoverable?.projectId == document.projectId) recoverable = null
            notice = Notice("Saved.")
            true
        } catch (e: ProjectException) {
            notice = Notice(e.message!!, e.detail, isProblem = true)
            false
        }
    }

    // ---- Autosave and recovery -----------------------------------------------

    /** Writes a recovery copy when there are unsaved changes. Called periodically by the window. */
    fun autosaveNow() {
        val store = autosaves ?: return
        if (!isModified) return
        store.save(KubiProject(document, view), filePath)
    }

    /** Checks for recovery copies left by an earlier session. */
    fun checkForRecovery() {
        val store = autosaves ?: return
        recoverable = store.list().maxByOrNull { it.savedAt }
    }

    fun recoverAutosave() {
        val entry = recoverable ?: return
        val store = autosaves ?: return
        try {
            val project = store.load(entry)
            whenSafe {
                load(project, entry.originalPath)
                recoverable = null
                notice = Notice("Recovered the autosaved copy of “${project.document.name}”.")
            }
        } catch (e: ProjectException) {
            notice = Notice(e.message!!, e.detail, isProblem = true)
            recoverable = null
        }
    }

    fun discardAutosave() {
        val entry = recoverable ?: return
        autosaves?.clear(entry.projectId)
        recoverable = null
    }

    private fun load(project: KubiProject, path: Path?) {
        runner.stop()
        session = EditorSession(project.document, registry)
        view = project.view
        filePath = path
        savedDocument = project.document
        savedCollapsed = project.view.collapsed
        selectedBlock = null
        selectedBlocks = emptySet()
        selectionAnchor = null
        selectedPlace = null
        notice = null
        reveal = null
        refreshDocument()
    }

    private fun emptyDocument(): KubiDocument =
        registry.newDocument(UUID.randomUUID().toString(), "My program", BlockId("program"))

    fun export() {
        if (!analysis.canBuild || !generated.isComplete) {
            showProblems("Fix these before exporting.")
            return
        }
        val source = generated
        val name = document.name
        val parent = chooser.chooseExportFolder() ?: return
        try {
            val directory = exporter.export(source, name, parent)
            notice = Notice("Exported a Kotlin project to $directory")
        } catch (e: IOException) {
            notice = Notice("Kubi couldn't export the project.", e.toString(), isProblem = true)
        }
    }

    /** Compiles and packages a runnable JVM folder on a background thread. */
    fun buildApplication() {
        if (buildingApplication) return
        if (!analysis.canBuild || !generated.isComplete) {
            showProblems("Fix these before building an application.")
            return
        }
        val source = generated
        val name = document.name
        val parent = chooser.chooseExportFolder() ?: return
        buildingApplication = true
        thread(isDaemon = true, name = "kubi-app-build") {
            val outcome = try {
                val directory = applicationBuilder.build(source, name, parent)
                Notice("Built a runnable application in $directory. It needs Java 21 or newer to run.")
            } catch (e: ApplicationBuildException) {
                Notice("Kubi couldn't compile the application.", e.compilerOutput.ifBlank { e.message }, isProblem = true)
            } catch (e: IOException) {
                Notice("Kubi couldn't build the application.", e.toString(), isProblem = true)
            }
            SwingUtilities.invokeLater {
                buildingApplication = false
                notice = outcome
            }
        }
    }

    /** Builds a self-contained native application image with jpackage on a background thread. */
    fun buildNativeApplication() {
        if (buildingNativeApp) return
        if (!analysis.canBuild || !generated.isComplete) {
            showProblems("Fix these before building a native app.")
            return
        }
        val source = generated
        val name = document.name
        val parent = chooser.chooseExportFolder() ?: return
        buildingNativeApp = true
        thread(isDaemon = true, name = "kubi-native-build") {
            val outcome = try {
                val directory = nativePackager.build(source, name, parent)
                Notice("Built a self-contained native app in $directory. No separate Java install is needed.")
            } catch (e: kubi.tooling.NativePackagingException) {
                Notice("Kubi couldn't build the native app.", e.output.ifBlank { e.message }, isProblem = true)
            } catch (e: IOException) {
                Notice("Kubi couldn't build the native app.", e.toString(), isProblem = true)
            }
            SwingUtilities.invokeLater {
                buildingNativeApp = false
                notice = outcome
            }
        }
    }

    // ---- Running -------------------------------------------------------------

    fun run() {
        if (runState.isActive) return
        if (!analysis.canBuild || !generated.isComplete) {
            showProblems("Fix these before running.")
            return
        }
        val source = generated
        if (runner.start(source)) {
            runningCode = source.code
            bottomTab = BottomTab.OUTPUT
            view = view.copy(showConsole = true)
            notice = null
            refreshRun()
        }
    }

    fun stop() {
        runner.stop()
        refreshRun()
    }

    /** Copies the runner's progress into the window. Called regularly while the app is open. */
    fun refreshRun() {
        // The state is read first: once a run has finished, all its output is in.
        val state = runner.state.value
        if (runner.programOutput.version != programVersion) {
            programVersion = runner.programOutput.version
            programOutput = runner.programOutput.snapshot()
        }
        if (runner.buildOutput.version != buildVersion) {
            buildVersion = runner.buildOutput.version
            buildOutput = runner.buildOutput.snapshot()
        }
        if (state != runState) {
            runState = state
            onRunStateChanged(state)
        }
    }

    private fun onRunStateChanged(state: RunState) {
        when (state) {
            is RunState.BuildFailed -> {
                bottomTab = BottomTab.BUILD
                notice = Notice("Kubi couldn't build this program. The Build tab shows why.", isProblem = true)
                state.messages.firstOrNull { it.severity == Severity.ERROR }?.source?.let(::focusBlock)
            }
            is RunState.Failed -> {
                bottomTab = BottomTab.BUILD
                notice = Notice("Something went wrong inside Kubi. Your program is not at fault.", state.detail, true)
            }
            else -> Unit
        }
    }

    private fun showProblems(message: String) {
        bottomTab = BottomTab.PROBLEMS
        view = view.copy(showConsole = true)
        notice = Notice(message, isProblem = true)
        analysis.diagnostics.firstOrNull { it.severity == Severity.ERROR }?.source?.let(::focusBlock)
    }
}
