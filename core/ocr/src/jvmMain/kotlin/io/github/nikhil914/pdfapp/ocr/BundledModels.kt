package io.github.nikhil914.pdfapp.ocr

/** Recognition with the models shipped inside the app. */
fun bundledOcr(runtime: NetworkRuntime) =
    PaddleOcr(runtime, { readModel("PP-OCRv6_det_small.onnx") }, { readModel("PP-OCRv6_rec_small.onnx") })

private fun readModel(name: String): ByteArray =
    checkNotNull(PaddleOcr::class.java.getResourceAsStream("/ocr/$name")) { "missing model $name" }.use { it.readBytes() }
