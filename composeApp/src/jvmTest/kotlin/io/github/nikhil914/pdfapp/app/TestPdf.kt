package io.github.nikhil914.pdfapp.app

import java.io.ByteArrayOutputStream

/** Writes a small PDF: numbered pages of text, a picture on page 2, an outline and two links. */
internal fun testPdf(pages: Int): ByteArray {
    val objects = ArrayList<String>()
    fun add(body: String): Int {
        objects += body
        return objects.size
    }
    fun stream(dictionary: String, data: String) = "<< $dictionary /Length ${data.length} >>\nstream\n$data\nendstream"

    val catalog = add("")
    val tree = add("")
    val outline = add("")
    val font = add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
    val picture = add(
        stream(
            "/Type /XObject /Subtype /Image /Width 2 /Height 2 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /ASCIIHexDecode",
            "E04040 40A040 4060E0 F0C030>",
        ),
    )
    val lines = listOf(
        "The survey crew left the harbour at first light and followed the coast north.",
        "By noon the wind had turned and the lighthouse was no longer in sight.",
        "Each reading was written down twice, once in pencil and once in ink.",
        "Nobody spoke about the missing chart until the evening meal.",
    )
    val pageObjects = List(pages) { page ->
        val content = buildString {
            append("BT /F1 22 Tf 72 720 Td (Chapter ${page + 1}) Tj ET\n")
            append("BT /F1 12 Tf 72 690 Td 18 TL\n")
            repeat(if (page == 1) 8 else 32) { append("(${lines[it % lines.size]}) Tj T*\n") }
            append("ET\n")
            if (page == 0) append("BT /F1 12 Tf 72 60 Td (See page 3, or visit example.com) Tj ET\n")
            if (page == 1) append("q 300 0 0 200 72 300 cm /Im1 Do Q\n")
        }
        val contents = add(stream("", content))
        val links = if (page == 0 && pages > 2) " /Annots [LINKS]" else ""
        add(
            "<< /Type /Page /Parent $tree 0 R /MediaBox [0 0 595 842] /Contents $contents 0 R$links " +
                "/Resources << /Font << /F1 $font 0 R >> /XObject << /Im1 $picture 0 R >> >> >>",
        )
    }
    if (pages > 2) {
        val inside = add("<< /Type /Annot /Subtype /Link /Rect [72 55 130 72] /Border [0 0 0] /Dest [${pageObjects[2]} 0 R /Fit] >>")
        val outside = add(
            "<< /Type /Annot /Subtype /Link /Rect [170 55 260 72] /Border [0 0 0] /A << /S /URI /URI (https://example.com/) >> >>",
        )
        val first = pageObjects.first() - 1
        objects[first] = objects[first].replace("LINKS", "$inside 0 R $outside 0 R")
    }
    val entries = pageObjects.take(12)
    val firstEntry = objects.size + 1
    entries.forEachIndexed { index, page ->
        val previous = if (index > 0) " /Prev ${firstEntry + index - 1} 0 R" else ""
        val next = if (index < entries.lastIndex) " /Next ${firstEntry + index + 1} 0 R" else ""
        add("<< /Title (Chapter ${index + 1}) /Parent $outline 0 R /Dest [$page 0 R /Fit]$previous$next >>")
    }
    objects[catalog - 1] = "<< /Type /Catalog /Pages $tree 0 R /Outlines $outline 0 R >>"
    objects[tree - 1] = "<< /Type /Pages /Count $pages /Kids [${pageObjects.joinToString(" ") { "$it 0 R" }}] >>"
    objects[outline - 1] =
        "<< /Type /Outlines /First $firstEntry 0 R /Last ${firstEntry + entries.lastIndex} 0 R /Count ${entries.size} >>"

    val out = ByteArrayOutputStream()
    fun write(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))
    write("%PDF-1.7\n")
    val offsets = objects.mapIndexed { index, body ->
        out.size().also { write("${index + 1} 0 obj\n$body\nendobj\n") }
    }
    val table = out.size()
    write("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { write("%010d 00000 n \n".format(it)) }
    write("trailer\n<< /Size ${objects.size + 1} /Root $catalog 0 R >>\nstartxref\n$table\n%%EOF\n")
    return out.toByteArray()
}
