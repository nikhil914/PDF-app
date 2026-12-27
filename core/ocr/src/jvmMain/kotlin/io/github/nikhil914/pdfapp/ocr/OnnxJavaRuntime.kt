package io.github.nikhil914.pdfapp.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer

/** ONNX Runtime through its own Java library, which exists for Android but not for every desktop system. */
class OnnxJavaRuntime(private val threads: Int) : NetworkRuntime {
    override fun load(model: ByteArray): Network {
        val environment = OrtEnvironment.getEnvironment()
        val session = OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(threads)
            // Every line has another length, and memory kept for each of them adds up.
            options.setCPUArenaAllocator(false)
            options.setMemoryPatternOptimization(false)
            environment.createSession(model, options)
        }
        return JavaNetwork(environment, session)
    }
}

private class JavaNetwork(private val environment: OrtEnvironment, private val session: OrtSession) : Network {
    private val input = session.inputNames.single()

    override fun run(input: FloatArray, shape: LongArray, onRow: (Int, FloatArray) -> Unit) {
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf(this.input to tensor)).use { result ->
                val output = result.get(0) as OnnxTensor
                val row = FloatArray(output.info.shape.last().toInt())
                val values = output.floatBuffer
                var index = 0
                while (values.hasRemaining()) {
                    values.get(row)
                    onRow(index++, row)
                }
            }
        }
    }

    override fun metadata(key: String): String? = session.metadata.customMetadata[key]

    override fun close() = session.close()
}
