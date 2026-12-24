package com.matteo.stilo.scan

import java.io.ByteArrayOutputStream

/**
 * Un PDF di una pagina con dentro la foto così com'è, in JPEG: PdfDocument la salverebbe senza
 * perdita e un foglio peserebbe dieci volte tanto.
 */
object ScanPdf {
    fun write(jpeg: ByteArray, pxW: Int, pxH: Int, width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream(jpeg.size + 1024)
        val offsets = ArrayList<Int>()
        fun text(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun obj(body: () -> Unit) {
            offsets += out.size()
            text("${offsets.size} 0 obj\n")
            body()
            text("\nendobj\n")
        }
        text("%PDF-1.4\n")
        obj { text("<< /Type /Catalog /Pages 2 0 R >>") }
        obj { text("<< /Type /Pages /Kids [3 0 R] /Count 1 >>") }
        obj {
            text("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $width $height] /Contents 4 0 R /Resources << /XObject << /Scan 5 0 R >> >> >>")
        }
        val draw = "$width 0 0 $height 0 0 cm /Scan Do"
        obj { text("<< /Length ${draw.length} >>\nstream\n$draw\nendstream") }
        obj {
            text("<< /Type /XObject /Subtype /Image /Width $pxW /Height $pxH /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
            out.write(jpeg)
            text("\nendstream")
        }
        val xref = out.size()
        text("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { text("%010d 00000 n \n".format(java.util.Locale.ROOT, it)) }
        text("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toByteArray()
    }
}
