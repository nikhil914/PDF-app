package io.github.nikhil914.pdfapp.app

import io.github.nikhil914.pdfapp.data.TextStorage
import io.github.nikhil914.pdfapp.editing.DocumentEditor
import io.github.nikhil914.pdfapp.editing.tools.AnnotationTools
import io.github.nikhil914.pdfapp.editing.tools.ToolSettings
import io.github.nikhil914.pdfapp.editing.tools.toJson
import io.github.nikhil914.pdfapp.editing.tools.toolSettingsFrom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** What the annotation tools of every tab share: colours, stamps, the author's name, and whether the toolbar is out. */
class Toolbox(
    private val storage: TextStorage,
    /** Used until the user enters another name. */
    private val author: String,
    private val now: () -> Long,
    /** A moment as people here write it. */
    val formatDate: (Long) -> String,
) {
    private val mutableSettings = MutableStateFlow(ToolSettings(author = author))
    private val mutableShown = MutableStateFlow(false)

    val settings: StateFlow<ToolSettings> = mutableSettings.asStateFlow()
    val shown: StateFlow<Boolean> = mutableShown.asStateFlow()

    fun toggle() = mutableShown.update { !it }

    internal fun change(settings: ToolSettings) {
        mutableSettings.value = settings
    }

    internal suspend fun load() {
        toolSettingsFrom(storage.read())?.let { mutableSettings.value = it }
    }

    internal suspend fun save(settings: ToolSettings) = storage.write(settings.toJson())

    @OptIn(ExperimentalUuidApi::class)
    internal fun tools(editor: DocumentEditor) = AnnotationTools(
        editor = editor,
        now = now,
        newId = { Uuid.random().toString() },
        dateText = { formatDate(now()) },
        settings = settings.value,
        onSettings = { mutableSettings.value = it },
    )
}
