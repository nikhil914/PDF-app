package io.github.nikhil914.pdfapp.engine.kite

import java.io.ByteArrayOutputStream

/** Numbers objects as they are added and writes them with a cross-reference table. */
internal class SamplePdf {
    private val objects = ArrayList<String>()

    fun reserve(): Int = add("null")

    fun add(body: String): Int {
        objects += body
        return objects.size
    }

    fun set(number: Int, body: String) {
        objects[number - 1] = body
    }

    fun stream(dictionary: String, data: String): Int = add("<< $dictionary /Length ${data.length} >>\nstream\n$data\nendstream")

    fun bytes(root: Int, info: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun write(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))
        write("%PDF-1.7\n")
        val offsets = objects.mapIndexed { index, body ->
            out.size().also { write("${index + 1} 0 obj\n$body\nendobj\n") }
        }
        val table = out.size()
        write("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) write("${offset.toString().padStart(10, '0')} 00000 n \n")
        write("trailer\n<< /Size ${objects.size + 1} /Root $root 0 R /Info $info 0 R >>\nstartxref\n$table\n%%EOF\n")
        return out.toByteArray()
    }
}

/**
 * Two pages. The first holds a line about an account, a drawing, a picture and a form; the second is
 * turned by 90 degrees and repeats the name. The name is also in the bookmarks and the author entry.
 */
internal fun applicationForm(xfa: Boolean = false): ByteArray = with(SamplePdf()) {
    val catalog = reserve()
    val tree = reserve()
    val first = reserve()
    val second = reserve()
    val font = add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
    val picture = stream(
        "/Type /XObject /Subtype /Image /Width 4 /Height 1 /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /ASCIIHexDecode",
        "40 80 C0 E0>",
    )
    val metadata = stream("/Type /Metadata /Subtype /XML", "<x:xmpmeta xmlns:x='adobe:ns:meta/'>hidden-metadata</x:xmpmeta>")
    val file = stream("/Type /EmbeddedFile", "attached-secret")
    val fileSpec = add("<< /Type /Filespec /F (notes.txt) /UF (notes.txt) /EF << /F $file 0 R >> >>")

    val fields = ArrayList<Int>()
    fun widget(name: String, rect: String, rest: String) = add(
        "<< /Type /Annot /Subtype /Widget /T ($name) /Rect [$rect] /P $first 0 R /F 4 /DA (/Helv 12 Tf 0 g) $rest >>",
    ).also { fields += it }
    widget("name", "50 500 250 520", "/FT /Tx /TU (Full name) /Ff 2 /DV (Nobody) /V (Nobody)")
    widget("notes", "50 440 250 490", "/FT /Tx /Ff 4096 /MaxLen 40")
    widget("born", "50 410 250 430", "/FT /Tx /AA << /F << /S /JavaScript /JS (AFDate_FormatEx\\(\"dd/mm/yyyy\"\\);) >> >>")
    widget("amount", "50 380 250 400", "/FT /Tx /AA << /K << /S /JavaScript /JS (AFNumber_Keystroke\\(2, 0, 0, 0, \"\", true\\);) >> >>")
    widget("fixed", "50 350 250 370", "/FT /Tx /Ff 1 /V (Read only)")
    widget("agree", "50 320 64 334", "/FT /Btn")
    widget("country", "50 290 250 310", "/FT /Ch /Ff 131072 /Opt [[(IN) (India)] [(NO) (Norway)]]")
    widget("days", "50 220 250 280", "/FT /Ch /Ff 2097152 /Opt [(Mon) (Tue) (Wed)]")
    val group = reserve()
    val on = stream("/Type /XObject /Subtype /Form /BBox [0 0 14 14]", "0 g 3 3 8 8 re f")
    val off = stream("/Type /XObject /Subtype /Form /BBox [0 0 14 14]", "0 G 1 1 12 12 re S")
    val buttons = listOf("Small" to 50, "Large" to 80).map { (state, x) ->
        add(
            "<< /Type /Annot /Subtype /Widget /Parent $group 0 R /P $first 0 R /F 4 /Rect [$x 190 ${x + 14} 204] /AS /Off " +
                "/AP << /N << /$state $on 0 R /Off $off 0 R >> >> >>",
        )
    }
    set(group, "<< /FT /Btn /Ff 32768 /T (size) /Kids [${buttons.joinToString(" ") { "$it 0 R" }}] >>")

    val resources = "<< /Font << /F1 $font 0 R >> /XObject << /Im1 $picture 0 R >> >>"
    val content = stream(
        "",
        "BT /F1 12 Tf 50 700 Td (Account 12345678 belongs to Jane Doe since May) Tj ET\n" +
            "BT /F1 12 Tf 50 680 Td (Nothing private in this line) Tj ET\n" +
            "1 0 0 RG 3 w 300 600 m 400 650 l S\nq 80 0 0 20 300 500 cm /Im1 Do Q\n",
    )
    set(first, "<< /Type /Page /Parent $tree 0 R /MediaBox [0 0 595 842] /Contents $content 0 R /Resources $resources " +
        "/Annots [${(fields + buttons).joinToString(" ") { "$it 0 R" }}] >>")
    val other = stream("", "BT /F1 12 Tf 0 1 -1 0 200 100 Tm (Signed for Jane Doe by the clerk) Tj ET\n")
    set(second, "<< /Type /Page /Parent $tree 0 R /MediaBox [0 0 595 842] /Rotate 90 /Contents $other 0 R /Resources $resources >>")
    set(tree, "<< /Type /Pages /Kids [$first 0 R $second 0 R] /Count 2 >>")

    val outline = reserve()
    val bookmark = add("<< /Title (File of Jane Doe) /Parent $outline 0 R /Dest [$first 0 R /Fit] >>")
    set(outline, "<< /Type /Outlines /First $bookmark 0 R /Last $bookmark 0 R /Count 1 >>")
    val forms = if (xfa) "/XFA ${stream("", "<xfa>Nobody</xfa>")} 0 R" else ""
    val all = (fields + group).joinToString(" ") { "$it 0 R" }
    val form = add("<< /Fields [$all] /DR << /Font << /Helv $font 0 R >> >> /DA (/Helv 12 Tf 0 g) $forms >>")
    set(
        catalog,
        "<< /Type /Catalog /Pages $tree 0 R /Outlines $outline 0 R /AcroForm $form 0 R /Metadata $metadata 0 R " +
            "/OpenAction << /S /JavaScript /JS (app.alert\\(1\\)) >> " +
            "/Names << /EmbeddedFiles << /Names [(notes.txt) $fileSpec 0 R] >> >> >>",
    )
    val info = add("<< /Title (Application) /Author (Jane Doe) /Department (Loans) >>")
    bytes(catalog, info)
}
