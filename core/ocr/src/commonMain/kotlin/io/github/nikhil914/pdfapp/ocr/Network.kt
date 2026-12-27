package io.github.nikhil914.pdfapp.ocr

/** A trained neural network with one input and one output. Not safe for use from two threads at once. */
interface Network : AutoCloseable {
    /**
     * Runs the network on [input], whose dimensions are [shape]. The output is handed to [onRow] one
     * row of its last dimension at a time, in an array that is used again for the next row.
     */
    fun run(input: FloatArray, shape: LongArray, onRow: (index: Int, values: FloatArray) -> Unit)

    /** Text stored in the model file under [key]. */
    fun metadata(key: String): String?
}

fun interface NetworkRuntime {
    /** Loads a model in ONNX format. */
    fun load(model: ByteArray): Network
}
