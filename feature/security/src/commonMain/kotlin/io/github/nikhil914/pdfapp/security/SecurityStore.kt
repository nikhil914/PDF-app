package io.github.nikhil914.pdfapp.security

import io.github.nikhil914.pdfapp.domain.CoordinateMapper
import io.github.nikhil914.pdfapp.domain.DocumentForm
import io.github.nikhil914.pdfapp.domain.DocumentProperties
import io.github.nikhil914.pdfapp.domain.FieldProblem
import io.github.nikhil914.pdfapp.domain.FormDraft
import io.github.nikhil914.pdfapp.domain.FormField
import io.github.nikhil914.pdfapp.domain.ProtectionSettings
import io.github.nikhil914.pdfapp.domain.RedactionArea
import io.github.nikhil914.pdfapp.domain.RedactionLeftover
import io.github.nikhil914.pdfapp.domain.SignatureArt
import io.github.nikhil914.pdfapp.domain.SignaturePlacement
import io.github.nikhil914.pdfapp.domain.ViewPoint
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.EditorState
import io.github.nikhil914.pdfapp.engine.DocumentFile
import io.github.nikhil914.pdfapp.engine.IdentityException
import io.github.nikhil914.pdfapp.engine.PdfEditException
import io.github.nikhil914.pdfapp.engine.PdfOpenException
import io.github.nikhil914.pdfapp.engine.PdfSecurity
import io.github.nikhil914.pdfapp.engine.PdfSecurityException
import io.github.nikhil914.pdfapp.engine.PdfSecurityException.Reason
import io.github.nikhil914.pdfapp.engine.SigningIdentity
import io.github.nikhil914.pdfapp.engine.SigningIdentityReader
import io.github.nikhil914.pdfapp.engine.SigningRequest
import io.github.nikhil914.pdfapp.security.resources.Res
import io.github.nikhil914.pdfapp.security.resources.told_letters_missing
import io.github.nikhil914.pdfapp.security.resources.told_not_remembered
import io.github.nikhil914.pdfapp.security.resources.told_value_not_stored
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.StringResource

/** What the forms, signatures and redaction of every document share. */
class SecurityTools(
    private val security: PdfSecurity,
    /** Null where certificate files cannot be read, which leaves signing with one out. */
    private val identities: SigningIdentityReader?,
    private val book: SignatureBook,
) {
    fun storeFor(editor: DocumentEditor, scope: CoroutineScope) = SecurityStore(editor, security, identities, book, scope)
}

/**
 * Forms, signatures, passwords and redaction of one open document. Every change goes through
 * [editor], so it is undone and saved with all others. [scope] must run on the UI thread.
 */
