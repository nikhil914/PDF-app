package io.github.nikhil914.pdfapp.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.Artwork
import io.github.nikhil914.pdfapp.designsystem.Banner
import io.github.nikhil914.pdfapp.designsystem.EmptyState
import io.github.nikhil914.pdfapp.designsystem.FileCard
import io.github.nikhil914.pdfapp.designsystem.FileRow
import io.github.nikhil914.pdfapp.designsystem.FileSummary
import io.github.nikhil914.pdfapp.designsystem.IconAction
import io.github.nikhil914.pdfapp.designsystem.Illustration
import io.github.nikhil914.pdfapp.designsystem.PdfAppTheme
import io.github.nikhil914.pdfapp.designsystem.Tone
import io.github.nikhil914.pdfapp.designsystem.ToolButton
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.designsystem.ToolTile
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesignSystemTest {
    @Test
    fun componentsInLightAndDark() {
        for (dark in listOf(false, true)) {
            val scene = ImageComposeScene(1200, 1200, Density(1f)) { PdfAppTheme(dark) { Gallery() } }
            try {
                repeat(30) { scene.render(it * 16_000_000L).close() }
                val image = scene.render(1_000_000_000L)
                val folder = File("build/screenshots").apply { mkdirs() }
                val png = assertNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes
                folder.resolve("components-${if (dark) "dark" else "light"}.png").writeBytes(png)
                val corner = Bitmap.makeFromImage(image).getColor(2, 2) and 255
                assertTrue(if (dark) corner < 60 else corner > 200, "the theme did not follow the setting")
            } finally {
                scene.close()
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Gallery() = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val file = FileSummary("Lease agreement 2027.pdf", "Page 3 of 12", 0.25f, favourite = true)
        val locked = FileSummary("Payslip.pdf", "Page 1 of 2", 0.5f, locked = true)
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Good to read, easy to use", style = MaterialTheme.typography.headlineMedium)
            Text("Zażółć gęślą jaźń · Ελληνικά · Кириллица · Tiếng Việt", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolTile(AppIcons.MarkUp, "Mark up", ToolFamily.MarkUp, {}, Modifier.width(112.dp))
                ToolTile(AppIcons.Sign, "Sign", ToolFamily.Sign, {}, Modifier.width(112.dp))
                ToolTile(AppIcons.Pictures, "Pictures to PDF", ToolFamily.Organize, {}, Modifier.width(112.dp))
                ToolTile(AppIcons.Protect, "Protect", ToolFamily.Protect, {}, Modifier.width(112.dp))
                FileCard(file, {}, Modifier.width(180.dp)) { IconAction(AppIcons.More, "More", {}) }
                FileCard(locked, {}, Modifier.width(180.dp)) { IconAction(AppIcons.More, "More", {}) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(AppIcons.Contents, "Contents", {})
                ToolButton(AppIcons.MarkUp, "Mark up", {}, selected = true, family = ToolFamily.MarkUp)
                ToolButton(AppIcons.Sign, "Sign", {}, selected = true, family = ToolFamily.Sign)
                ToolButton(AppIcons.Pages, "Pages", {}, enabled = false)
                ToolButton(AppIcons.Display, "Display", {}, selected = true)
                Button({}) { Text("Open PDF") }
                OutlinedButton({}) { Text("Try the sample") }
            }
            FileRow(file, {}, Modifier.width(420.dp)) { IconAction(AppIcons.More, "More", {}) }
            Banner("This document is signed.")
            Banner("Saved. The file is 1.2 MB smaller.", tone = Tone.Success)
            Banner("Any change ends the validity of its signatures.", tone = Tone.Warning)
            Banner("The file could not be saved.", tone = Tone.Problem)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (artwork in Artwork.entries) Illustration(artwork, 120.dp)
            }
            FlowRow {
                EmptyState(AppIcons.Search, "Nothing found", "No file has this in its name.") { Button({}) { Text("Clear") } }
            }
        }
    }
}
