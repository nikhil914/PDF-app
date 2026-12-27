package io.github.nikhil914.pdfapp.library

import androidx.compose.ui.graphics.vector.ImageVector
import io.github.nikhil914.pdfapp.designsystem.AppIcons
import io.github.nikhil914.pdfapp.designsystem.ToolFamily
import io.github.nikhil914.pdfapp.library.resources.Res
import io.github.nikhil914.pdfapp.library.resources.tool_combine
import io.github.nikhil914.pdfapp.library.resources.tool_organize
import io.github.nikhil914.pdfapp.library.resources.tool_pictures
import io.github.nikhil914.pdfapp.library.resources.tool_protect
import io.github.nikhil914.pdfapp.library.resources.tool_scan
import io.github.nikhil914.pdfapp.library.resources.tool_shrink
import io.github.nikhil914.pdfapp.library.resources.tool_sign
import org.jetbrains.compose.resources.StringResource

/** What can be started from the start page. The user chooses the files after the tool. */
enum class HomeTool(internal val label: StringResource, internal val icon: ImageVector, internal val family: ToolFamily) {
    Scan(Res.string.tool_scan, AppIcons.Scan, ToolFamily.Organize),
    Sign(Res.string.tool_sign, AppIcons.Sign, ToolFamily.Sign),
    Combine(Res.string.tool_combine, AppIcons.Combine, ToolFamily.Organize),
    Pictures(Res.string.tool_pictures, AppIcons.Pictures, ToolFamily.Organize),
    Organize(Res.string.tool_organize, AppIcons.Organize, ToolFamily.Organize),
    Shrink(Res.string.tool_shrink, AppIcons.Shrink, ToolFamily.Organize),
    Protect(Res.string.tool_protect, AppIcons.Protect, ToolFamily.Protect),
}