class SecurityStore(
    private val editor: DocumentEditor,
    private val security: PdfSecurity,
    private val identities: SigningIdentityReader?,
    val book: SignatureBook,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(SecurityState())
    private val changing = Mutex()
    private val storing = Mutex()
    private var pause: Job? = null
    private var file: DocumentFile? = null

    val state: StateFlow<SecurityState> = mutableState.asStateFlow()

    val signsWithCertificates: Boolean get() = identities != null

    init {
        scope.launch {
            book.load()
            val versions = editor.state.distinctUntilChanged { old, new -> old.file === new.file }
            val trusted = book.data.map { it.trusted }.distinctUntilChanged()
            combine(versions, trusted, ::Pair).collectLatest { (version, trusted) ->
                if (version.file !== file) load(version)
                val reports = if (state.value.details?.signatures == 0) null else readable { security.verify(version.file, trusted) }
                mutableState.update { it.copy(reports = reports.orEmpty()) }
            }
        }
    }

    private suspend fun load(version: EditorState) {
        val details = readable { security.inspect(version.file) }
        val form = readable { security.form(version.file) }
        file = version.file
        mutableState.update { state ->
            val placement = state.placing?.placement
            state.copy(
                details = details,
                form = form ?: DocumentForm(emptyList()),
                areas = state.areas.mapNotNull { area -> version.follow(area.page)?.let { area.copy(page = it) } },
                placing = state.placing?.copy(
                    placement = placement?.let { old -> version.follow(old.page)?.let { old.copy(page = it) } },
                ),
            )
        }
    }

    private fun EditorState.follow(page: Int): Int? = if (shift == null) page else shift!!.follow(page)

    /** Null for a document that opens for viewing but is too unusual to change. */
    private suspend fun <T> readable(block: suspend () -> T): T? = try {
        block()
    } catch (_: PdfOpenException) {
        null
    } catch (_: PdfSecurityException) {
        null
    }

    fun show(dialog: SecurityDialog?) = mutableState.update { it.copy(dialog = dialog, signing = null) }

    fun dismissMessage() = mutableState.update { it.copy(sentence = null, message = null) }

    /** Tells the user [sentence] with [detail] in its gap, if it has one. */
    internal fun tell(sentence: StringResource, detail: String = "") =
        mutableState.update { it.copy(sentence = sentence, message = detail) }

    /** For words that come ready to show. */
    private fun tell(message: String) = mutableState.update { it.copy(sentence = null, message = message) }

    // Forms

    fun setField(field: FormField, values: List<String>) {
        if (!state.value.canFill || !field.fillable) return
        mutableState.update { state ->
            // The field on screen may be older than the one in the file.
            val current = state.form.fields.find { it.name == field.name } ?: return@update state
            state.copy(draft = state.draft.with(current, values))
        }
        pause?.cancel()
        pause = scope.launch {
            delay(PAUSE)
            // Not part of the pause: the next key press must not stop a change half way.
            scope.launch { storeForm() }
        }
    }

    /**
     * Writes typed values into the document now. To be called before it is saved, closed or undone.
     * Values that do not fit their field stay on screen and the user is told.
     */
    suspend fun flush() {
        pause?.cancel()
        storeForm()
        val left = state.value.let { state -> state.form.fields.filter { state.problemOf(it) != null } }
        if (left.isNotEmpty()) tell(Res.string.told_value_not_stored, left.joinToString { it.label })
    }

    private suspend fun storeForm() = storing.withLock {
        val draft = state.value.draft
        val ready = draft.changes.filter { (name, values) ->
            val field = state.value.form.fields.find { it.name == name } ?: return@filter false
            field.problemWith(values).let { it == null || it == FieldProblem.Missing }
        }
        if (ready.isEmpty()) return@withLock
        var unsupported = emptyList<String>()
        val done = change("Fill form") { file ->
            val filled = security.fill(file, ready)
            unsupported = filled.unsupported
            filled.bytes
        }
        if (!done) return@withLock
        mutableState.update { state ->
            val fields = state.form.fields.map { field -> ready[field.name]?.let { field.copy(values = it) } ?: field }
            val rest = state.draft.changes.filter { (name, values) -> ready[name] != values }
            state.copy(form = state.form.copy(fields = fields), draft = FormDraft(rest))
        }
        if (unsupported.isNotEmpty()) tell(Res.string.told_letters_missing, unsupported.joinToString())
    }

    fun resetForm() {
        mutableState.update { it.copy(draft = FormDraft()) }
        perform("Reset form") { security.reset(it) }
    }

    fun flattenForm() = perform("Flatten form") { security.flatten(it) }

    // Signatures

    /** Goes on to choose what a signature made with [signing] looks like. */
    fun chooseLook(signing: SigningDetails) =
        mutableState.update { it.copy(dialog = SecurityDialog.Signatures, signing = signing) }

    fun startPlacing(art: SignatureArt) = mutableState.update {
        it.copy(placing = Placing(art, it.signing), signing = null, redacting = false, areas = emptyList(), dialog = null, signed = null)
    }

    fun place(placement: SignaturePlacement) =
        mutableState.update { it.copy(placing = it.placing?.copy(placement = placement)) }

    /**
     * Puts the signature with its middle at [at] on [page], in pixels of a page of [width] by [height].
     * One that lies on a page already keeps its size.
     */
    fun placeAt(page: Int, at: ViewPoint, width: Float, height: Float, mapper: CoordinateMapper) {
        val placing = state.value.placing ?: return
        val placed = placing.placement?.let { mapper.toView(it.rect) }
        val spot = placed?.movedBy(at.x - (placed.left + placed.right) / 2, at.y - (placed.top + placed.bottom) / 2, width, height)
            ?: signatureSpot(at, placing.art.aspectRatio, width, height)
        place(SignaturePlacement(page, mapper.toPdf(spot)))
    }

    fun cancelPlacing() = mutableState.update { it.copy(placing = null) }

    fun finishPlacing() {
        val placing = state.value.placing ?: return
        val placement = placing.placement ?: return
        scope.launch {
            val signing = placing.signing
            val done = if (signing == null) {
                apply("Add signature") { security.placeSignature(it, placement, placing.art) }
            } else {
                apply("Sign document") { security.sign(it, signing.request(placement, placing.art)) }
            }
            if (!done) return@launch
            cancelPlacing()
            tellSigned(if (signing == null) Signed.Picture else Signed.Certificate)
        }
    }

    /** Signs with nothing to see on the page. */
    fun signInvisibly(signing: SigningDetails) {
        scope.launch { if (apply("Sign document") { security.sign(it, signing.request()) }) tellSigned(Signed.Certificate) }
    }

    private fun tellSigned(signed: Signed) = mutableState.update { it.copy(signed = signed) }

    fun dismissSigned() = mutableState.update { it.copy(signed = null) }

    private fun SigningDetails.request(placement: SignaturePlacement? = null, art: SignatureArt? = null) =
        SigningRequest(identity, placement, art, reason, location)

    /** Throws [IdentityException] when the file or password is not right. */
    suspend fun openIdentity(bytes: ByteArray, password: String): SigningIdentity =
        checkNotNull(identities) { "no certificates here" }.read(bytes, password)

    fun keepSignature(art: SignatureArt) = remember { book.add(art) }

    fun forgetSignature(id: Long) = remember { book.remove(id) }

    fun trust(certificate: ByteArray) = remember { book.trust(certificate) }

    fun distrust(certificate: ByteArray) = remember { book.distrust(certificate) }

    private fun remember(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                tell(Res.string.told_not_remembered, "${failure.message}")
            }
        }
    }

    // Protection

    fun protect(settings: ProtectionSettings) {
        if (settings.problem != null) return
        // Undo would keep the readable version around, and so would the draft.
        perform("Set passwords", settings.fullAccessPassword, clearsHistory = true) { security.protect(it, settings) }
    }

    fun removeProtection() = perform("Remove passwords", password = null) { security.removeProtection(it) }

    fun setProperties(properties: DocumentProperties) = perform("Change properties") { security.setProperties(it, properties) }

    fun removeHiddenData() = perform("Remove hidden data", clearsHistory = true) { security.removeHiddenData(it) }

    // Redaction

    fun startRedacting() = mutableState.update { it.copy(redacting = true, placing = null, dialog = null) }

    fun stopRedacting() = mutableState.update { it.copy(redacting = false, areas = emptyList(), dialog = null) }

    fun mark(areas: List<RedactionArea>) = mutableState.update { it.copy(redacting = true, areas = (it.areas + areas).distinct()) }

    fun unmark(area: RedactionArea) = mutableState.update { it.copy(areas = it.areas - area) }

    fun clearMarks() = mutableState.update { it.copy(areas = emptyList()) }

    /** Removes everything under the marked areas for good, from the history too. */
    fun redact() {
        val areas = state.value.areas
        if (areas.isEmpty()) return
        scope.launch {
            var leftovers = emptyList<RedactionLeftover>()
            val done = apply("Redact", clearsHistory = true) { file ->
                val redacted = security.redact(file, areas)
                leftovers = redacted.leftovers
                redacted.bytes
            }
            if (!done) return@launch
            mutableState.update {
                it.copy(
                    redacting = false,
                    areas = emptyList(),
                    leftovers = leftovers,
                    dialog = if (leftovers.isEmpty()) null else SecurityDialog.Leftovers,
                )
            }
        }
    }

    private fun perform(
        label: String,
        password: String? = KEEP,
        clearsHistory: Boolean = false,
        block: suspend (DocumentFile) -> ByteArray,
    ) {
        scope.launch { apply(label, password, clearsHistory, block) }
    }

    private suspend fun apply(
        label: String,
        password: String? = KEEP,
        clearsHistory: Boolean = false,
        block: suspend (DocumentFile) -> ByteArray,
    ): Boolean {
        mutableState.update { it.copy(dialog = null, working = true) }
        return try {
            flush()
            change(label, password, clearsHistory, block)
        } finally {
            mutableState.update { it.copy(working = false) }
        }
    }

    /** True when the document was changed; otherwise the user has been told why not. */
    private suspend fun change(
        label: String,
        password: String? = KEEP,
        clearsHistory: Boolean = false,
        block: suspend (DocumentFile) -> ByteArray,
    ): Boolean = changing.withLock {
        try {
            editor.state.first { it.ready }
            editor.replace(label, clearsHistory = clearsHistory) { file ->
                DocumentFile(block(file), if (password === KEEP) file.password else password)
            }
            true
        } catch (failure: PdfSecurityException) {
            tell(failure.reason.explanation)
            false
        } catch (failure: PdfEditException) {
            tell(failure.message.orEmpty())
            false
        } catch (_: PdfOpenException) {
            tell(Reason.Failed.explanation)
            false
        }
    }

    private companion object {
        const val PAUSE = 1_000L

        /** Stands for the password the document already has; compared by identity. */
        val KEEP = charArrayOf('=').concatToString()
    }
}
