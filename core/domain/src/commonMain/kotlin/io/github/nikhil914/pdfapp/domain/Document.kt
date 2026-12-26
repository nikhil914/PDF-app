package io.github.nikhil914.pdfapp.domain

data class OutlineNode(val title: String, val page: Int?, val children: List<OutlineNode> = emptyList())

sealed interface LinkTarget {
    data class Page(val index: Int) : LinkTarget

    data class Uri(val value: String) : LinkTarget
}

data class PageLink(val rect: PdfRect, val target: LinkTarget)

enum class ReadingMode { Light, Sepia, Dark, SmartInvert }
